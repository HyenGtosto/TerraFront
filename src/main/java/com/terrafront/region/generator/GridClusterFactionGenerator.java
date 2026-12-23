package com.terrafront.region.generator;

import com.terrafront.region.BaseTier;
import com.terrafront.region.Faction;
import com.terrafront.region.RegionData;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.Optional;

public class GridClusterFactionGenerator implements FactionGenerator {
    public static final int DEFAULT_SEPARATION = 10;
    public static final int MIN_DISTANCE_FROM_SPAWN = 2;
    public static final int MEGA_BASE_CHANCE_PCT = 15;
    public static final int MEDIUM_HQ_CHANCE_PCT = 60;
    public static final int SMALL_HQ_CORNER_OUTPOST_CHANCE_PCT = 60;
    public static final int FRINGE_CHANCE_PCT = 35;

    public record CellClusterInfo(int cx, int cz, int clusterSize, Faction faction) {}

    // Shared caches across Pillager & Undead instances so cells are evaluated once per world seed
    private static volatile long cachedSeed = Long.MIN_VALUE;
    private static final java.util.Map<Long, CellClusterInfo> CELL_CLUSTER_CACHE = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<Long, Boolean> SMALL_HQ_VALIDITY_CACHE = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<Long, Boolean> BIG_BASE_VALIDITY_CACHE = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<Long, Boolean> MEGA_BASE_VALIDITY_CACHE = new java.util.concurrent.ConcurrentHashMap<>();

    private final Faction faction;
    private final int separation;

    public GridClusterFactionGenerator(Faction faction) {
        this(faction, DEFAULT_SEPARATION);
    }

    public GridClusterFactionGenerator(Faction faction, int separation) {
        this.faction = faction;
        this.separation = Math.max(4, separation);
    }

    private static synchronized void ensureSeed(long worldSeed) {
        if (cachedSeed != worldSeed) {
            CELL_CLUSTER_CACHE.clear();
            SMALL_HQ_VALIDITY_CACHE.clear();
            BIG_BASE_VALIDITY_CACHE.clear();
            MEGA_BASE_VALIDITY_CACHE.clear();
            cachedSeed = worldSeed;
        }
    }

    @Override
    public Faction getFaction() {
        return faction;
    }

    @Override
    public Optional<RegionData.RegionState> generateRegion(long worldSeed, int regionX, int regionZ) {
        return generateRegion(null, worldSeed, regionX, regionZ);
    }

    public static Faction getCellFaction(long worldSeed, int cellX, int cellZ) {
        // Option 2A: Bipartite Checkerboard Parity ensures strict 50/50 balance and immediate rival borders
        int parity = Math.floorMod(cellX + cellZ, 2);
        long worldToggle = (worldSeed ^ 0x5DEECE66DL) & 1L;
        return ((parity ^ worldToggle) == 0) ? Faction.PILLAGER_CONQUERORS : Faction.UNDEAD_HORDE;
    }

    public static long getFactionSalt(Faction f) {
        return (f == Faction.PILLAGER_CONQUERORS) ? 1001L : 2002L;
    }

    public int getSeparation() {
        return separation;
    }

    public static int[] getCanonicalCellCenter(long worldSeed, int cellX, int cellZ, int separation, long seedSalt) {
        long cellSeed = hashCell(worldSeed, cellX, cellZ, seedSalt);
        int margin = Math.max(1, Math.min(2, separation / 4));
        int range = Math.max(1, separation - 2 * margin);
        int cx = cellX * separation + margin + Math.floorMod(cellSeed ^ 0x5DEECE66DL, range);
        int cz = cellZ * separation + margin + Math.floorMod((cellSeed >> 16) ^ 0x5DEECE66DL, range);
        return new int[] { cx, cz };
    }

    public Optional<RegionData.RegionState> generateRawRegionState(ServerLevel level, long worldSeed, int regionX, int regionZ) {
        return generateRegionInternal(level, worldSeed, regionX, regionZ, false);
    }

    public Optional<RegionData.RegionState> generateRegion(ServerLevel level, long worldSeed, int regionX, int regionZ) {
        return generateRegionInternal(level, worldSeed, regionX, regionZ, true);
    }

