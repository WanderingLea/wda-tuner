package dev.dsh.wdatuner;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.FlyingMob;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Analyzes WDA spawner NBTs and local world geometry:
 *  - Unwraps harmless firework_rocket (LifeTime <= 2) passenger wrappers used by WDA
 *  - Filters out non-living traps (potions/lightning) and flying/aerial mobs
 *  - Verifies solid floor support (rejects floating/mid-air spawners)
 *  - Verifies non-wall exposure and real entity-hitbox standing room
 *  - Computes adaptive burst count (1..4) based on mob size & strength
 */
public final class WdaSpawnerAnalyzer {

    private static final int TAG_STRING = 8;
    private static final int TAG_LIST = 9;
    private static final int TAG_COMPOUND = 10;
    private static final int TAG_ANY_NUMERIC = 99;

    public enum EntityKind {
        NON_LIVING,
        FLYING,
        GROUND_LIVING
    }

    public static final class EligibilityResult {
        public final boolean eligible;
        public final String reason;
        public final EntityDimensions dimensions;

        public EligibilityResult(boolean eligible, String reason, EntityDimensions dimensions) {
            this.eligible = eligible;
            this.reason = reason;
            this.dimensions = dimensions;
        }
    }

    private static final Map<EntityType<?>, EntityKind> KIND_CACHE = new ConcurrentHashMap<>();
    private static final Direction[] HORIZONTAL_DIRS = {
            Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST
    };

    private static volatile Block cachedLava;
    private static volatile Block cachedFire;
    private static volatile Block cachedSoulFire;
    private static volatile Block cachedCactus;
    private static volatile Block cachedMagma;
    private static volatile boolean blocksInit = false;

    private static void ensureHazardBlocks() {
        if (blocksInit) return;
        cachedLava = BuiltInRegistries.f_256975_.m_7745_(new ResourceLocation("minecraft", "lava"));
        cachedFire = BuiltInRegistries.f_256975_.m_7745_(new ResourceLocation("minecraft", "fire"));
        cachedSoulFire = BuiltInRegistries.f_256975_.m_7745_(new ResourceLocation("minecraft", "soul_fire"));
        cachedCactus = BuiltInRegistries.f_256975_.m_7745_(new ResourceLocation("minecraft", "cactus"));
        cachedMagma = BuiltInRegistries.f_256975_.m_7745_(new ResourceLocation("minecraft", "magma_block"));
        blocksInit = true;
    }

    /**
     * Extracts the primary entity NBT from a spawner's SpawnData (or first SpawnPotential).
     */
    public static CompoundTag extractRepresentativeEntityNbt(CompoundTag spawnerTag) {
        if (spawnerTag == null) return null;
        if (spawnerTag.m_128425_("SpawnData", TAG_COMPOUND)) {
            CompoundTag sd = spawnerTag.m_128469_("SpawnData");
            if (sd.m_128425_("entity", TAG_COMPOUND)) {
                CompoundTag ent = sd.m_128469_("entity");
                if (ent.m_128425_("id", TAG_STRING)) return ent;
            }
        }
        if (spawnerTag.m_128425_("SpawnPotentials", TAG_LIST)) {
            ListTag list = spawnerTag.m_128437_("SpawnPotentials", TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag entry = list.m_128728_(i);
                CompoundTag data = entry.m_128469_("data");
                if (data.m_128425_("entity", TAG_COMPOUND)) {
                    CompoundTag ent = data.m_128469_("entity");
                    if (ent.m_128425_("id", TAG_STRING)) return ent;
                }
            }
        }
        return null;
    }

    /**
     * If WDA wrapped a living mob inside a harmless instant-pop firework_rocket (LifeTime <= 2),
     * return the first living passenger tag (keeping any deeper rider stack intact).
     * Otherwise return the original tag.
     */
    public static CompoundTag unwrapFireworkLauncher(CompoundTag entityTag) {
        if (entityTag == null) return null;
        String id = entityTag.m_128461_("id");
        if ("minecraft:firework_rocket".equals(id) && entityTag.m_128425_("Passengers", TAG_LIST)) {
            int lifeTime = entityTag.m_128451_("LifeTime");
            if (lifeTime <= 2) {
                ListTag passengers = entityTag.m_128437_("Passengers", TAG_COMPOUND);
                for (int i = 0; i < passengers.size(); i++) {
                    CompoundTag p = passengers.m_128728_(i);
                    if (p.m_128425_("id", TAG_STRING)) {
                        return unwrapFireworkLauncher(p);
                    }
                }
            }
        }
        return entityTag;
    }

