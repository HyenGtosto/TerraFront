package com.terrafront.claim;

import com.terrafront.Terrafront;
import com.terrafront.block.ClaimCoreBlock;
import com.terrafront.block.TerrafrontBlocks;
import com.terrafront.faction.PlayerFaction;
import com.terrafront.faction.PlayerFactionData;
import com.terrafront.region.Faction;
import com.terrafront.region.RegionData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.AnvilBlock;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BrewingStandBlock;
import net.minecraft.world.level.block.CartographyTableBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.CraftingTableBlock;
import net.minecraft.world.level.block.EnchantingTableBlock;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.GrindstoneBlock;
import net.minecraft.world.level.block.LoomBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.SmithingTableBlock;
import net.minecraft.world.level.block.StonecutterBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.level.BlockEvent;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Event-driven, category-capped player-faction claim activity tracker.
 * Transient anti-spam state (presence positions, 60s build rate windows, and bounded
 * recent-placement rings) lives here and is cleared on session lifecycle resets.
 */
public final class PlayerClaimActivityTracker {
    private static final int MAX_RECENT_PLACEMENTS_PER_REGION = 256;
    private static final long BUILD_RATE_WINDOW_TICKS = 1200L; // 60 seconds
    private static final double MIN_PRESENCE_MOVE_DIST_SQ = 4.0D; // 2 blocks

    private static final Map<UUID, Vec3> LAST_PRESENCE_POS = new ConcurrentHashMap<>();
    private static final Set<UUID> HAD_INTERACTION = ConcurrentHashMap.newKeySet();
    private static final Map<String, RateWindow> BUILD_RATE_WINDOWS = new ConcurrentHashMap<>();
    private static final Map<Long, LinkedHashMap<BlockPos, PlacedCredit>> RECENT_PLACEMENTS = new ConcurrentHashMap<>();

    private PlayerClaimActivityTracker() {
    }

    private record PlacedCredit(UUID factionId, boolean isUtility, String utilityKey, float buildPoints) {
    }

    private static final class RateWindow {
        long windowStartTick;
        float pointsInWindow;

        RateWindow(long windowStartTick, float pointsInWindow) {
            this.windowStartTick = windowStartTick;
            this.pointsInWindow = pointsInWindow;
        }
    }

    public static void clearAll() {
        LAST_PRESENCE_POS.clear();
        HAD_INTERACTION.clear();
        BUILD_RATE_WINDOWS.clear();
        RECENT_PLACEMENTS.clear();
    }

    public static void removePlayer(UUID playerUuid) {
        if (playerUuid == null) {
            return;
        }
        LAST_PRESENCE_POS.remove(playerUuid);
        HAD_INTERACTION.remove(playerUuid);
        String prefix = playerUuid + ":";
        BUILD_RATE_WINDOWS.keySet().removeIf(k -> k.startsWith(prefix));
    }

    /**
     * Classifies a block into its unique utility station key, or null for standard construction blocks.
     * Sandbags and barbed wire intentionally return null (standard blocks, +0.10 pts each).
     */
    public static String classifyUtilityKey(BlockState state) {
        if (state == null) {
            return null;
        }
        Block block = state.getBlock();
        if (block instanceof ClaimCoreBlock
                || block == TerrafrontBlocks.FRIENDLY_MORTAR.get()
                || block == TerrafrontBlocks.FRIENDLY_BALLISTA.get()
                || block == TerrafrontBlocks.SANDBAGS.get()
                || block == TerrafrontBlocks.BARBED_WIRE.get()) {
            return null;
        }
        if (block instanceof BedBlock || state.is(BlockTags.BEDS)) {
            return ClaimActivityBreakdown.KEY_BED;
        }
        if (block instanceof CraftingTableBlock) {
            return ClaimActivityBreakdown.KEY_CRAFTING_TABLE;
        }
        if (block instanceof AbstractFurnaceBlock) {
            return ClaimActivityBreakdown.KEY_FURNACE;
        }
        if (block instanceof ChestBlock || block instanceof BarrelBlock || block instanceof ShulkerBoxBlock) {
            return ClaimActivityBreakdown.KEY_STORAGE;
        }
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(block);
        String idStr = (id != null) ? id.toString() : block.getDescriptionId();
        if (block instanceof AnvilBlock
                || block instanceof EnchantingTableBlock
                || block instanceof BrewingStandBlock
                || block instanceof SmithingTableBlock
                || block instanceof StonecutterBlock
                || block instanceof GrindstoneBlock
                || block instanceof LoomBlock
                || block instanceof CartographyTableBlock) {
            return ClaimActivityBreakdown.PREFIX_ADVANCED + idStr;
        }
        if (block instanceof EntityBlock) {
            return ClaimActivityBreakdown.PREFIX_BLOCK_ENTITY + idStr;
        }
        return null;
    }