    public CellClusterInfo getOptimalCellCluster(ServerLevel level, long worldSeed, int cellX, int cellZ, int separation) {
        Faction cellFaction = getCellFaction(worldSeed, cellX, cellZ);
        long salt = getFactionSalt(cellFaction);
        int[] fallbackCenter = getCanonicalCellCenter(worldSeed, cellX, cellZ, separation, salt);

        if (level == null) {
            long cellSeed = hashCell(worldSeed, cellX, cellZ, salt);
            int clusterRoll = Math.floorMod(cellSeed ^ 0x9E3779B9L, 100);
            int size = (clusterRoll < MEGA_BASE_CHANCE_PCT) ? 3
                    : ((clusterRoll < MEGA_BASE_CHANCE_PCT + MEDIUM_HQ_CHANCE_PCT) ? 2 : 1);
            return new CellClusterInfo(fallbackCenter[0], fallbackCenter[1], size, cellFaction);
        }

        ensureSeed(worldSeed);
        long cacheKey = net.minecraft.world.level.ChunkPos.asLong(cellX, cellZ);
        CellClusterInfo cached = CELL_CLUSTER_CACHE.get(cacheKey);
        if (cached != null) {
            return cached;
        }

        long cellSeed = hashCell(worldSeed, cellX, cellZ, salt);
        int clusterRoll = Math.floorMod(cellSeed ^ 0x9E3779B9L, 100);

        int rolledTier;
        if (clusterRoll < MEGA_BASE_CHANCE_PCT) {
            rolledTier = 3; // Mega Base (15%)
        } else if (clusterRoll < MEGA_BASE_CHANCE_PCT + MEDIUM_HQ_CHANCE_PCT) {
            rolledTier = 2; // Medium HQ (60%)
        } else {
            rolledTier = 1; // Small HQ (25%)
        }

        // Option A natural drift: margin = 2 gives [2..7, 2..7] inside separation=10 cells
        int margin = Math.max(1, Math.min(2, separation / 4));
        int minCoord = margin;
        int maxCoord = separation - 1 - margin;
        int range = Math.max(1, maxCoord - minCoord);

        // Deduplicated candidate set: canonical center + 3x3 interior grid ({2, 4, 7} x {2, 4, 7})
        java.util.List<int[]> candidates = new java.util.ArrayList<>(10);
        java.util.Set<Long> seenCandidates = new java.util.HashSet<>(16);
        candidates.add(fallbackCenter);
        seenCandidates.add(net.minecraft.world.level.ChunkPos.asLong(fallbackCenter[0], fallbackCenter[1]));

        for (int gx = 0; gx <= 2; gx++) {
            for (int gz = 0; gz <= 2; gz++) {
                int candCX = cellX * separation + minCoord + (gx * range) / 2;
                int candCZ = cellZ * separation + minCoord + (gz * range) / 2;
                if (seenCandidates.add(net.minecraft.world.level.ChunkPos.asLong(candCX, candCZ))) {
                    candidates.add(new int[] { candCX, candCZ });
                }
            }
        }

        // Filter by MIN_DISTANCE_FROM_SPAWN
        java.util.List<int[]> validSpawnCandidates = new java.util.ArrayList<>();
        for (int[] c : candidates) {
            if (Math.abs(c[0]) + Math.abs(c[1]) >= MIN_DISTANCE_FROM_SPAWN) {
                validSpawnCandidates.add(c);
            }
        }

        if (validSpawnCandidates.isEmpty()) {
            CellClusterInfo info = new CellClusterInfo(fallbackCenter[0], fallbackCenter[1], 0, cellFaction);
            CELL_CLUSTER_CACHE.put(cacheKey, info);
            return info;
        }

        // Helper to score candidate center region for dryness and flatness in O(1)
        java.util.function.ToIntFunction<int[]> scoreCandidate = c -> {
            int cx = c[0];
            int cz = c[1];
            int aquaticQuarts = 0;
            int startBlockX = cx * RegionData.REGION_SIZE_BLOCKS;
            int startBlockZ = cz * RegionData.REGION_SIZE_BLOCKS;

            com.terrafront.region.terrain.RegionBiomeCache.RegionBiomeTile cachedTile =
                    com.terrafront.region.terrain.RegionBiomeCache.getCachedTile(level, cx, cz);

            for (int localQX = 9; localQX <= 23; localQX += 2) {
                for (int localQZ = 9; localQZ <= 23; localQZ += 2) {
                    boolean isAquatic;
                    if (cachedTile != null) {
                        isAquatic = com.terrafront.region.terrain.RegionBiomeCache
                                .getPaletteEntry(cachedTile.quartBiomeIndex(localQX, localQZ))
                                .isAquaticOrBeach();
                    } else {
                        net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> biome =
                                ProceduralRegionGenerator.sampleSurfaceBiomeFast(level, startBlockX + localQX * 4, startBlockZ + localQZ * 4);
                        isAquatic = ProceduralRegionGenerator.isOceanBiome(biome)
                                || ProceduralRegionGenerator.isRiverBiome(biome)
                                || ProceduralRegionGenerator.isBeachBiome(biome);
                    }
                    if (isAquatic) {
                        aquaticQuarts++;
                    }
                }
            }

            int centerBlockX = startBlockX + 64;
            int centerBlockZ = startBlockZ + 64;
            net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> centerBiome =
                    ProceduralRegionGenerator.sampleSurfaceBiomeFast(level, centerBlockX, centerBlockZ);
            com.terrafront.region.terrain.TerrainType t = com.terrafront.region.terrain.TerrainType.fromBiome(centerBiome);
            int terrainBonus = switch (t) {
                case PLAINS, SAVANNA, DESERT -> 20;
                case HILLS, BADLANDS -> 5;
                case SWAMP, JUNGLE -> -10;
                case MOUNTAIN, TUNDRA -> -30;
                default -> 0;
            };

            // Fast O(1) regional dryness scoring in MD <= 2 (pure multi-noise, zero 3D noise router getBaseHeight calls)
            int dryNeighbors = 0;
            int waterNeighbors = 0;
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    if (dx == 0 && dz == 0) continue;
                    if (Math.abs(dx) + Math.abs(dz) <= 2) {
                        if (ProceduralRegionGenerator.getInstance().biomeAvailableForBase(level, cx + dx, cz + dz)) {
                            dryNeighbors++;
                        } else {
                            waterNeighbors++;
                        }
                    }
                }
            }
            int neighborScore = (dryNeighbors * 10) - (waterNeighbors * 100);