    /**
     * Collects all entity tags in a passenger tree (root + riders) so we inspect every mob in a stack.
     */
    public static List<CompoundTag> collectPassengerTree(CompoundTag root) {
        List<CompoundTag> all = new ArrayList<>();
        if (root == null) return all;
        all.add(root);
        if (root.m_128425_("Passengers", TAG_LIST)) {
            ListTag passengers = root.m_128437_("Passengers", TAG_COMPOUND);
            for (int i = 0; i < passengers.size(); i++) {
                all.addAll(collectPassengerTree(passengers.m_128728_(i)));
            }
        }
        return all;
    }

    public static EntityKind classifyEntityType(ServerLevel level, EntityType<?> type, String idStr) {
        if (type == null) return EntityKind.NON_LIVING;
        String lower = idStr == null ? "" : idStr.toLowerCase();
        if (WdaTunerConfig.getFlyingEntities().contains(lower)) {
            return EntityKind.FLYING;
        }
        return KIND_CACHE.computeIfAbsent(type, t -> {
            try {
                Entity probe = t.m_20615_(level); // EntityType.create(Level)
                if (probe == null) return EntityKind.NON_LIVING;
                if (probe instanceof FlyingMob) return EntityKind.FLYING;
                if (probe instanceof LivingEntity) return EntityKind.GROUND_LIVING;
                return EntityKind.NON_LIVING;
            } catch (Throwable ex) {
                return EntityKind.NON_LIVING;
            }
        });
    }

    /**
     * Computes effective bounding dimensions for a (possibly stacked/mounted) mob tree.
     */
    public static EntityDimensions computeEffectiveDimensions(CompoundTag unwrappedEntityTag) {
        float maxW = 0.6f;
        float totalH = 0.0f;
        List<CompoundTag> tree = collectPassengerTree(unwrappedEntityTag);
        for (int i = 0; i < tree.size(); i++) {
            String id = tree.get(i).m_128461_("id");
            Optional<EntityType<?>> opt = EntityType.m_20632_(id);
            if (opt.isPresent()) {
                EntityDimensions d = opt.get().m_20680_();
                if (d.f_20377_ > maxW) maxW = d.f_20377_;
                totalH += (i == 0 ? d.f_20378_ : d.f_20378_ * 0.75f);
            }
        }
        if (totalH < 0.8f) totalH = 1.8f;
        return EntityDimensions.m_20395_(maxW, totalH);
    }