    /**
     * Called every 200 ticks (10 seconds) from {@code RegionTriggerEvents.onPlayerTick}.
     */
    public static void onPlayerPresenceSample(ServerLevel level, ServerPlayer player) {
        if (level == null || player == null || level.dimension() != Level.OVERWORLD || player.isSpectator() || !player.isAlive()) {
            return;
        }
        PlayerFaction pf = PlayerFactionData.get(level).getFactionByPlayer(player.getUUID());
        if (pf == null) {
            return;
        }

        UUID playerUuid = player.getUUID();
        Vec3 currentPos = player.position();
        Vec3 prevPos = LAST_PRESENCE_POS.put(playerUuid, currentPos);
        boolean moved = (prevPos != null && currentPos.distanceToSqr(prevPos) >= MIN_PRESENCE_MOVE_DIST_SQ);
        boolean interacted = HAD_INTERACTION.remove(playerUuid);

        int rx = Math.floorDiv(player.getBlockX(), RegionData.REGION_SIZE_BLOCKS);
        int rz = Math.floorDiv(player.getBlockZ(), RegionData.REGION_SIZE_BLOCKS);
        RegionData regions = RegionData.get(level);
        RegionData.RegionState saved = regions.getSavedRegionState(rx, rz);

        if (saved != null && saved.owner() == Faction.HUMANITY
                && pf.getId().equals(saved.playerFactionId())
                && saved.claimStage() == ClaimStage.SEMI_OWNED) {
            regions.refreshLastFactionVisitTick(rx, rz, level.getGameTime());
        }

        if (!moved && !interacted) {
            return;
        }

        ClaimActivityBreakdown breakdown = regions.getOrCreateActivityBreakdown(rx, rz, pf.getId());
        if (breakdown == null) {
            return;
        }
        float gained = breakdown.addPresence(ClaimActivityBreakdown.PRESENCE_POINTS_PER_SAMPLE);
        if (gained > 0.0F) {
            regions.onActivityUpdated(level, rx, rz, pf.getId(), breakdown);
        }
    }

    public static void onBlockPlaced(BlockEvent.EntityPlaceEvent event) {
        if (event.isCanceled() || !(event.getLevel() instanceof ServerLevel level) || level.dimension() != Level.OVERWORLD) {
            return;
        }
        if (!(event.getEntity() instanceof ServerPlayer player) || player.isSpectator()) {
            return;
        }
        BlockState placed = event.getPlacedBlock();
        if (placed.getBlock() instanceof ClaimCoreBlock) {
            return;
        }
        PlayerFaction pf = PlayerFactionData.get(level).getFactionByPlayer(player.getUUID());
        if (pf == null) {
            return;
        }

        HAD_INTERACTION.add(player.getUUID());

        int rx = Math.floorDiv(event.getPos().getX(), RegionData.REGION_SIZE_BLOCKS);
        int rz = Math.floorDiv(event.getPos().getZ(), RegionData.REGION_SIZE_BLOCKS);
        RegionData regions = RegionData.get(level);
        ClaimActivityBreakdown breakdown = regions.getOrCreateActivityBreakdown(rx, rz, pf.getId());
        if (breakdown == null) {
            return;
        }

        BlockPos immutablePos = event.getPos().immutable();
        String utilityKey = classifyUtilityKey(placed);
        if (utilityKey != null) {
            if (breakdown.addUtility(utilityKey)) {
                recordRecentPlacement(rx, rz, immutablePos, new PlacedCredit(pf.getId(), true, utilityKey, 0.0F));
                regions.onActivityUpdated(level, rx, rz, pf.getId(), breakdown);
            }
            return;
        }

        if (!allowBuildRatePoints(player.getUUID(), rx, rz, level.getGameTime(), ClaimActivityBreakdown.BUILD_POINTS_PER_BLOCK)) {
            return;
        }
        float gained = breakdown.addBuild(ClaimActivityBreakdown.BUILD_POINTS_PER_BLOCK);
        if (gained > 0.0F) {
            recordRecentPlacement(rx, rz, immutablePos, new PlacedCredit(pf.getId(), false, null, gained));
            regions.onActivityUpdated(level, rx, rz, pf.getId(), breakdown);
        }
    }

