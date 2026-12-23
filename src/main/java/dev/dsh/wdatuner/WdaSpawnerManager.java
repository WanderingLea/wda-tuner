package dev.dsh.wdatuner;

import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Server-side coordinator that discovers newly loaded WDA spawners,
 * applies structure-level density-gradient reduction (protecting small structures,
 * scaling medium structures smoothly by density, capping large structures at 50%),
 * and converts 50% of eligible grounded/open/non-flying survivors into
 * custom-NBT Quark Monster Boxes.
 */
public class WdaSpawnerManager {
    private static final int TAG_LIST = 9;
    private static final int TAG_COMPOUND = 10;
    private static final int TAG_ANY_NUMERIC = 99;

    public static final String TAG_PROCESSED = "wda_tuner_processed";
    public static final String TAG_CUSTOM_SPAWNER = "wda_tuner_spawner";

    private static final int SETTLE_DELAY_TICKS = 10;
    private static final int MAX_ENTRIES_PER_TICK = 16;

    private static final class PendingSpawner {
        final ServerLevel level;
        final BlockPos pos;
        final long readyTick;

        PendingSpawner(ServerLevel level, BlockPos pos, long readyTick) {
            this.level = level;
            this.pos = pos;
            this.readyTick = readyTick;
        }
    }

    private final Deque<PendingSpawner> queue = new ArrayDeque<>();
    private final Set<String> queuedKeys = new HashSet<>();

    @SubscribeEvent
    public void onChunkLoad(ChunkEvent.Load event) {
        if (!WdaTunerConfig.ENABLED.get()) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (!(event.getChunk() instanceof LevelChunk chunk)) return;

        Map<BlockPos, BlockEntity> blockEntities = chunk.m_62954_();
        if (blockEntities.isEmpty()) return;

        long readyTick = level.m_46468_() + SETTLE_DELAY_TICKS;
        String dimKey = level.m_46472_().m_135782_().toString();
        for (Map.Entry<BlockPos, BlockEntity> e : blockEntities.entrySet()) {
            if (e.getValue() instanceof SpawnerBlockEntity spawner) {
                if (spawner.getPersistentData().m_128471_(TAG_PROCESSED)) continue;
                BlockPos pos = e.getKey().m_7949_(); // immutable
                String qk = dimKey + "#" + pos.m_121878_();
                if (queuedKeys.add(qk)) {
                    queue.addLast(new PendingSpawner(level, pos, readyTick));
                }
            }
        }
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (!WdaTunerConfig.ENABLED.get()) {
            queue.clear();
            queuedKeys.clear();
            return;
        }
        if (queue.isEmpty()) return;

        int processed = 0;
        int checked = 0;
        int maxScan = queue.size();
        while (!queue.isEmpty() && processed < MAX_ENTRIES_PER_TICK && checked < maxScan) {
            PendingSpawner item = queue.pollFirst();
            checked++;
            if (item == null) break;

            if (item.level.m_46468_() < item.readyTick) {
                queue.addLast(item);
                continue;
            }
            String qk = item.level.m_46472_().m_135782_().toString() + "#" + item.pos.m_121878_();
            queuedKeys.remove(qk);

            if (!item.level.m_46749_(item.pos)) {
                continue;
            }
            BlockEntity be = item.level.m_7702_(item.pos);
            if (!(be instanceof SpawnerBlockEntity spawner)) {
                continue;
            }
            if (spawner.getPersistentData().m_128471_(TAG_PROCESSED)) {
                continue;
            }

            processTargetStructureForSpawner(item.level, item.pos);
            processed++;
        }
    }