    /**
     * Full three-gate eligibility check for converting a WDA spawner into a Quark Monster Box:
     *  Gate 1: Entity must be a grounded LivingEntity (no non-living traps, no flying/aerial mobs).
     *  Gate 2: Spawner must be grounded (solid floor directly underneath within 1-2 blocks, never floating mid-air).
     *  Gate 3: Spawner must NOT be sealed inside a wall and must have enough collision-free standing space
     *          matching the mob's real hitbox.
     */
    public static EligibilityResult evaluateEligibility(ServerLevel level, BlockPos spawnerPos, CompoundTag spawnerTag) {
        // Check all potential entities (both SpawnData and SpawnPotentials)
        List<CompoundTag> candidateEntities = new ArrayList<>();
        CompoundTag rep = extractRepresentativeEntityNbt(spawnerTag);
        if (rep != null) candidateEntities.add(rep);
        if (spawnerTag != null && spawnerTag.m_128425_("SpawnPotentials", TAG_LIST)) {
            ListTag list = spawnerTag.m_128437_("SpawnPotentials", TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag data = list.m_128728_(i).m_128469_("data");
                if (data.m_128425_("entity", TAG_COMPOUND)) {
                    candidateEntities.add(data.m_128469_("entity"));
                }
            }
        }
        if (candidateEntities.isEmpty()) {
            return new EligibilityResult(false, "empty_spawn_data", EntityDimensions.m_20395_(0.6f, 1.95f));
        }

        float worstW = 0.6f;
        float worstH = 1.95f;
        for (CompoundTag raw : candidateEntities) {
            CompoundTag unwrapped = unwrapFireworkLauncher(raw);
            if (unwrapped == null) {
                return new EligibilityResult(false, "null_unwrapped_entity", EntityDimensions.m_20395_(0.6f, 1.95f));
            }
            List<CompoundTag> tree = collectPassengerTree(unwrapped);
            boolean hasLiving = false;
            for (CompoundTag node : tree) {
                String id = node.m_128461_("id");
                Optional<EntityType<?>> opt = EntityType.m_20632_(id);
                if (opt.isEmpty()) {
                    return new EligibilityResult(false, "unknown_entity:" + id, EntityDimensions.m_20395_(0.6f, 1.95f));
                }
                EntityKind kind = classifyEntityType(level, opt.get(), id);
                if (kind == EntityKind.FLYING) {
                    return new EligibilityResult(false, "flying_mob:" + id, opt.get().m_20680_());
                }
                if (kind == EntityKind.NON_LIVING) {
                    return new EligibilityResult(false, "non_living_trap:" + id, opt.get().m_20680_());
                }
                hasLiving = true;
            }
            if (!hasLiving) {
                return new EligibilityResult(false, "no_living_mob", EntityDimensions.m_20395_(0.6f, 1.95f));
            }
            EntityDimensions dims = computeEffectiveDimensions(unwrapped);
            if (dims.f_20377_ > worstW) worstW = dims.f_20377_;
            if (dims.f_20378_ > worstH) worstH = dims.f_20378_;
        }
        EntityDimensions requiredDims = EntityDimensions.m_20395_(worstW, worstH);

        // Gate 2: Grounded check — reject floating / mid-air spawners!
        // Require sturdy top face at pos.below() OR (air at pos.below() and sturdy floor at pos.below(2)).
        BlockPos below1 = spawnerPos.m_7495_();
        BlockPos below2 = below1.m_7495_();
        BlockState stateBelow1 = level.m_8055_(below1);
        BlockState stateBelow2 = level.m_8055_(below2);
        boolean grounded = stateBelow1.m_60783_(level, below1, Direction.UP)
                || (isPassable(level, below1, stateBelow1) && stateBelow2.m_60783_(level, below2, Direction.UP));
        if (!grounded) {
            return new EligibilityResult(false, "floating_midair", requiredDims);
        }

        // Gate 3a: Exposure check — must NOT be buried inside a solid wall/pillar/floor!
        // Require at least 1 open horizontal face (preferred) or open top face with open horizontal neighbor above.
        List<BlockPos> exposedFaces = findExposedOpenSides(level, spawnerPos);
        if (exposedFaces.isEmpty()) {
            return new EligibilityResult(false, "embedded_in_wall", requiredDims);
        }

        // Gate 3b: Standing room check using the real entity hitbox!
        List<Vec3> safeSpots = findSafeStandingSpots(level, spawnerPos, requiredDims, 1, exposedFaces);
        int minSpots = requiredDims.f_20377_ >= 1.25f ? 1 : WdaTunerConfig.MIN_STANDING_SPOTS_STANDARD.get();
        if (safeSpots.size() < minSpots) {
            // Try radius 2 only if the immediate ring had at least 1 open adjacent spot (so it's a real room, not a sealed wall!)
            if (!safeSpots.isEmpty()) {
                List<Vec3> wider = findSafeStandingSpots(level, spawnerPos, requiredDims, 2, exposedFaces);
                if (wider.size() >= minSpots) {
                    return new EligibilityResult(true, "ok_radius2", requiredDims);
                }
            }
            return new EligibilityResult(false, "insufficient_standing_room(" + safeSpots.size() + "<" + minSpots + ")", requiredDims);
        }

        return new EligibilityResult(true, "ok(" + safeSpots.size() + "_spots)", requiredDims);
    }

    public static List<BlockPos> findExposedOpenSides(ServerLevel level, BlockPos pos) {
        List<BlockPos> open = new ArrayList<>();
        for (Direction dir : HORIZONTAL_DIRS) {
            BlockPos adj = pos.m_121945_(dir);
            if (isPassable(level, adj, level.m_8055_(adj))) {
                open.add(adj);
            }
        }
        // Also allow spawner flush in the floor (top exposed + at least 2 horizontal neighbors of top open)
        BlockPos above = pos.m_7494_();
        if (isPassable(level, above, level.m_8055_(above))) {
            int horizAroundAbove = 0;
            for (Direction dir : HORIZONTAL_DIRS) {
                BlockPos adj = above.m_121945_(dir);
                if (isPassable(level, adj, level.m_8055_(adj))) horizAroundAbove++;
            }
            if (horizAroundAbove >= 2) {
                open.add(above);
            }
        }
        return open;
    }

