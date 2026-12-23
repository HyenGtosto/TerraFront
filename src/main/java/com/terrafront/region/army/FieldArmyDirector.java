package com.terrafront.region.army;

import com.terrafront.ai.MeleeEngagementManager;
import com.terrafront.ai.goal.army.ArmyFlankRouteGoal;
import com.terrafront.ai.goal.army.ArmyFormationHoldGoal;
import com.terrafront.ai.goal.army.ArmyReserveScreenGoal;
import com.terrafront.ai.goal.army.ArmyRoutGoal;
import com.terrafront.ai.goal.army.ArmyVolleyRankGoal;
import com.terrafront.entity.ModEntities;
import com.terrafront.entity.pillager.PillagerAlchemistEntity;
import com.terrafront.entity.pillager.PillagerCommanderEntity;
import com.terrafront.entity.pillager.PillagerEliteEntity;
import com.terrafront.entity.pillager.PillagerIroncladEntity;
import com.terrafront.entity.pillager.PillagerLegionnaireEntity;
import com.terrafront.entity.pillager.PillagerMarksmanEntity;
import com.terrafront.entity.pillager.PillagerRiflemanEntity;
import com.terrafront.entity.pillager.PillagerScoutEntity;
import com.terrafront.mission.ActiveSubRegionProgress;
import com.terrafront.mission.site.anchor.MissionSiteAnchorResolver;
import com.terrafront.region.Faction;
import com.terrafront.region.RegionData;
import com.terrafront.region.army.ArmyEncampmentData.EncampmentRecord;
import com.terrafront.region.army.ArmyPlayerThreatTracker.PlayerSample;
import com.terrafront.region.army.ArmyPlayerThreatTracker.ThreatAllocation;
import com.terrafront.region.army.ArmyTacticalTargetState.ArmyReliefModifiers;
import com.terrafront.spawn.WinterHazardHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Centralized 10-tick battalion brain for a single active Pillager Field Battle.
 * Coordinates vanguard/platoon spawning, player threat prioritization, 4 visible tactics,
 * volley/melee budgets, long-range kite recycling, and the 85% Broken Morale rout phase.
 */
public final class FieldArmyDirector {

    private static final int REGION_SIZE = RegionData.REGION_SIZE_BLOCKS;
    private static final double REGION_PLAYER_MARGIN = 16.0D;
    private static final FieldArmyTactic[] ALL_TACTICS = {
            FieldArmyTactic.PHALANX_ADVANCE,
            FieldArmyTactic.VOLLEY_FIRE,
            FieldArmyTactic.PINCER_FLANK,
            FieldArmyTactic.SHOCK_CHARGE
    };

    private final UUID battleId;
    private final int regionX;
    private final int regionZ;
    private final boolean hqDestroyed;
    private final ArmyPlayerThreatTracker threatTracker = new ArmyPlayerThreatTracker();
    private final ArmyVolleyBudget volleyBudget;
    private final Map<UUID, ArmyCompanyRole> unitRoles = new HashMap<>();
    private final Map<UUID, ArmyUnitOrder> unitOrders = new HashMap<>();
    private final Map<UUID, Long> farStagnantSince = new HashMap<>();
    private final Set<UUID> goalsAttached = new HashSet<>();
    private final Set<UUID> overriddenPlayers = new HashSet<>();
    private final Random rng;

    private FieldArmyTactic currentTactic = FieldArmyTactic.PHALANX_ADVANCE;
    private long tacticExpiresAt = 0L;
    private long nextTacticAllowedAt = 0L;
    private long lastThreatEvalTick = Long.MIN_VALUE / 4;
    private long lastReinforceTick = Long.MIN_VALUE / 4;
    private boolean initialVanguardSpawned = false;
    private boolean routTriggered = false;
    private ThreatAllocation lastAllocation = new ThreatAllocation(null, Map.of());

    public FieldArmyDirector(UUID battleId, int regionX, int regionZ, boolean hqDestroyed) {
        this.battleId = battleId;
        this.regionX = regionX;
        this.regionZ = regionZ;
        this.hqDestroyed = hqDestroyed;
        this.volleyBudget = new ArmyVolleyBudget(battleId);
        this.rng = new Random(battleId.getMostSignificantBits() ^ ((long) regionX << 32) ^ (regionZ * 341873128712L));
        ArmyVolleyBudget.registerBudget(this.volleyBudget);
    }

    public UUID battleId() {
        return battleId;
    }

    public int regionX() {
        return regionX;
    }

    public int regionZ() {
        return regionZ;
    }

    public Map<UUID, ArmyUnitOrder> unitOrders() {
        return unitOrders;
    }

    public void recordKillThreat(UUID killerPlayerId, long gameTime) {
        threatTracker.recordKill(killerPlayerId, gameTime);
    }

    public void recordSiteDamageThreat(UUID playerId, long gameTime) {
        threatTracker.recordSiteDamage(playerId, gameTime, 1.0D);
    }