    private void processTargetStructureForSpawner(ServerLevel level, BlockPos triggerPos) {
        StructureMatch match = findTargetStructureAt(level, triggerPos);
        if (match == null) {
            // Not inside any target (dungeons_arise) structure — touch NOTHING!
            return;
        }

        StructureStart start = match.start;
        ResourceLocation structId = match.structureId;
        ChunkPos anchor = start.m_163625_();
        String structKey = structId.toString() + "@" + anchor.f_45578_ + "," + anchor.f_45579_;

        WdaTunerSavedData savedData = WdaTunerSavedData.get(level);
        WdaTunerSavedData.StructureRecord record = savedData.getOrCreate(structKey);

        // Scan all currently loaded chunks overlapping the structure's bounding box
        BoundingBox box = start.m_73601_();
        int minCx = box.m_162395_() >> 4;
        int maxCx = box.m_162399_() >> 4;
        int minCz = box.m_162398_() >> 4;
        int maxCz = box.m_162401_() >> 4;

        ServerChunkCache chunkCache = level.m_7726_();
        List<BlockPos> batchUnprocessed = new ArrayList<>();
        int loadedChunkCount = 0;
        int totalBoxChunks = Math.max(1, (maxCx - minCx + 1) * (maxCz - minCz + 1));

        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                LevelChunk chunk = chunkCache.m_7131_(cx, cz); // getChunkNow — never force-loads!
                if (chunk == null) continue;
                loadedChunkCount++;
                for (Map.Entry<BlockPos, BlockEntity> entry : chunk.m_62954_().entrySet()) {
                    if (!(entry.getValue() instanceof SpawnerBlockEntity spawner)) continue;
                    BlockPos bp = entry.getKey().m_7949_();
                    if (!box.m_71051_(bp)) continue;
                    if (spawner.getPersistentData().m_128471_(TAG_PROCESSED)) continue;
                    if (record.processedPositions.contains(bp.m_121878_())) {
                        spawner.getPersistentData().m_128379_(TAG_PROCESSED, true);
                        spawner.m_6596_();
                        continue;
                    }
                    // Verify this spawner actually belongs to this structure
                    if (isPosInStructure(level, bp, match.structure)) {
                        batchUnprocessed.add(bp);
                    }
                }
            }
        }

        if (batchUnprocessed.isEmpty()) return;

        // Compute true piece volume (much more accurate than outer AABB for L-shaped/tower structures)
        long totalPieceVolume = computeTotalPieceVolume(start);
        long loadedCoverageRatioBase = Math.max(1L, loadedChunkCount);
        double loadedFraction = Math.min(1.0, (double) loadedCoverageRatioBase / (double) totalBoxChunks);

        int observedTotalSpawners = record.totalSeen + batchUnprocessed.size();
        int estimatedTotalSpawners = (int) Math.round(observedTotalSpawners / Math.max(0.35, loadedFraction));
        if (estimatedTotalSpawners < observedTotalSpawners) {
            estimatedTotalSpawners = observedTotalSpawners;
        }

        // Compute or reuse the structure's reduction ratio
        double reductionRatio = record.reductionRatio;
        if (reductionRatio < 0.0) {
            reductionRatio = computeGradientReductionRatio(totalPieceVolume, estimatedTotalSpawners);
            record.reductionRatio = reductionRatio;
        }

        // Deterministic spatial ordering so deletions and Monster Box conversions are evenly distributed
        batchUnprocessed.sort(Comparator.comparingLong(BlockPos::m_121878_));
        long seed = level.m_7328_() ^ ((long) anchor.f_45578_ * 341873128712L) ^ ((long) anchor.f_45579_ * 132897987541L) ^ structId.toString().hashCode();
        Random rng = new Random(seed ^ (record.totalSeen * 0x9E3779B97F4A7C15L));

        // Shuffle indices deterministically so removed spawners spread across the entire structure rather than one corner
        List<BlockPos> shuffled = new ArrayList<>(batchUnprocessed);
        java.util.Collections.shuffle(shuffled, rng);

        int minKeepFloor = WdaTunerConfig.MIN_SPAWNERS_EXEMPT.get();
        int currentAliveCount = record.totalKept + record.totalConverted;
        int totalCandidateCount = currentAliveCount + shuffled.size();
        int desiredRemoveFromBatch = (int) Math.round(shuffled.size() * reductionRatio);
        // Never reduce a structure below minSpawnersExempt alive spawners/boxes
        int maxAllowedRemove = Math.max(0, totalCandidateCount - minKeepFloor);
        int toRemove = Math.min(desiredRemoveFromBatch, maxAllowedRemove);

        Block airBlock = BuiltInRegistries.f_256975_.m_7745_(new ResourceLocation("minecraft", "air"));
        Block monsterBoxBlock = findQuarkMonsterBoxBlock();
        boolean allowConvert = WdaTunerConfig.ENABLE_MONSTER_BOX_CONVERSION.get() && monsterBoxBlock != null;
        double convertChance = WdaTunerConfig.MONSTER_BOX_CONVERT_CHANCE.get();

        int batchRemoved = 0;
        int batchConverted = 0;
        int batchKept = 0;

        List<BlockPos> eligibleForBox = new ArrayList<>();
        List<BlockPos> ineligibleKeep = new ArrayList<>();

        for (int i = 0; i < shuffled.size(); i++) {
            BlockPos bp = shuffled.get(i);
            record.processedPositions.add(bp.m_121878_());
            record.totalSeen++;

            if (i < toRemove) {
                level.m_7731_(bp, airBlock.m_49966_(), 2);
                batchRemoved++;
                record.totalRemoved++;
                if (WdaTunerConfig.DEBUG_LOGGING.get()) {
                    WdaTunerMod.LOGGER.info("[WdaTuner] Removed excess spawner in {} at {}", structId, bp);
                }
                continue;
            }

            BlockEntity curBe = level.m_7702_(bp);
            if (!(curBe instanceof SpawnerBlockEntity spawner)) {
                continue;
            }

            if (!allowConvert) {
                ineligibleKeep.add(bp);
                continue;
            }

            CompoundTag fullNbt = spawner.m_187482_();
            WdaSpawnerAnalyzer.EligibilityResult check = WdaSpawnerAnalyzer.evaluateEligibility(level, bp, fullNbt);
            if (check.eligible) {
                eligibleForBox.add(bp);
            } else {
                ineligibleKeep.add(bp);
                if (WdaTunerConfig.DEBUG_LOGGING.get()) {
                    WdaTunerMod.LOGGER.info("[WdaTuner] Kept spawner (ineligible: {}) in {} at {}", check.reason, structId, bp);
                }
            }
        }

        // Convert exact target percentage (default 50%) of eligible grounded/open/non-flying spawners into Monster Boxes
        int targetBoxes = (int) Math.round(eligibleForBox.size() * convertChance);
        if (eligibleForBox.size() == 1 && convertChance > 0.0 && convertChance < 1.0) {
            targetBoxes = rng.nextDouble() < convertChance ? 1 : 0;
        }
        java.util.Collections.shuffle(eligibleForBox, rng);

        for (int i = 0; i < eligibleForBox.size(); i++) {
            BlockPos bp = eligibleForBox.get(i);
            BlockEntity curBe = level.m_7702_(bp);
            if (!(curBe instanceof SpawnerBlockEntity spawner)) continue;

            if (i < targetBoxes && convertSpawnerToMonsterBox(level, bp, spawner, monsterBoxBlock, structId)) {
                batchConverted++;
                record.totalConverted++;
            } else {
                spawner.getPersistentData().m_128379_(TAG_PROCESSED, true);
                spawner.m_6596_();
                batchKept++;
                record.totalKept++;
            }
        }

        for (BlockPos bp : ineligibleKeep) {
            BlockEntity curBe = level.m_7702_(bp);
            if (curBe instanceof SpawnerBlockEntity spawner) {
                spawner.getPersistentData().m_128379_(TAG_PROCESSED, true);
                spawner.m_6596_();
                batchKept++;
                record.totalKept++;
            }
        }

        savedData.markDirty();
        double density = totalPieceVolume > 0 ? (estimatedTotalSpawners * 10000.0 / totalPieceVolume) : 0.0;
        WdaTunerMod.LOGGER.info(
                "[WdaTuner] Tuned {} @ [{},{}] (vol={}, estSpawners={}, density={}/10k, cut={}%): batch={} -> removed={}, monsterBoxes={}, keptSpawners={}",
                structId, anchor.f_45578_, anchor.f_45579_,
                totalPieceVolume, estimatedTotalSpawners,
                String.format("%.2f", density),
                String.format("%.0f", reductionRatio * 100.0),
                batchUnprocessed.size(), batchRemoved, batchConverted, batchKept
        );
    }

    private boolean convertSpawnerToMonsterBox(ServerLevel level, BlockPos pos, SpawnerBlockEntity spawner, Block monsterBoxBlock, ResourceLocation structId) {
        CompoundTag fullSpawnerNbt = spawner.m_187482_(); // saveWithoutMetadata()
        CompoundTag payload = new CompoundTag();
        if (fullSpawnerNbt.m_128425_("SpawnData", TAG_COMPOUND)) {
            payload.m_128365_("SpawnData", fullSpawnerNbt.m_128469_("SpawnData").m_6426_());
        }
        if (fullSpawnerNbt.m_128425_("SpawnPotentials", TAG_LIST)) {
            payload.m_128365_("SpawnPotentials", fullSpawnerNbt.m_128437_("SpawnPotentials", TAG_COMPOUND).m_6426_());
        }
        if (fullSpawnerNbt.m_128425_("SpawnCount", TAG_ANY_NUMERIC)) {
            payload.m_128405_("SpawnCount", fullSpawnerNbt.m_128451_("SpawnCount"));
        }
        payload.m_128359_("StructureId", structId.toString());

        // Replace spawner block with Quark's Monster Box
        level.m_7731_(pos, monsterBoxBlock.m_49966_(), 3);
        BlockEntity newBe = level.m_7702_(pos);
        if (newBe == null) {
            return false;
        }
        newBe.getPersistentData().m_128365_(TAG_CUSTOM_SPAWNER, payload);
        newBe.getPersistentData().m_128379_(TAG_PROCESSED, true);
        newBe.m_6596_();
        return true;
    }

    /**
     * Density-gradient reduction calculation:
     *  - Small or sparse structures (<= minSpawnersExempt or smallVolume with <=4 spawners): 0% cut.
     *  - Large structures (piece volume >= largeStructureVolumeThreshold): largeStructureReduction (default 50%).
     *  - Medium structures: smooth linear gradient from safeDensityPer10k (0%) to denseDensityCapPer10k (maxMediumReduction).
     */
    public static double computeGradientReductionRatio(long pieceVolume, int estimatedSpawners) {
        int minExempt = WdaTunerConfig.MIN_SPAWNERS_EXEMPT.get();
        if (estimatedSpawners <= minExempt) {
            return 0.0;
        }
        if (pieceVolume <= WdaTunerConfig.SMALL_VOLUME_EXEMPT.get() && estimatedSpawners <= minExempt + 1) {
            return 0.0;
        }

        if (pieceVolume >= WdaTunerConfig.LARGE_STRUCTURE_VOLUME_THRESHOLD.get()) {
            return WdaTunerConfig.LARGE_STRUCTURE_REDUCTION.get();
        }

        double density = pieceVolume > 0 ? (estimatedSpawners * 10000.0 / (double) pieceVolume) : 0.0;
        double safeD = WdaTunerConfig.SAFE_DENSITY_PER_10K.get();
        double capD = Math.max(safeD + 0.1, WdaTunerConfig.DENSE_DENSITY_CAP_PER_10K.get());
        if (density <= safeD) {
            return 0.0;
        }
        double t = Math.min(1.0, (density - safeD) / (capD - safeD));
        return t * WdaTunerConfig.MAX_MEDIUM_REDUCTION.get();
    }

    private static long computeTotalPieceVolume(StructureStart start) {
        long sum = 0L;
        List<StructurePiece> pieces = start.m_73602_();
        if (pieces != null && !pieces.isEmpty()) {
            for (StructurePiece p : pieces) {
                BoundingBox pb = p.m_73547_();
                sum += (long) pb.m_71056_() * (long) pb.m_71057_() * (long) pb.m_71058_();
            }
        }
        if (sum <= 0L) {
            BoundingBox b = start.m_73601_();
            sum = (long) b.m_71056_() * (long) b.m_71057_() * (long) b.m_71058_();
        }
        return sum;
    }

    private static final class StructureMatch {
        final Structure structure;
        final StructureStart start;
        final ResourceLocation structureId;

        StructureMatch(Structure structure, StructureStart start, ResourceLocation structureId) {
            this.structure = structure;
            this.start = start;
            this.structureId = structureId;
        }
    }

    private static StructureMatch findTargetStructureAt(ServerLevel level, BlockPos pos) {
        StructureManager mgr = level.m_215010_();
        Map<Structure, LongSet> all = mgr.m_220522_(pos);
        if (all == null || all.isEmpty()) return null;

        Registry<Structure> registry = level.m_9598_().m_175515_(Registries.f_256944_);
        Set<String> targetNamespaces = WdaTunerConfig.getTargetNamespaces();

        for (Structure s : all.keySet()) {
            ResourceLocation id = registry.m_7981_(s);
            if (id == null || !targetNamespaces.contains(id.m_135827_().toLowerCase())) {
                continue;
            }
            StructureStart start = mgr.m_220524_(pos, s);
            if (start != null && start.m_73603_()) {
                return new StructureMatch(s, start, id);
            }
        }
        return null;
    }

    private static boolean isPosInStructure(ServerLevel level, BlockPos pos, Structure structure) {
        StructureStart start = level.m_215010_().m_220524_(pos, structure);
        return start != null && start.m_73603_();
    }

    private static Block findQuarkMonsterBoxBlock() {
        ResourceLocation id = new ResourceLocation("quark", "monster_box");
        if (!BuiltInRegistries.f_256975_.m_7804_(id)) {
            return null;
        }
        return BuiltInRegistries.f_256975_.m_7745_(id);
    }
}