    /**
     * Finds verified collision-free, floor-supported, non-hazardous standing positions
     * reachable from the spawner's exposed room side (no spawning through solid walls!).
     */
    public static List<Vec3> findSafeStandingSpots(ServerLevel level, BlockPos center, EntityDimensions dims, int radius, List<BlockPos> exposedAnchors) {
        ensureHazardBlocks();
        List<Vec3> result = new ArrayList<>();
        Vec3 rayOrigin = exposedAnchors != null && !exposedAnchors.isEmpty()
                ? Vec3.m_82512_(exposedAnchors.get(0))
                : Vec3.m_82512_(center.m_7494_());

        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    BlockPos footPos = center.m_7918_(dx, dy, dz);
                    // Ignore the center block itself while the spawner/box is still present
                    // (when bursting, box is about to be removed, handled separately by includeCenter)
                    if (dx == 0 && dy == 0 && dz == 0 && !isPassable(level, footPos, level.m_8055_(footPos))) {
                        continue;
                    }
                    if (!isValidStandingSpot(level, footPos, dims, rayOrigin, exposedAnchors)) {
                        continue;
                    }
                    result.add(new Vec3(footPos.m_123341_() + 0.5, footPos.m_123342_(), footPos.m_123343_() + 0.5));
                }
            }
        }
        return result;
    }

    /**
     * Same as findSafeStandingSpots, but also tests center itself (treating center as air because
     * the Monster Box is being destroyed at the moment of burst).
     */
    public static List<Vec3> findSafeBurstSpots(ServerLevel level, BlockPos center, EntityDimensions dims, int radius) {
        List<BlockPos> exposed = findExposedOpenSides(level, center);
        List<Vec3> spots = findSafeStandingSpots(level, center, dims, radius, exposed);

        // Also check if center itself (once box disappears) is a valid grounded spot!
        BlockPos belowCenter = center.m_7495_();
        BlockState belowState = level.m_8055_(belowCenter);
        if (belowState.m_60783_(level, belowCenter, Direction.UP) && !isHazardous(belowState)) {
            boolean clearAbove = true;
            int neededH = Math.max(1, (int) Math.ceil(dims.f_20378_));
            for (int y = 1; y < neededH; y++) {
                BlockPos up = center.m_7918_(0, y, 0);
                BlockState s = level.m_8055_(up);
                if (!isPassable(level, up, s) || isHazardous(s)) {
                    clearAbove = false;
                    break;
                }
            }
            if (clearAbove && dims.f_20377_ <= 0.95f) {
                spots.add(0, new Vec3(center.m_123341_() + 0.5, center.m_123342_(), center.m_123343_() + 0.5));
            }
        }

        if (spots.isEmpty() && radius < 2) {
            spots = findSafeStandingSpots(level, center, dims, 2, exposed);
        }
        return spots;
    }

    private static boolean isValidStandingSpot(ServerLevel level, BlockPos footPos, EntityDimensions dims, Vec3 fallbackRayOrigin, List<BlockPos> exposedAnchors) {
        BlockPos floorPos = footPos.m_7495_();
        BlockState floorState = level.m_8055_(floorPos);
        if (!floorState.m_60783_(level, floorPos, Direction.UP) || isHazardous(floorState)) {
            return false;
        }
        BlockState footState = level.m_8055_(footPos);
        if (!isPassable(level, footPos, footState) || isHazardous(footState)) {
            return false;
        }
        if (!footState.m_60819_().m_76178_()) {
            // Avoid spawning submerged in fluids (lava/water traps)
            return false;
        }

        // Exact AABB collision test against the world
        double cx = footPos.m_123341_() + 0.5;
        double cy = footPos.m_123342_();
        double cz = footPos.m_123343_() + 0.5;
        AABB box = dims.m_20384_(cx, cy, cz);
        if (!level.m_45772_(box)) {
            return false;
        }

        // Verify head block isn't hazardous
        BlockPos headPos = footPos.m_7494_();
        if (isHazardous(level.m_8055_(headPos))) {
            return false;
        }

        // Ensure line-of-sight from at least one exposed open side of the spawner (same room, not through a wall!)
        Vec3 targetMid = new Vec3(cx, cy + Math.min(0.9, dims.f_20378_ * 0.5), cz);
        if (exposedAnchors != null && !exposedAnchors.isEmpty()) {
            for (BlockPos anchor : exposedAnchors) {
                if (anchor.equals(footPos) || anchor.equals(headPos)) return true;
                if (hasUnobstructedLine(level, Vec3.m_82512_(anchor), targetMid, footPos)) {
                    return true;
                }
            }
            return false;
        }
        return hasUnobstructedLine(level, fallbackRayOrigin, targetMid, footPos);
    }

    private static boolean hasUnobstructedLine(ServerLevel level, Vec3 from, Vec3 to, BlockPos targetPos) {
        if (from.m_82557_(to) < 0.05) return true;
        ClipContext ctx = new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, null);
        BlockHitResult hit = level.m_45547_(ctx);
        return hit.m_6662_() == HitResult.Type.MISS || hit.m_82425_().equals(targetPos);
    }

    public static boolean isPassable(ServerLevel level, BlockPos pos, BlockState state) {
        return state.m_60795_() || state.m_60812_(level, pos).m_83281_();
    }

    private static boolean isHazardous(BlockState state) {
        ensureHazardBlocks();
        Block blk = state.m_60734_();
        return blk == cachedLava || blk == cachedFire || blk == cachedSoulFire || blk == cachedCactus || blk == cachedMagma;
    }

    /**
     * Computes adaptive burst count in [1, 4] based on mob hitbox size, HP/attributes,
     * enchanted equipment, mounted riders, and elite entity list.
     */
    public static int computeAdaptiveBurstCount(CompoundTag unwrappedEntityTag, int originalSpawnCount, RandomSource random) {
        EntityDimensions dims = computeEffectiveDimensions(unwrappedEntityTag);
        float width = dims.f_20377_;
        float height = dims.f_20378_;
        double volume = width * width * height;

        List<CompoundTag> tree = collectPassengerTree(unwrappedEntityTag);
        boolean mounted = tree.size() > 1;
        double maxHp = 20.0;
        int enchantedPieces = 0;
        boolean strongElite = false;
        Set<String> eliteSet = WdaTunerConfig.getStrongEliteEntities();

        for (CompoundTag node : tree) {
            String id = node.m_128461_("id").toLowerCase();
            if (eliteSet.contains(id)) strongElite = true;

            if (node.m_128425_("Health", TAG_ANY_NUMERIC)) {
                double hp = node.m_128457_("Health");
                if (hp > maxHp) maxHp = hp;
            }
            if (node.m_128425_("Attributes", TAG_LIST)) {
                ListTag attrs = node.m_128437_("Attributes", TAG_COMPOUND);
                for (int i = 0; i < attrs.size(); i++) {
                    CompoundTag attr = attrs.m_128728_(i);
                    String name = attr.m_128461_("Name");
                    if ("minecraft:generic.max_health".equals(name) || "generic.max_health".equals(name)) {
                        double base = attr.m_128459_("Base");
                        if (base > maxHp) maxHp = base;
                    }
                }
            }
            enchantedPieces += countEnchantedItems(node, "ArmorItems");
            enchantedPieces += countEnchantedItems(node, "HandItems");
        }

        int minC;
        int maxC;

        // Tier 1: Heavy / Huge / Boss-like Elite (1..2)
        // e.g., Ravager, mounted elite stacks, huge hitbox (width >= 1.25 or height >= 2.35 or volume >= 3.2), or very high HP >= 45
        if (width >= 1.25f || height >= 2.35f || volume >= 3.2 || mounted || maxHp >= 45.0 || (strongElite && (enchantedPieces >= 2 || maxHp >= 30.0))) {
            minC = WdaTunerConfig.HEAVY_MIN_COUNT.get();
            maxC = WdaTunerConfig.HEAVY_MAX_COUNT.get();
        }
        // Tier 2: Medium-strength Elite or heavily geared mob (2..3)
        else if (strongElite || maxHp >= 28.0 || enchantedPieces >= 2 || width >= 0.95f) {
            minC = WdaTunerConfig.MEDIUM_MIN_COUNT.get();
            maxC = WdaTunerConfig.MEDIUM_MAX_COUNT.get();
        }
        // Tier 3: Standard/small regular mob (2..4)
        else {
            minC = WdaTunerConfig.LIGHT_MIN_COUNT.get();
            maxC = WdaTunerConfig.LIGHT_MAX_COUNT.get();
        }

        if (originalSpawnCount > 0 && originalSpawnCount < maxC) {
            // Respect very low original spawn counts gently (e.g. SpawnCount=1 elite -> cap at max(minC, 2))
            maxC = Math.max(minC, Math.min(maxC, originalSpawnCount + 1));
        }

        minC = Math.max(1, Math.min(4, minC));
        maxC = Math.max(minC, Math.min(4, maxC));
        return minC + random.m_188503_(maxC - minC + 1);
    }

    private static int countEnchantedItems(CompoundTag entityTag, String listKey) {
        if (!entityTag.m_128425_(listKey, TAG_LIST)) return 0;
        ListTag items = entityTag.m_128437_(listKey, TAG_COMPOUND);
        int count = 0;
        for (int i = 0; i < items.size(); i++) {
            CompoundTag item = items.m_128728_(i);
            if (item.m_128425_("tag", TAG_COMPOUND)) {
                CompoundTag itemTag = item.m_128469_("tag");
                if (itemTag.m_128425_("Enchantments", TAG_LIST) && itemTag.m_128437_("Enchantments", TAG_COMPOUND).size() > 0) {
                    count++;
                }
            }
        }
        return count;
    }

    private WdaSpawnerAnalyzer() {}
}