    public void tick(ServerLevel level, ActiveSubRegionProgress progress) {
        if (level == null || progress == null || progress.isCompleted()) {
            return;
        }
        long gameTime = level.getGameTime();

        // 1. Prune dead/removed tracked units & collect living roster
        List<Mob> livingMobs = collectLivingArmyMobs(level, progress);
        ArmyReliefModifiers relief = ArmyEncampmentManager.getReliefModifiers(level, regionX, regionZ);

        // 2. Check 85% Broken Morale rout threshold (regardless of surviving structures)
        if (!routTriggered && FieldArmyConfig.isRoutThresholdReached(progress.currentKills(), progress.requiredKills())) {
            triggerRout(level, livingMobs);
            return;
        }
        if (routTriggered) {
            for (Mob mob : livingMobs) {
                unitOrders.put(mob.getUUID(), new ArmyUnitOrder(
                        battleId,
                        unitRoles.getOrDefault(mob.getUUID(), ArmyCompanyRole.FRONTLINE_WALL),
                        FieldArmyTactic.ROUTING,
                        null, null, null, false, 1.25D
                ));
            }
            return;
        }

        // 3. Evaluate active players inside battle region BEFORE spawning vanguard/platoons
        // so mobs never spawn >128m away in unloaded/instant-despawn territory.
        List<ServerPlayer> activePlayers = findPlayersInBattleRegion(level);
        if (activePlayers.isEmpty()) {
            return;
        }
        Map<UUID, ServerPlayer> playerById = new HashMap<>(activePlayers.size());
        List<PlayerSample> samples = new ArrayList<>(activePlayers.size());
        for (ServerPlayer p : activePlayers) {
            playerById.put(p.getUUID(), p);
            samples.add(new PlayerSample(p.getUUID(), p.getX(), p.getZ()));
        }
        if ((gameTime - lastThreatEvalTick) >= FieldArmyConfig.THREAT_EVAL_INTERVAL
                || lastAllocation.primaryPlayerId() == null
                || !playerById.containsKey(lastAllocation.primaryPlayerId())) {
            lastThreatEvalTick = gameTime;
            lastAllocation = threatTracker.evaluate(samples, collectIntactTargetAnchors(level), gameTime);
        }
        ServerPlayer primaryPlayer = playerById.get(lastAllocation.primaryPlayerId());
        if (primaryPlayer == null) {
            primaryPlayer = activePlayers.get(0);
        }

        // 4. Vanguard / Platoon reinforcement spawning
        int baseCap = hqDestroyed ? FieldArmyConfig.DECAPITATED_CONCURRENT_CAP : FieldArmyConfig.INTACT_CONCURRENT_CAP;
        int effectiveCap = Math.max(FieldArmyConfig.MIN_CONCURRENT_CAP, baseCap - relief.meleeCapPenalty());
        if (level.getDifficulty() != Difficulty.PEACEFUL) {
            if (!initialVanguardSpawned) {
                int targetVanguard = Math.min(effectiveCap,
                        hqDestroyed ? FieldArmyConfig.INITIAL_VANGUARD_DECAPITATED : FieldArmyConfig.INITIAL_VANGUARD_INTACT);
                int before = livingMobs.size();
                spawnInitialVanguard(level, progress, primaryPlayer, targetVanguard, relief, livingMobs);
                if (livingMobs.size() > before) {
                    initialVanguardSpawned = true;
                    lastReinforceTick = gameTime;
                }
            } else {
                long reinforceCooldown = FieldArmyConfig.BASE_REINFORCE_INTERVAL_TICKS
                        + (long) relief.destroyedBarracks() * FieldArmyConfig.BARRACKS_REINFORCE_DELAY_TICKS;
                int totalRemainingBudget = Math.max(0, progress.requiredKills() - progress.currentKills() + 6);
                if ((gameTime - lastReinforceTick) >= reinforceCooldown
                        && (livingMobs.size() + 4) <= effectiveCap
                        && livingMobs.size() < totalRemainingBudget) {
                    int spawnCount = Math.min(FieldArmyConfig.PLATOON_SIZE, effectiveCap - livingMobs.size());
                    spawnPlatoon(level, progress, primaryPlayer, spawnCount, relief, livingMobs);
                    lastReinforceTick = gameTime;
                }
            }
        }

        if (livingMobs.isEmpty()) {
            return;
        }

        // 5. Update tactic state machine (Command Camp disruption scales cooldown / locks advanced tactics)
        updateTactic(level, gameTime, activePlayers, relief, livingMobs);

        // 6. Partition battalion companies & compute suppression detachments
        List<Mob> frontline = new ArrayList<>();
        List<Mob> fireSupport = new ArrayList<>();
        List<Mob> flankLeft = new ArrayList<>();
        List<Mob> flankRight = new ArrayList<>();
        List<Mob> reserves = new ArrayList<>();
        Map<UUID, List<Mob>> suppressionGroups = new HashMap<>();
        partitionCompanies(livingMobs, lastAllocation, frontline, fireSupport, flankLeft, flankRight, reserves, suppressionGroups);

        // 7. Recycle far-behind units when player kites/flies > 64m away
        recycleFarUnits(level, gameTime, activePlayers, primaryPlayer, livingMobs);

        // 8. Compute curved arc slot geometry snapped to bare surface Y
        assignFormationOrders(level, primaryPlayer, playerById, frontline, fireSupport, flankLeft, flankRight, reserves, suppressionGroups);

        // 9. Update dynamic MeleeEngagementManager cap & ranged volley budget
        int dynamicMeleeSlots = switch (currentTactic) {
            case VOLLEY_FIRE -> Math.max(1, 2 - relief.destroyedBarracks());
            case SHOCK_CHARGE -> Math.max(2, 5 - Math.min(2, relief.destroyedBarracks()));
            case PHALANX_ADVANCE -> Math.max(1, 3 - Math.min(1, relief.destroyedBarracks()));
            default -> Math.max(1, 3 - Math.min(1, relief.destroyedBarracks()));
        };
        MeleeEngagementManager.setBattleSlotOverride(primaryPlayer.getUUID(), dynamicMeleeSlots, gameTime + 30L);
        overriddenPlayers.add(primaryPlayer.getUUID());

        List<UUID> fireSupportIds = new ArrayList<>(fireSupport.size());
        for (Mob m : fireSupport) {
            fireSupportIds.add(m.getUUID());
            ArmyVolleyBudget.registerMob(m.getUUID(), battleId);
        }
        volleyBudget.tick(gameTime, currentTactic == FieldArmyTactic.VOLLEY_FIRE, fireSupportIds);
    }