    public static void onBlockBroken(BlockEvent.BreakEvent event) {
        if (event.isCanceled() || !(event.getLevel() instanceof ServerLevel level) || level.dimension() != Level.OVERWORLD) {
            return;
        }
        if (event.getPlayer() instanceof ServerPlayer player) {
            HAD_INTERACTION.add(player.getUUID());
        }

        BlockPos pos = event.getPos();
        int rx = Math.floorDiv(pos.getX(), RegionData.REGION_SIZE_BLOCKS);
        int rz = Math.floorDiv(pos.getZ(), RegionData.REGION_SIZE_BLOCKS);
        long regKey = ChunkPos.asLong(rx, rz);
        LinkedHashMap<BlockPos, PlacedCredit> recent = RECENT_PLACEMENTS.get(regKey);
        if (recent == null) {
            return;
        }
        PlacedCredit credit;
        synchronized (recent) {
            credit = recent.remove(pos);
            if (recent.isEmpty()) {
                RECENT_PLACEMENTS.remove(regKey);
            }
        }
        if (credit == null) {
            return;
        }

        RegionData regions = RegionData.get(level);
        ClaimActivityBreakdown breakdown = regions.getExistingActivityBreakdown(rx, rz, credit.factionId());
        if (breakdown == null) {
            return;
        }
        boolean changed;
        if (credit.isUtility()) {
            changed = breakdown.deductUtility(credit.utilityKey());
        } else {
            changed = breakdown.deductBuild(credit.buildPoints()) > 0.0F;
        }
        if (changed) {
            regions.onActivityUpdated(level, rx, rz, credit.factionId(), breakdown);
        }
    }

    public static void onEntityKilled(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof Mob mob) || !(mob.level() instanceof ServerLevel level) || level.dimension() != Level.OVERWORLD) {
            return;
        }
        if (!isHostileKillTarget(mob)) {
            return;
        }
        ServerPlayer killer = resolveKillerPlayer(event, mob);
        if (killer == null || killer.isSpectator()) {
            return;
        }
        PlayerFaction pf = PlayerFactionData.get(level).getFactionByPlayer(killer.getUUID());
        if (pf == null) {
            return;
        }

        HAD_INTERACTION.add(killer.getUUID());

        int rx = Math.floorDiv(mob.getBlockX(), RegionData.REGION_SIZE_BLOCKS);
        int rz = Math.floorDiv(mob.getBlockZ(), RegionData.REGION_SIZE_BLOCKS);
        RegionData regions = RegionData.get(level);
        ClaimActivityBreakdown breakdown = regions.getOrCreateActivityBreakdown(rx, rz, pf.getId());
        if (breakdown == null) {
            return;
        }
        float gained = breakdown.addCombat(ClaimActivityBreakdown.COMBAT_POINTS_PER_KILL);
        if (gained > 0.0F) {
            regions.onActivityUpdated(level, rx, rz, pf.getId(), breakdown);
        }
    }

    private static boolean isHostileKillTarget(Mob mob) {
        if (mob.getType().getCategory() == MobCategory.MONSTER || mob instanceof Enemy) {
            return true;
        }
        ResourceLocation key = BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType());
        return key != null && Terrafront.MOD_ID.equals(key.getNamespace());
    }

    private static ServerPlayer resolveKillerPlayer(LivingDeathEvent event, Mob mob) {
        if (event.getSource() != null) {
            Entity src = event.getSource().getEntity();
            if (src instanceof ServerPlayer sp) {
                return sp;
            }
            if (src instanceof TamableAnimal tamed && tamed.getOwner() instanceof ServerPlayer owner) {
                return owner;
            }
            Entity direct = event.getSource().getDirectEntity();
            if (direct instanceof Projectile proj && proj.getOwner() instanceof ServerPlayer owner) {
                return owner;
            }
        }
        LivingEntity lastHurt = mob.getLastHurtByMob();
        return (lastHurt instanceof ServerPlayer sp) ? sp : null;
    }

    private static boolean allowBuildRatePoints(UUID playerUuid, int rx, int rz, long gameTime, float amount) {
        String key = playerUuid + ":" + ChunkPos.asLong(rx, rz);
        RateWindow win = BUILD_RATE_WINDOWS.computeIfAbsent(key, k -> new RateWindow(gameTime, 0.0F));
        if (gameTime < win.windowStartTick || gameTime - win.windowStartTick >= BUILD_RATE_WINDOW_TICKS) {
            win.windowStartTick = gameTime;
            win.pointsInWindow = 0.0F;
        }
        if (win.pointsInWindow + amount > ClaimActivityBreakdown.BUILD_RATE_CAP_PER_MINUTE + 1.0e-4F) {
            return false;
        }
        win.pointsInWindow += amount;
        return true;
    }

    private static void recordRecentPlacement(int rx, int rz, BlockPos pos, PlacedCredit credit) {
        long regKey = ChunkPos.asLong(rx, rz);
        LinkedHashMap<BlockPos, PlacedCredit> recent = RECENT_PLACEMENTS.computeIfAbsent(regKey,
                k -> new LinkedHashMap<>(64, 0.75F, false) {
                    @Override
                    protected boolean removeEldestEntry(Map.Entry<BlockPos, PlacedCredit> eldest) {
                        return size() > MAX_RECENT_PLACEMENTS_PER_REGION;
                    }
                });
        synchronized (recent) {
            recent.put(pos, credit);
        }
    }

    public static EventPriority placementListenerPriority() {
        return EventPriority.LOW;
    }
}