            return - (aquaticQuarts * 12) + terrainBonus + neighborScore;
        };

        int finalSize = 0;
        int[] chosenCenter = validSpawnCandidates.get(0);

        // Candidate center selection relying purely on strict O(1) footprint validation
        if (rolledTier == 3) {
            int bestScore = Integer.MIN_VALUE;
            int[] bestMega = null;
            for (int[] c : validSpawnCandidates) {
                if (isValidMegaBaseLocation(level, c[0], c[1])) {
                    int sc = scoreCandidate.applyAsInt(c);
                    if (sc > bestScore) {
                        bestScore = sc;
                        bestMega = c;
                    }
                }
            }
            if (bestMega != null) {
                chosenCenter = bestMega;
                finalSize = 3;
            } else {
                finalSize = 0; // Unviable ocean/island cell becomes wilderness; never downgrades to HQ
            }
        } else if (rolledTier == 2) {
            int bestScore = Integer.MIN_VALUE;
            int[] bestBig = null;
            for (int[] c : validSpawnCandidates) {
                if (isValidBigBaseLocation(level, c[0], c[1])) {
                    int sc = scoreCandidate.applyAsInt(c);
                    if (sc > bestScore) {
                        bestScore = sc;
                        bestBig = c;
                    }
                }
            }
            if (bestBig != null) {
                chosenCenter = bestBig;
                finalSize = 2;
            } else {
                finalSize = 0; // Unviable ocean/island cell; never downgrades
            }
        } else if (rolledTier == 1) {
            int bestScore = Integer.MIN_VALUE;
            int[] bestSmall = null;
            for (int[] c : validSpawnCandidates) {
                if (isValidSmallHqLocation(level, c[0], c[1])) {
                    int sc = scoreCandidate.applyAsInt(c);
                    if (sc > bestScore) {
                        bestScore = sc;
                        bestSmall = c;
                    }
                }
            }
            if (bestSmall != null) {
                chosenCenter = bestSmall;
                finalSize = 1;
            } else {
                finalSize = 0;
            }
        }

        CellClusterInfo info = new CellClusterInfo(chosenCenter[0], chosenCenter[1], finalSize, cellFaction);
        CELL_CLUSTER_CACHE.put(cacheKey, info);
        return info;
    }

    private Optional<RegionData.RegionState> generateRegionInternal(ServerLevel level, long worldSeed, int regionX,
            int regionZ, boolean calculateStrength) {
        int separation = getSeparation();
        int baseCellX = Math.floorDiv(regionX, separation);
        int baseCellZ = Math.floorDiv(regionZ, separation);

        int dmzBuffer = ProceduralRegionGenerator.FACTION_BUFFER_DISTANCE;

        // Check if this region is land. If it's ocean, it cannot be claimed by any faction!
        if (level != null && !ProceduralRegionGenerator.getInstance().biomeAvailableForBase(level, regionX, regionZ)) {
            return Optional.empty();
        }

        // Search neighboring cells for the closest valid base center
        int bestDistance = Integer.MAX_VALUE;
        Faction bestFaction = null;
        int bestCenterX = 0;
        int bestCenterZ = 0;
        long bestClusterId = 0L;
        int bestClusterSize = 0;

        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int cellX = baseCellX + dx;
                int cellZ = baseCellZ + dz;

                CellClusterInfo clusterInfo = getOptimalCellCluster(level, worldSeed, cellX, cellZ, separation);
                if (clusterInfo.clusterSize() <= 0) {
                    continue;
                }

                int cx = clusterInfo.cx();
                int cz = clusterInfo.cz();
                Faction cellFaction = clusterInfo.faction();
                int clusterSize = clusterInfo.clusterSize();

                int dist = Math.abs(regionX - cx) + Math.abs(regionZ - cz);
                if (dist < bestDistance) {
                    bestDistance = dist;
                    bestFaction = cellFaction;
                    bestCenterX = cx;
                    bestCenterZ = cz;
                    bestClusterId = RegionData.encodeClusterId(cellX, cellZ);
                    bestClusterSize = clusterSize;
                }
            }
        }

        if (bestFaction != this.faction || bestDistance > 3) {
            return Optional.empty(); // Not claimed by this faction, or too far from any base
        }

        // Check if too close to any rival faction cluster (strict >= FACTION_BUFFER_DISTANCE neutral DMZ using Chebyshev metric)
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                int nCellX = baseCellX + dx;
                int nCellZ = baseCellZ + dz;
                CellClusterInfo nInfo = getOptimalCellCluster(level, worldSeed, nCellX, nCellZ, separation);
                if (nInfo != null && nInfo.clusterSize() > 0 && nInfo.faction() != this.faction && nInfo.faction() != Faction.UNCLAIMED) {
                    int rivalRadius = (nInfo.clusterSize() == 1) ? 1 : nInfo.clusterSize();
                    int chebyshevToRival = Math.max(Math.abs(regionX - nInfo.cx()), Math.abs(regionZ - nInfo.cz()));
                    if (chebyshevToRival <= rivalRadius + dmzBuffer) {
                        return Optional.empty();
                    }
                }
            }
        }

        int relX = regionX - bestCenterX;
        int relZ = regionZ - bestCenterZ;

        ProceduralRegionGenerator regionGen = ProceduralRegionGenerator.getInstance();

        if (bestClusterSize == 3) {
            if (bestDistance <= 2) {
                if (bestDistance == 0) {
                    if (!calculateStrength) {
                        return Optional.of(new RegionData.RegionState(faction, 0.0F, 0.0F, BaseTier.BASE_TIER_3, bestClusterId, null));
                    }
                    ProceduralRegionGenerator.BasePlacementResult res = regionGen.resolveBasePlacement(level, worldSeed, regionX, regionZ, BaseTier.BASE_TIER_3);
                    com.terrafront.region.strength.RegionalStrengthCalculator.RegionalStrength strength =
                            com.terrafront.region.strength.RegionalStrengthCalculator.calculateInitialStrength(level, regionX, regionZ, faction, res.baseTier(), bestClusterId, worldSeed);
                    return Optional.of(new RegionData.RegionState(faction, strength.stability(), strength.resistance(), res.baseTier(), bestClusterId, res.anchor()));
                } else if (bestDistance == 1 && (relX == 0 || relZ == 0)) {
                    if (!calculateStrength) {
                        return Optional.of(new RegionData.RegionState(faction, 0.0F, 0.0F, BaseTier.BASE_TIER_2, bestClusterId, null));
                    }
                    ProceduralRegionGenerator.BasePlacementResult res = regionGen.resolveBasePlacement(level, worldSeed, regionX, regionZ, BaseTier.BASE_TIER_2);
                    com.terrafront.region.strength.RegionalStrengthCalculator.RegionalStrength strength =
                            com.terrafront.region.strength.RegionalStrengthCalculator.calculateInitialStrength(level, regionX, regionZ, faction, res.baseTier(), bestClusterId, worldSeed);
                    return Optional.of(new RegionData.RegionState(faction, strength.stability(), strength.resistance(), res.baseTier(), bestClusterId, res.anchor()));
                }
                if (!calculateStrength) {
                    return Optional.of(new RegionData.RegionState(faction, 0.0F, 0.0F, BaseTier.BASE_TIER_0, bestClusterId, null));
                }
                com.terrafront.region.strength.RegionalStrengthCalculator.RegionalStrength strength =
                        com.terrafront.region.strength.RegionalStrengthCalculator.calculateInitialStrength(level, regionX, regionZ, faction, BaseTier.BASE_TIER_0, bestClusterId, worldSeed);
                return Optional.of(new RegionData.RegionState(faction, strength.stability(), strength.resistance(), BaseTier.BASE_TIER_0, bestClusterId, null));
            } else if (bestDistance == 3) {
                boolean isCardinalTip = (relX == 0 || relZ == 0);
                if (isCardinalTip) {
                    if (!calculateStrength) {
                        return Optional.of(new RegionData.RegionState(faction, 0.0F, 0.0F, BaseTier.BASE_TIER_1, bestClusterId, null));
                    }
                    ProceduralRegionGenerator.BasePlacementResult res = regionGen.resolveBasePlacement(level, worldSeed, regionX, regionZ, BaseTier.BASE_TIER_1);
                    com.terrafront.region.strength.RegionalStrengthCalculator.RegionalStrength strength =
                            com.terrafront.region.strength.RegionalStrengthCalculator.calculateInitialStrength(level, regionX, regionZ, faction, res.baseTier(), bestClusterId, worldSeed);
                    return Optional.of(new RegionData.RegionState(faction, strength.stability(), strength.resistance(), res.baseTier(), bestClusterId, res.anchor()));
                } else {
                    if (shouldIncludeFringe(worldSeed, regionX, regionZ)) {
                        if (!calculateStrength) {
                            return Optional.of(new RegionData.RegionState(faction, 0.0F, 0.0F, BaseTier.BASE_TIER_0, bestClusterId, null));
                        }
                        com.terrafront.region.strength.RegionalStrengthCalculator.RegionalStrength strength =
                                com.terrafront.region.strength.RegionalStrengthCalculator.calculateInitialStrength(level, regionX, regionZ, faction, BaseTier.BASE_TIER_0, bestClusterId, worldSeed);
                        return Optional.of(new RegionData.RegionState(faction, strength.stability(), strength.resistance(), BaseTier.BASE_TIER_0, bestClusterId, null));
                    }
                }
            }
        } else if (bestClusterSize == 2) {
            if (bestDistance == 0) {
                if (!calculateStrength) {
                    return Optional.of(new RegionData.RegionState(faction, 0.0F, 0.0F, BaseTier.BASE_TIER_2, bestClusterId, null));
                }
                ProceduralRegionGenerator.BasePlacementResult res = regionGen.resolveBasePlacement(level, worldSeed, regionX, regionZ, BaseTier.BASE_TIER_2);
                com.terrafront.region.strength.RegionalStrengthCalculator.RegionalStrength strength =
                        com.terrafront.region.strength.RegionalStrengthCalculator.calculateInitialStrength(level, regionX, regionZ, faction, res.baseTier(), bestClusterId, worldSeed);
                return Optional.of(new RegionData.RegionState(faction, strength.stability(), strength.resistance(), res.baseTier(), bestClusterId, res.anchor()));
            } else if (bestDistance == 1) {
                if (!calculateStrength) {
                    return Optional.of(new RegionData.RegionState(faction, 0.0F, 0.0F, BaseTier.BASE_TIER_0, bestClusterId, null));
                }
                com.terrafront.region.strength.RegionalStrengthCalculator.RegionalStrength strength =
                        com.terrafront.region.strength.RegionalStrengthCalculator.calculateInitialStrength(level, regionX, regionZ, faction, BaseTier.BASE_TIER_0, bestClusterId, worldSeed);
                return Optional.of(new RegionData.RegionState(faction, strength.stability(), strength.resistance(), BaseTier.BASE_TIER_0, bestClusterId, null));
            } else if (bestDistance == 2) {
                boolean isCardinalTip = (relX == 0 || relZ == 0);
                if (isCardinalTip) {
                    if (!calculateStrength) {
                        return Optional.of(new RegionData.RegionState(faction, 0.0F, 0.0F, BaseTier.BASE_TIER_1, bestClusterId, null));
                    }
                    ProceduralRegionGenerator.BasePlacementResult res = regionGen.resolveBasePlacement(level, worldSeed, regionX, regionZ, BaseTier.BASE_TIER_1);
                    com.terrafront.region.strength.RegionalStrengthCalculator.RegionalStrength strength =
                            com.terrafront.region.strength.RegionalStrengthCalculator.calculateInitialStrength(level, regionX, regionZ, faction, res.baseTier(), bestClusterId, worldSeed);
                    return Optional.of(new RegionData.RegionState(faction, strength.stability(), strength.resistance(), res.baseTier(), bestClusterId, res.anchor()));
                } else {
                    if (!calculateStrength) {
                        return Optional.of(new RegionData.RegionState(faction, 0.0F, 0.0F, BaseTier.BASE_TIER_0, bestClusterId, null));
                    }
                    com.terrafront.region.strength.RegionalStrengthCalculator.RegionalStrength strength =
                            com.terrafront.region.strength.RegionalStrengthCalculator.calculateInitialStrength(level, regionX, regionZ, faction, BaseTier.BASE_TIER_0, bestClusterId, worldSeed);
                    return Optional.of(new RegionData.RegionState(faction, strength.stability(), strength.resistance(), BaseTier.BASE_TIER_0, bestClusterId, null));
                }
            } else if (bestDistance == 3 && relX != 0 && relZ != 0) {
                if (shouldIncludeFringe(worldSeed, regionX, regionZ)) {
                    if (!calculateStrength) {
                        return Optional.of(new RegionData.RegionState(faction, 0.0F, 0.0F, BaseTier.BASE_TIER_0, bestClusterId, null));
                    }
                    com.terrafront.region.strength.RegionalStrengthCalculator.RegionalStrength strength =
                            com.terrafront.region.strength.RegionalStrengthCalculator.calculateInitialStrength(level, regionX, regionZ, faction, BaseTier.BASE_TIER_0, bestClusterId, worldSeed);
                    return Optional.of(new RegionData.RegionState(faction, strength.stability(), strength.resistance(), BaseTier.BASE_TIER_0, bestClusterId, null));
                }
            }
        } else if (bestClusterSize == 1) {
            // Small HQ (Size 1): 3x3 cross of 5 regions (center BASE_TIER_2 HQ + 4 cardinal BASE_TIER_0)
            // plus 60% deterministic chance to add a BASE_TIER_1 Outpost on each of the 4 diagonal corners.
            if (bestDistance == 0) {
                if (!calculateStrength) {
                    return Optional.of(new RegionData.RegionState(faction, 0.0F, 0.0F, BaseTier.BASE_TIER_2, bestClusterId, null));
                }
                ProceduralRegionGenerator.BasePlacementResult res = regionGen.resolveBasePlacement(level, worldSeed, regionX, regionZ, BaseTier.BASE_TIER_2);
                com.terrafront.region.strength.RegionalStrengthCalculator.RegionalStrength strength =
                        com.terrafront.region.strength.RegionalStrengthCalculator.calculateInitialStrength(level, regionX, regionZ, faction, res.baseTier(), bestClusterId, worldSeed);
                return Optional.of(new RegionData.RegionState(faction, strength.stability(), strength.resistance(), res.baseTier(), bestClusterId, res.anchor()));
            } else if (bestDistance == 1) {
                if (!calculateStrength) {
                    return Optional.of(new RegionData.RegionState(faction, 0.0F, 0.0F, BaseTier.BASE_TIER_0, bestClusterId, null));
                }
                com.terrafront.region.strength.RegionalStrengthCalculator.RegionalStrength strength =
                        com.terrafront.region.strength.RegionalStrengthCalculator.calculateInitialStrength(level, regionX, regionZ, faction, BaseTier.BASE_TIER_0, bestClusterId, worldSeed);
                return Optional.of(new RegionData.RegionState(faction, strength.stability(), strength.resistance(), BaseTier.BASE_TIER_0, bestClusterId, null));
            } else if (bestDistance == 2 && Math.abs(relX) == 1 && Math.abs(relZ) == 1) {
                if (shouldIncludeSmallHqCornerOutpost(worldSeed, regionX, regionZ)) {
                    if (!calculateStrength) {
                        return Optional.of(new RegionData.RegionState(faction, 0.0F, 0.0F, BaseTier.BASE_TIER_1, bestClusterId, null));
                    }
                    ProceduralRegionGenerator.BasePlacementResult res = regionGen.resolveBasePlacement(level, worldSeed, regionX, regionZ, BaseTier.BASE_TIER_1);
                    com.terrafront.region.strength.RegionalStrengthCalculator.RegionalStrength strength =
                            com.terrafront.region.strength.RegionalStrengthCalculator.calculateInitialStrength(level, regionX, regionZ, faction, res.baseTier(), bestClusterId, worldSeed);
                    return Optional.of(new RegionData.RegionState(faction, strength.stability(), strength.resistance(), res.baseTier(), bestClusterId, res.anchor()));
                }
            }
        }

        return Optional.empty();
    }

    private static final int[][] CARDINAL_OFFSETS = new int[][] {
            { 0, -1 }, { 0, 1 }, { -1, 0 }, { 1, 0 }
    };

    public void clearValidityCaches() {
        CELL_CLUSTER_CACHE.clear();
        SMALL_HQ_VALIDITY_CACHE.clear();
        BIG_BASE_VALIDITY_CACHE.clear();
        MEGA_BASE_VALIDITY_CACHE.clear();
        cachedSeed = Long.MIN_VALUE;
    }

    private boolean isValidSmallHqLocation(ServerLevel level, int centerX, int centerZ) {
        if (level == null)
            return true;

        long key = net.minecraft.world.level.ChunkPos.asLong(centerX, centerZ);
        Boolean cached = SMALL_HQ_VALIDITY_CACHE.get(key);
        if (cached != null)
            return cached;

        ProceduralRegionGenerator gen = ProceduralRegionGenerator.getInstance();
        if (!gen.biomeAvailableForBase(level, centerX, centerZ)) {
            SMALL_HQ_VALIDITY_CACHE.put(key, false);
            return false;
        }

        int startBlockX = centerX * RegionData.REGION_SIZE_BLOCKS;
        int startBlockZ = centerZ * RegionData.REGION_SIZE_BLOCKS;
        net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> centerBiome =
                ProceduralRegionGenerator.sampleSurfaceBiomeFast(level, startBlockX + 64, startBlockZ + 64);
        if (ProceduralRegionGenerator.isOceanBiome(centerBiome)
                || ProceduralRegionGenerator.isRiverBiome(centerBiome)
                || ProceduralRegionGenerator.isBeachBiome(centerBiome)) {
            SMALL_HQ_VALIDITY_CACHE.put(key, false);
            return false;
        }

        int cardinalLand = 0;
        for (int[] off : CARDINAL_OFFSETS) {
            if (gen.biomeAvailableForBase(level, centerX + off[0], centerZ + off[1])) {
                cardinalLand++;
            }
        }

        boolean result = (1 + cardinalLand) >= 3;
        SMALL_HQ_VALIDITY_CACHE.put(key, result);
        return result;
    }

    public static boolean isStrictlyValidMegaBaseFootprint(ServerLevel level, int regionX, int regionZ) {
        if (level == null) return true;
        int startBlockX = regionX * RegionData.REGION_SIZE_BLOCKS;
        int startBlockZ = regionZ * RegionData.REGION_SIZE_BLOCKS;

        // 1. Center check: must be dry land (veto ocean, river, beach)
        net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> centerBiome =
                ProceduralRegionGenerator.sampleSurfaceBiomeFast(level, startBlockX + 64, startBlockZ + 64);
        if (ProceduralRegionGenerator.isOceanBiome(centerBiome) ||
                ProceduralRegionGenerator.isRiverBiome(centerBiome) ||
                ProceduralRegionGenerator.isBeachBiome(centerBiome)) {
            return false;
        }

        // 2. Footprint 4 Corners Check (Mega Base footprint: [14..114] in X and Z)
        int minX = startBlockX + 14;
        int maxX = startBlockX + 114;
        int minZ = startBlockZ + 14;
        int maxZ = startBlockZ + 114;

        int[][] corners = new int[][] {
                { minX, minZ }, { maxX, minZ }, { minX, maxZ }, { maxX, maxZ }
        };
        int cornerWater = 0;
        for (int[] c : corners) {
            net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> b =
                    ProceduralRegionGenerator.sampleSurfaceBiomeFast(level, c[0], c[1]);
            if (ProceduralRegionGenerator.isOceanBiome(b) || ProceduralRegionGenerator.isBeachBiome(b)) {
                return false; // Zero ocean or beach at corners
            }
            if (ProceduralRegionGenerator.isRiverBiome(b)) {
                cornerWater++;
            }
        }
        if (cornerWater >= 2) {
            return false; // At most 1 corner river (narrow river bend); >= 2 corners river/water vetoes
        }

        // 3. Footprint 4 Edge Midpoints Check
        int[][] edgeMidpoints = new int[][] {
                { startBlockX + 64, minZ },
                { startBlockX + 64, maxZ },
                { minX, startBlockZ + 64 },
                { maxX, startBlockZ + 64 }
        };
        for (int[] m : edgeMidpoints) {
            net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> b =
                    ProceduralRegionGenerator.sampleSurfaceBiomeFast(level, m[0], m[1]);
            if (ProceduralRegionGenerator.isOceanBiome(b) || ProceduralRegionGenerator.isBeachBiome(b)) {
                return false;
            }
        }

        // 4. Interior grid sampling: 25 points across the 100x100 footprint (step 25 blocks; includes 4 corners once)
        int waterSamples = 0;
        int totalSamples = 0;
        for (int ox = 14; ox <= 114; ox += 25) {
            for (int oz = 14; oz <= 114; oz += 25) {
                totalSamples++;
                net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> b =
                        ProceduralRegionGenerator.sampleSurfaceBiomeFast(level, startBlockX + ox, startBlockZ + oz);
                if (ProceduralRegionGenerator.isOceanBiome(b)) {
                    return false; // Zero ocean inside footprint
                }
                if (ProceduralRegionGenerator.isRiverBiome(b) || ProceduralRegionGenerator.isBeachBiome(b)) {
                    waterSamples++;
                }
            }
        }

        // Water ratio must be <= 12.5% (max 3 river samples across 25 footprint points)
        return ((double) waterSamples / totalSamples) <= 0.125;
    }

    private boolean isValidMegaBaseLocation(ServerLevel level, int centerX, int centerZ) {
        if (level == null)
            return true;

        long key = net.minecraft.world.level.ChunkPos.asLong(centerX, centerZ);
        Boolean cached = MEGA_BASE_VALIDITY_CACHE.get(key);
        if (cached != null)
            return cached;

        // 1. Strict O(1) multi-noise footprint validation for the 100x100 Mega Base
        if (!isStrictlyValidMegaBaseFootprint(level, centerX, centerZ)) {
            MEGA_BASE_VALIDITY_CACHE.put(key, false);
            return false;
        }

        ProceduralRegionGenerator gen = ProceduralRegionGenerator.getInstance();

        // 2. Non-Expendable Core Invariant: ALL 4 cardinal inner regions (MD = 1) MUST be valid dry land!
        // For Mega Base clusters, cardinal MD = 1 regions host Headquarters; they cannot be in water.
        for (int[] off : CARDINAL_OFFSETS) {
            if (!gen.biomeAvailableForBase(level, centerX + off[0], centerZ + off[1])) {
                MEGA_BASE_VALIDITY_CACHE.put(key, false);
                return false;
            }
        }

        // 3. Count valid land regions in MD <= 3 domain (at least 14 out of 25)
        int landCount = 0;
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                if (Math.abs(dx) + Math.abs(dz) <= 3) {
                    if (gen.biomeAvailableForBase(level, centerX + dx, centerZ + dz)) {
                        landCount++;
                    }
                }
            }
        }

        boolean result = landCount >= 14;
        MEGA_BASE_VALIDITY_CACHE.put(key, result);
        return result;
    }

    private boolean isValidBigBaseLocation(ServerLevel level, int centerX, int centerZ) {
        if (level == null)
            return true;

        long key = net.minecraft.world.level.ChunkPos.asLong(centerX, centerZ);
        Boolean cached = BIG_BASE_VALIDITY_CACHE.get(key);
        if (cached != null)
            return cached;

        ProceduralRegionGenerator gen = ProceduralRegionGenerator.getInstance();

        // 1. Center must be valid land
        if (!gen.biomeAvailableForBase(level, centerX, centerZ)) {
            BIG_BASE_VALIDITY_CACHE.put(key, false);
            return false;
        }

        // Center block must not be aquatic
        int startBlockX = centerX * RegionData.REGION_SIZE_BLOCKS;
        int startBlockZ = centerZ * RegionData.REGION_SIZE_BLOCKS;
        net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> centerBiome =
                ProceduralRegionGenerator.sampleSurfaceBiomeFast(level, startBlockX + 64, startBlockZ + 64);
        if (ProceduralRegionGenerator.isOceanBiome(centerBiome) ||
                ProceduralRegionGenerator.isRiverBiome(centerBiome) ||
                ProceduralRegionGenerator.isBeachBiome(centerBiome)) {
            BIG_BASE_VALIDITY_CACHE.put(key, false);
            return false;
        }

        // 2. Non-Expendable Core Invariant: ALL 4 cardinal inner regions (MD = 1) MUST be valid dry land!
        for (int[] off : CARDINAL_OFFSETS) {
            if (!gen.biomeAvailableForBase(level, centerX + off[0], centerZ + off[1])) {
                BIG_BASE_VALIDITY_CACHE.put(key, false);
                return false;
            }
        }

        // 3. Count valid land regions in MD <= 2 domain (at least 7 out of 13)
        int landCount = 0;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                if (Math.abs(dx) + Math.abs(dz) <= 2) {
                    if (gen.biomeAvailableForBase(level, centerX + dx, centerZ + dz)) {
                        landCount++;
                    }
                }
            }
        }

        boolean result = landCount >= 7;
        BIG_BASE_VALIDITY_CACHE.put(key, result);
        return result;
    }

    public static boolean shouldIncludeSmallHqCornerOutpost(long worldSeed, int regionX, int regionZ) {
        long h = hashCell(worldSeed, regionX, regionZ, 7777L);
        return Math.floorMod(h, 100) < SMALL_HQ_CORNER_OUTPOST_CHANCE_PCT;
    }

    public static boolean shouldIncludeFringe(long worldSeed, int regionX, int regionZ) {
        long fringeHash = hashCell(worldSeed, regionX, regionZ, 8888L);
        return Math.floorMod(fringeHash, 100) < FRINGE_CHANCE_PCT;
    }

    private static long hashCell(long worldSeed, int cellX, int cellZ, long salt) {
        long h = worldSeed ^ salt;
        h = h * 6364136223846793005L + cellX;
        h = h * 6364136223846793005L + cellZ;
        h = (h ^ (h >>> 30)) * 0xbf58476d1ce4e5b9L;
        h = (h ^ (h >>> 27)) * 0x94d049bb133111ebL;
        return h ^ (h >>> 31);
    }
}