    public void cleanup() {
        ArmyVolleyBudget.unregisterBattle(battleId);
        for (UUID pid : overriddenPlayers) {
            MeleeEngagementManager.clearBattleSlotOverride(pid);
        }
        overriddenPlayers.clear();
        unitOrders.clear();
        unitRoles.clear();
        farStagnantSince.clear();
        goalsAttached.clear();
        threatTracker.reset();
    }

    private void triggerRout(ServerLevel level, List<Mob> livingMobs) {
        routTriggered = true;
        currentTactic = FieldArmyTactic.ROUTING;
        ArmyVolleyBudget.unregisterBattle(battleId);
        for (UUID pid : overriddenPlayers) {
            MeleeEngagementManager.clearBattleSlotOverride(pid);
        }
        overriddenPlayers.clear();

        for (Mob mob : livingMobs) {
            unitOrders.put(mob.getUUID(), new ArmyUnitOrder(
                    battleId,
                    unitRoles.getOrDefault(mob.getUUID(), ArmyCompanyRole.FRONTLINE_WALL),
                    FieldArmyTactic.ROUTING,
                    null, null, null, false, 1.25D
            ));
        }

        for (ServerPlayer player : findPlayersInBattleRegion(level)) {
            com.terrafront.util.TerrafrontMessages.sendChat(player, "chat.terrafront.army.rout_triggered");
            player.playNotifySound(SoundEvents.RAID_HORN.value(), SoundSource.HOSTILE, 1.2F, 0.85F);
        }
    }

    private void updateTactic(
            ServerLevel level,
            long gameTime,
            List<ServerPlayer> players,
            ArmyReliefModifiers relief,
            List<Mob> livingMobs
    ) {
        if (gameTime < tacticExpiresAt) {
            return;
        }
        if (gameTime < nextTacticAllowedAt) {
            return;
        }

        List<FieldArmyTactic> eligible = new ArrayList<>(4);
        for (FieldArmyTactic t : ALL_TACTICS) {
            if (relief.commandCampNeutralized()
                    && (t == FieldArmyTactic.PHALANX_ADVANCE || t == FieldArmyTactic.PINCER_FLANK)) {
                continue;
            }
            if (t != currentTactic) {
                eligible.add(t);
            }
        }
        if (eligible.isEmpty()) {
            eligible.add(FieldArmyTactic.SHOCK_CHARGE);
        }

        currentTactic = eligible.get(rng.nextInt(eligible.size()));
        tacticExpiresAt = gameTime + FieldArmyConfig.BASE_TACTIC_DURATION_TICKS;
        double cdMult = relief.commandCampNeutralized() ? 2.0D : (relief.commandCampPartiallyDisrupted() ? 1.5D : 1.0D);
        nextTacticAllowedAt = tacticExpiresAt + Math.round(FieldArmyConfig.BASE_TACTIC_COOLDOWN_TICKS * cdMult);

        for (ServerPlayer player : players) {
            player.playNotifySound(SoundEvents.RAID_HORN.value(), SoundSource.HOSTILE, 0.85F, 1.0F);
        }

        // Shock Charge alchemical surge if Alchemy Station is still intact
        if (currentTactic == FieldArmyTactic.SHOCK_CHARGE && !relief.alchemyStationNeutralized()) {
            boolean hasAlchemist = livingMobs.stream().anyMatch(m -> m instanceof PillagerAlchemistEntity);
            if (hasAlchemist) {
                for (Mob mob : livingMobs) {
                    if (mob instanceof PillagerEliteEntity || mob instanceof PillagerLegionnaireEntity) {
                        mob.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 160, 0));
                        mob.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 160, 0));
                    }
                }
            }
        }
    }

    private void partitionCompanies(
            List<Mob> livingMobs,
            ThreatAllocation allocation,
            List<Mob> frontline,
            List<Mob> fireSupport,
            List<Mob> flankLeft,
            List<Mob> flankRight,
            List<Mob> reserves,
            Map<UUID, List<Mob>> suppressionGroups
    ) {
        List<Mob> flankPool = new ArrayList<>();
        for (Mob mob : livingMobs) {
            if (mob instanceof PillagerMarksmanEntity || mob instanceof PillagerRiflemanEntity) {
                fireSupport.add(mob);
            } else if (mob instanceof PillagerCommanderEntity || mob instanceof PillagerAlchemistEntity) {
                reserves.add(mob);
            } else if (mob instanceof PillagerEliteEntity || mob instanceof PillagerScoutEntity) {
                flankPool.add(mob);
            } else if (mob instanceof PillagerIroncladEntity) {
                frontline.add(mob);
            } else {
                ArmyCompanyRole existing = unitRoles.get(mob.getUUID());
                if (existing == ArmyCompanyRole.FLANK_LEFT || existing == ArmyCompanyRole.FLANK_RIGHT) {
                    flankPool.add(mob);
                } else if (frontline.size() < 18) {
                    frontline.add(mob);
                } else if (flankPool.size() < 8) {
                    flankPool.add(mob);
                } else {
                    reserves.add(mob);
                }
            }
        }

        // Peel proportional suppression groups onto secondary players from flank/reserve pools
        for (Map.Entry<UUID, Double> entry : allocation.secondaryShares().entrySet()) {
            int count = Math.max(3, Math.min(7, (int) Math.round(livingMobs.size() * entry.getValue())));
            List<Mob> group = new ArrayList<>(count);
            while (group.size() < count && !flankPool.isEmpty()) {
                group.add(flankPool.remove(flankPool.size() - 1));
            }
            while (group.size() < count && !reserves.isEmpty()) {
                Mob cand = reserves.get(reserves.size() - 1);
                if (cand instanceof PillagerCommanderEntity) break;
                group.add(reserves.remove(reserves.size() - 1));
            }
            if (!group.isEmpty()) {
                suppressionGroups.put(entry.getKey(), group);
            }
        }

        for (int i = 0; i < flankPool.size(); i++) {
            if ((i % 2) == 0) {
                flankLeft.add(flankPool.get(i));
            } else {
                flankRight.add(flankPool.get(i));
            }
        }
    }

    private void assignFormationOrders(
            ServerLevel level,
            ServerPlayer primaryPlayer,
            Map<UUID, ServerPlayer> playerById,
            List<Mob> frontline,
            List<Mob> fireSupport,
            List<Mob> flankLeft,
            List<Mob> flankRight,
            List<Mob> reserves,
            Map<UUID, List<Mob>> suppressionGroups
    ) {
        // Compute army facing direction from frontline centroid toward primary player
        double cx = 0.0D;
        double cz = 0.0D;
        int n = 0;
        for (Mob m : frontline) {
            cx += m.getX();
            cz += m.getZ();
            n++;
        }
        if (n == 0) {
            cx = regionX * REGION_SIZE + REGION_SIZE * 0.5D;
            cz = regionZ * REGION_SIZE + REGION_SIZE * 0.5D;
        } else {
            cx /= n;
            cz /= n;
        }
        double dirX = cx - primaryPlayer.getX();
        double dirZ = cz - primaryPlayer.getZ();
        double len = Math.sqrt(dirX * dirX + dirZ * dirZ);
        if (len < 0.1D) {
            dirX = 0.0D;
            dirZ = 1.0D;
        } else {
            dirX /= len;
            dirZ /= len;
        }
        double rightX = -dirZ;
        double rightZ = dirX;

        boolean shieldLocked = (currentTactic == FieldArmyTactic.PHALANX_ADVANCE || currentTactic == FieldArmyTactic.VOLLEY_FIRE);
        double frontDist = switch (currentTactic) {
            case PHALANX_ADVANCE -> 8.5D;
            case VOLLEY_FIRE -> 13.0D;
            case PINCER_FLANK -> 14.0D;
            case SHOCK_CHARGE -> 6.5D;
            default -> 11.0D;
        };
        double frontSpacing = (currentTactic == FieldArmyTactic.PHALANX_ADVANCE) ? 1.3D : 1.65D;
        double frontSpeed = (currentTactic == FieldArmyTactic.PHALANX_ADVANCE) ? 0.92D
                : (currentTactic == FieldArmyTactic.SHOCK_CHARGE ? 1.25D : 1.05D);

        double marchDist = FieldArmyFormationMath.computeMarchDistance(len, frontDist);
        double frontHalfArc = FieldArmyFormationMath.computeHalfArcRadians(len, frontline.size(), frontSpacing, marchDist);

        // Frontline concentric crescent arc (widens to ~100 deg when centroid > 32m)
        for (int i = 0; i < frontline.size(); i++) {
            Mob mob = frontline.get(i);
            double[] xz = FieldArmyFormationMath.computeArcSlot(
                    primaryPlayer.getX(), primaryPlayer.getZ(), dirX, dirZ, marchDist, frontHalfArc, i, frontline.size());
            BlockPos slot = snapSurface(level, xz[0], xz[1], (int) primaryPlayer.getY());
            mob.setTarget(primaryPlayer);
            unitRoles.put(mob.getUUID(), ArmyCompanyRole.FRONTLINE_WALL);
            unitOrders.put(mob.getUUID(), new ArmyUnitOrder(
                    battleId, ArmyCompanyRole.FRONTLINE_WALL, currentTactic,
                    primaryPlayer.getUUID(), slot, null, shieldLocked, frontSpeed
            ));
        }

        // Fire support on parallel outer crescent arc behind frontline
        double backDist = marchDist + FieldArmyFormationMath.FIRE_SUPPORT_RING_OFFSET;
        double fireHalfArc = Math.min(FieldArmyFormationMath.MAX_HALF_ARC_RAD * 1.08D, frontHalfArc * 1.05D);
        for (int i = 0; i < fireSupport.size(); i++) {
            Mob mob = fireSupport.get(i);
            double[] xz = FieldArmyFormationMath.computeArcSlot(
                    primaryPlayer.getX(), primaryPlayer.getZ(), dirX, dirZ, backDist, fireHalfArc, i, fireSupport.size());
            BlockPos slot = snapSurface(level, xz[0], xz[1], (int) primaryPlayer.getY());
            mob.setTarget(primaryPlayer);
            unitRoles.put(mob.getUUID(), ArmyCompanyRole.FIRE_SUPPORT);
            unitOrders.put(mob.getUUID(), new ArmyUnitOrder(
                    battleId, ArmyCompanyRole.FIRE_SUPPORT, currentTactic,
                    primaryPlayer.getUUID(), slot, null, false, 1.05D
            ));
        }

        // Left & Right flank wings (outer crescent tips on wide approach; +-20m pinch waypoints during PINCER_FLANK)
        BlockPos leftWp;
        BlockPos rightWp;
        if (currentTactic == FieldArmyTactic.PINCER_FLANK && len <= FieldArmyFormationMath.WIDE_ARC_FULL_DIST) {
            leftWp = snapSurface(level,
                    primaryPlayer.getX() - rightX * 20.0D - dirX * 2.0D,
                    primaryPlayer.getZ() - rightZ * 20.0D - dirZ * 2.0D,
                    (int) primaryPlayer.getY());
            rightWp = snapSurface(level,
                    primaryPlayer.getX() + rightX * 20.0D - dirX * 2.0D,
                    primaryPlayer.getZ() + rightZ * 20.0D - dirZ * 2.0D,
                    (int) primaryPlayer.getY());
        } else {
            double[] leftXz = FieldArmyFormationMath.computeFlankTipSlot(
                    primaryPlayer.getX(), primaryPlayer.getZ(), dirX, dirZ, marchDist, frontHalfArc, false);
            double[] rightXz = FieldArmyFormationMath.computeFlankTipSlot(
                    primaryPlayer.getX(), primaryPlayer.getZ(), dirX, dirZ, marchDist, frontHalfArc, true);
            leftWp = snapSurface(level, leftXz[0], leftXz[1], (int) primaryPlayer.getY());
            rightWp = snapSurface(level, rightXz[0], rightXz[1], (int) primaryPlayer.getY());
        }
        for (Mob mob : flankLeft) {
            mob.setTarget(primaryPlayer);
            unitRoles.put(mob.getUUID(), ArmyCompanyRole.FLANK_LEFT);
            unitOrders.put(mob.getUUID(), new ArmyUnitOrder(
                    battleId, ArmyCompanyRole.FLANK_LEFT, currentTactic,
                    primaryPlayer.getUUID(), leftWp, leftWp, false, 1.2D
            ));
        }
        for (Mob mob : flankRight) {
            mob.setTarget(primaryPlayer);
            unitRoles.put(mob.getUUID(), ArmyCompanyRole.FLANK_RIGHT);
            unitOrders.put(mob.getUUID(), new ArmyUnitOrder(
                    battleId, ArmyCompanyRole.FLANK_RIGHT, currentTactic,
                    primaryPlayer.getUUID(), rightWp, rightWp, false, 1.2D
            ));
        }

        // Command & Reserve trailing behind the outer arc
        double reserveDist = marchDist + FieldArmyFormationMath.RESERVE_RING_OFFSET;
        double reserveHalfArc = frontHalfArc * 0.85D;
        for (int i = 0; i < reserves.size(); i++) {
            Mob mob = reserves.get(i);
            double[] xz = FieldArmyFormationMath.computeArcSlot(
                    primaryPlayer.getX(), primaryPlayer.getZ(), dirX, dirZ, reserveDist, reserveHalfArc, i, reserves.size());
            BlockPos slot = snapSurface(level, xz[0], xz[1], (int) primaryPlayer.getY());
            mob.setTarget(primaryPlayer);
            unitRoles.put(mob.getUUID(), ArmyCompanyRole.COMMAND_RESERVE);
            unitOrders.put(mob.getUUID(), new ArmyUnitOrder(
                    battleId, ArmyCompanyRole.COMMAND_RESERVE, currentTactic,
                    primaryPlayer.getUUID(), slot, null, false, 1.0D
            ));
        }

        // Suppression detachments assigned to secondary players
        for (Map.Entry<UUID, List<Mob>> entry : suppressionGroups.entrySet()) {
            ServerPlayer sec = playerById.get(entry.getKey());
            if (sec == null) continue;
            for (Mob mob : entry.getValue()) {
                mob.setTarget(sec);
                unitRoles.put(mob.getUUID(), ArmyCompanyRole.SUPPRESSION);
                unitOrders.put(mob.getUUID(), new ArmyUnitOrder(
                        battleId, ArmyCompanyRole.SUPPRESSION, currentTactic,
                        sec.getUUID(), sec.blockPosition(), null, false, 1.15D
                ));
            }
        }
    }

    private void recycleFarUnits(
            ServerLevel level,
            long gameTime,
            List<ServerPlayer> players,
            ServerPlayer primaryPlayer,
            List<Mob> livingMobs
    ) {
        double maxDistSq = FieldArmyConfig.LONG_RANGE_RECYCLE_DIST * FieldArmyConfig.LONG_RANGE_RECYCLE_DIST;
        for (Mob mob : livingMobs) {
            if (mob instanceof PillagerCommanderEntity || mob instanceof PillagerAlchemistEntity) {
                continue;
            }
            double nearestSq = Double.MAX_VALUE;
            for (ServerPlayer p : players) {
                double d = mob.distanceToSqr(p);
                if (d < nearestSq) nearestSq = d;
            }
            if (nearestSq > maxDistSq) {
                long since = farStagnantSince.computeIfAbsent(mob.getUUID(), k -> gameTime);
                if ((gameTime - since) >= FieldArmyConfig.LONG_RANGE_RECYCLE_TICKS) {
                    farStagnantSince.remove(mob.getUUID());
                    double angle = rng.nextDouble() * Math.PI * 2.0D;
                    double r = 28.0D + rng.nextDouble() * 8.0D;
                    BlockPos pos = snapSurface(level, primaryPlayer.getX() + Math.cos(angle) * r,
                            primaryPlayer.getZ() + Math.sin(angle) * r, (int) primaryPlayer.getY());
                    if (level.hasChunkAt(pos)) {
                        mob.moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, mob.getYRot(), 0.0F);
                        mob.getNavigation().stop();
                    }
                }
            } else {
                farStagnantSince.remove(mob.getUUID());
            }
        }
    }

    private void spawnInitialVanguard(
            ServerLevel level,
            ActiveSubRegionProgress progress,
            ServerPlayer focusPlayer,
            int count,
            ArmyReliefModifiers relief,
            List<Mob> livingOut
    ) {
        List<BlockPos> anchors = collectStagingAnchors(level, focusPlayer);
        for (int i = 0; i < count; i++) {
            BlockPos anchor = anchors.get(i % anchors.size());
            EntityType<? extends Mob> type = pickVanguardRole(i, count, relief);
            Mob mob = spawnArmyMob(level, type, anchor, progress);
            if (mob != null) {
                livingOut.add(mob);
            }
        }
    }

    private void spawnPlatoon(
            ServerLevel level,
            ActiveSubRegionProgress progress,
            ServerPlayer focusPlayer,
            int count,
            ArmyReliefModifiers relief,
            List<Mob> livingOut
    ) {
        List<BlockPos> anchors = collectStagingAnchors(level, focusPlayer);
        BlockPos origin = anchors.get(rng.nextInt(anchors.size()));
        for (int i = 0; i < count; i++) {
            EntityType<? extends Mob> type = pickPlatoonRole(i, relief);
            Mob mob = spawnArmyMob(level, type, origin, progress);
            if (mob != null) {
                livingOut.add(mob);
            }
        }
    }

    private EntityType<? extends Mob> pickVanguardRole(int idx, int total, ArmyReliefModifiers relief) {
        double upgradeScale = relief.alchemyStationNeutralized() ? 0.5D : 1.0D;
        int frontlineEnd = (int) Math.round(total * 0.45D);
        int rangedEnd = frontlineEnd + (int) Math.round(total * 0.30D);
        int flankEnd = rangedEnd + (int) Math.round(total * 0.15D);

        if (idx < frontlineEnd) {
            if (idx == 0 || (total >= 32 && idx == 1)) return ModEntities.PILLAGER_IRONCLAD.get();
            return rng.nextDouble() < (0.38D * upgradeScale)
                    ? ModEntities.PILLAGER_LEGIONNAIRE.get()
                    : ModEntities.PILLAGER_WARRIOR.get();
        }
        if (idx < rangedEnd) {
            return rng.nextDouble() < (0.32D * upgradeScale)
                    ? ModEntities.PILLAGER_RIFLEMAN.get()
                    : ModEntities.PILLAGER_MARKSMAN.get();
        }
        if (idx < flankEnd) {
            if (idx == rangedEnd) return ModEntities.PILLAGER_ELITE.get();
            return rng.nextBoolean() ? ModEntities.PILLAGER_LEGIONNAIRE.get() : ModEntities.PILLAGER_WARRIOR.get();
        }
        if (idx == flankEnd && !relief.alchemyStationNeutralized()) {
            return ModEntities.PILLAGER_ALCHEMIST.get();
        }
        return ModEntities.PILLAGER_WARRIOR.get();
    }

    private EntityType<? extends Mob> pickPlatoonRole(int idx, ArmyReliefModifiers relief) {
        double upgradeScale = relief.alchemyStationNeutralized() ? 0.5D : 1.0D;
        return switch (idx) {
            case 0, 1, 2 -> rng.nextDouble() < (0.35D * upgradeScale)
                    ? ModEntities.PILLAGER_LEGIONNAIRE.get()
                    : ModEntities.PILLAGER_WARRIOR.get();
            case 3, 4 -> rng.nextDouble() < (0.30D * upgradeScale)
                    ? ModEntities.PILLAGER_RIFLEMAN.get()
                    : ModEntities.PILLAGER_MARKSMAN.get();
            case 5 -> (!relief.alchemyStationNeutralized() && rng.nextFloat() < 0.25F)
                    ? ModEntities.PILLAGER_ALCHEMIST.get()
                    : ModEntities.PILLAGER_ELITE.get();
            default -> ModEntities.PILLAGER_WARRIOR.get();
        };
    }

    private Mob spawnArmyMob(ServerLevel level, EntityType<? extends Mob> type, BlockPos anchor, ActiveSubRegionProgress progress) {
        int ox = rng.nextInt(13) - 6;
        int oz = rng.nextInt(13) - 6;
        BlockPos spawnPos = snapSurface(level, anchor.getX() + ox, anchor.getZ() + oz, anchor.getY());
        if (!level.hasChunkAt(spawnPos)) {
            return null;
        }
        Mob mob = type.create(level);
        if (mob == null) {
            return null;
        }
        mob.moveTo(spawnPos.getX() + 0.5D, spawnPos.getY(), spawnPos.getZ() + 0.5D, rng.nextFloat() * 360.0F, 0.0F);
        mob.finalizeSpawn(level, level.getCurrentDifficultyAt(spawnPos), MobSpawnType.EVENT, null);
        WinterHazardHelper.onMobJoin(mob, level);

        CompoundTag data = mob.getPersistentData();
        data.putBoolean("isMissionMob", true);
        data.putBoolean("terrafront_field_army", true);
        data.putUUID("missionInstanceId", progress.missionInstanceId());
        data.putInt("originRegionX", regionX);
        data.putInt("originRegionZ", regionZ);
        data.putInt("originSubX", -1);
        data.putInt("originSubZ", -1);
        data.putInt("faction", Faction.PILLAGER_CONQUERORS.id());
        mob.addTag("terrafront_mission");

        attachArmyGoals(mob);
        level.addFreshEntity(mob);
        progress.trackedEntityUuids().add(mob.getUUID());
        return mob;
    }

    private void attachArmyGoals(Mob mob) {
        if (mob == null || !goalsAttached.add(mob.getUUID())) {
            return;
        }
        mob.goalSelector.addGoal(0, new ArmyRoutGoal(mob));
        boolean ranged = (mob instanceof PillagerMarksmanEntity || mob instanceof PillagerRiflemanEntity);
        if (ranged) {
            mob.goalSelector.addGoal(1, new ArmyVolleyRankGoal(mob));
        } else {
            mob.goalSelector.addGoal(1, new ArmyFormationHoldGoal(mob));
            mob.goalSelector.addGoal(1, new ArmyFlankRouteGoal(mob));
        }
        mob.goalSelector.addGoal(1, new ArmyReserveScreenGoal(mob, ranged));
    }

    private List<Mob> collectLivingArmyMobs(ServerLevel level, ActiveSubRegionProgress progress) {
        List<Mob> living = new ArrayList<>();
        List<UUID> stale = new ArrayList<>();
        for (UUID uuid : progress.trackedEntityUuids()) {
            Entity e = level.getEntity(uuid);
            if (e instanceof Mob mob && mob.isAlive()) {
                attachArmyGoals(mob);
                living.add(mob);
            } else if (e != null && !e.isAlive()) {
                stale.add(uuid);
            }
        }
        for (UUID id : stale) {
            unitOrders.remove(id);
            unitRoles.remove(id);
            farStagnantSince.remove(id);
            ArmyVolleyBudget.unregisterMob(id);
        }
        return living;
    }

    private List<ServerPlayer> findPlayersInBattleRegion(ServerLevel level) {
        double minX = regionX * REGION_SIZE - REGION_PLAYER_MARGIN;
        double maxX = (regionX + 1) * REGION_SIZE + REGION_PLAYER_MARGIN;
        double minZ = regionZ * REGION_SIZE - REGION_PLAYER_MARGIN;
        double maxZ = (regionZ + 1) * REGION_SIZE + REGION_PLAYER_MARGIN;
        List<ServerPlayer> players = new ArrayList<>();
        for (ServerPlayer p : level.players()) {
            if (!p.isAlive() || p.isSpectator()) continue;
            if (p.getX() >= minX && p.getX() <= maxX && p.getZ() >= minZ && p.getZ() <= maxZ) {
                players.add(p);
            }
        }
        return players;
    }

    private List<BlockPos> collectIntactTargetAnchors(ServerLevel level) {
        ArmyEncampmentData data = ArmyEncampmentData.get(level);
        if (data == null) return List.of();
        EncampmentRecord record = data.getRecord(regionX, regionZ);
        if (record == null) return List.of();
        List<BlockPos> anchors = new ArrayList<>();
        for (ArmyTacticalTargetState t : record.tacticalTargets()) {
            if (!t.isNeutralized()) {
                anchors.add(t.anchor());
            }
        }
        return anchors;
    }

    private List<BlockPos> collectStagingAnchors(ServerLevel level, ServerPlayer focusPlayer) {
        List<BlockPos> candidates = new ArrayList<>();
        ArmyEncampmentData data = ArmyEncampmentData.get(level);
        if (data != null) {
            EncampmentRecord record = data.getRecord(regionX, regionZ);
            if (record != null) {
                for (ArmyTacticalTargetState t : record.tacticalTargets()) {
                    if (t.type() == ArmyTacticalTargetType.BARRACKS && !t.isNeutralized()) {
                        candidates.add(t.anchor());
                    }
                }
                if (candidates.isEmpty()) {
                    for (BoundingBox box : record.occupiedPads()) {
                        candidates.add(new BlockPos((box.minX() + box.maxX()) / 2, box.minY() + 1, (box.minZ() + box.maxZ()) / 2));
                    }
                }
            }
        }

        List<BlockPos> anchors = new ArrayList<>();
        if (focusPlayer != null) {
            double minDistSq = 20.0D * 20.0D;
            double maxDistSq = 72.0D * 72.0D;
            for (BlockPos pos : candidates) {
                double dx = (pos.getX() + 0.5D) - focusPlayer.getX();
                double dz = (pos.getZ() + 0.5D) - focusPlayer.getZ();
                double dSq = dx * dx + dz * dz;
                if (dSq >= minDistSq && dSq <= maxDistSq) {
                    anchors.add(pos);
                }
            }
            if (anchors.isEmpty()) {
                int minX = regionX * REGION_SIZE + 8;
                int maxX = (regionX + 1) * REGION_SIZE - 8;
                int minZ = regionZ * REGION_SIZE + 8;
                int maxZ = (regionZ + 1) * REGION_SIZE - 8;
                double baseAngle = rng.nextDouble() * Math.PI * 2.0D;
                for (int i = 0; i < 4; i++) {
                    double angle = baseAngle + (Math.PI * 0.5D) * i;
                    double r = 32.0D + rng.nextDouble() * 16.0D;
                    int tx = Math.clamp((int) Math.floor(focusPlayer.getX() + Math.cos(angle) * r), minX, maxX);
                    int tz = Math.clamp((int) Math.floor(focusPlayer.getZ() + Math.sin(angle) * r), minZ, maxZ);
                    anchors.add(snapSurface(level, tx, tz, (int) focusPlayer.getY()));
                }
            }
        } else {
            anchors.addAll(candidates);
        }

        if (anchors.isEmpty()) {
            int cx = regionX * REGION_SIZE + REGION_SIZE / 2;
            int cz = regionZ * REGION_SIZE + REGION_SIZE / 2;
            anchors.add(snapSurface(level, cx, cz, 64));
        }
        return anchors;
    }

    private static BlockPos snapSurface(ServerLevel level, double x, double z, int fallbackY) {
        int bx = (int) Math.floor(x);
        int bz = (int) Math.floor(z);
        if (level.hasChunk(bx >> 4, bz >> 4)) {
            int y = MissionSiteAnchorResolver.findBareTerrainSurfaceY(level, bx, bz);
            if (y != Integer.MIN_VALUE) {
                return new BlockPos(bx, y, bz);
            }
        }
        return new BlockPos(bx, fallbackY, bz);
    }
}
