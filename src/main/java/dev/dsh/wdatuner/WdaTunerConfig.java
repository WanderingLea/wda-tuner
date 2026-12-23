package dev.dsh.wdatuner;

import net.minecraftforge.common.ForgeConfigSpec;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class WdaTunerConfig {
    public static final ForgeConfigSpec SPEC;

    public static final ForgeConfigSpec.BooleanValue ENABLED;
    public static final ForgeConfigSpec.BooleanValue DEBUG_LOGGING;
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> TARGET_NAMESPACES;

    // Density-gradient spawner reduction
    public static final ForgeConfigSpec.IntValue MIN_SPAWNERS_EXEMPT;
    public static final ForgeConfigSpec.IntValue SMALL_VOLUME_EXEMPT;
    public static final ForgeConfigSpec.DoubleValue SAFE_DENSITY_PER_10K;
    public static final ForgeConfigSpec.DoubleValue DENSE_DENSITY_CAP_PER_10K;
    public static final ForgeConfigSpec.DoubleValue MAX_MEDIUM_REDUCTION;
    public static final ForgeConfigSpec.IntValue LARGE_STRUCTURE_VOLUME_THRESHOLD;
    public static final ForgeConfigSpec.DoubleValue LARGE_STRUCTURE_REDUCTION;

    // Monster Box conversion
    public static final ForgeConfigSpec.BooleanValue ENABLE_MONSTER_BOX_CONVERSION;
    public static final ForgeConfigSpec.DoubleValue MONSTER_BOX_CONVERT_CHANCE;
    public static final ForgeConfigSpec.IntValue MIN_STANDING_SPOTS_STANDARD;
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> FLYING_ENTITIES;
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> STRONG_ELITE_ENTITIES;

    // Adaptive burst counts (strictly 1..4)
    public static final ForgeConfigSpec.IntValue HEAVY_MIN_COUNT;
    public static final ForgeConfigSpec.IntValue HEAVY_MAX_COUNT;
    public static final ForgeConfigSpec.IntValue MEDIUM_MIN_COUNT;
    public static final ForgeConfigSpec.IntValue MEDIUM_MAX_COUNT;
    public static final ForgeConfigSpec.IntValue LIGHT_MIN_COUNT;
    public static final ForgeConfigSpec.IntValue LIGHT_MAX_COUNT;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();

        b.push("general");
        ENABLED = b.comment("Enable WDA Spawner Tuner.")
                .define("enabled", true);
        DEBUG_LOGGING = b.comment("Log detailed per-spawner tuning decisions.")
                .define("debugLogging", false);
        TARGET_NAMESPACES = b.comment("Structure namespaces managed by this tuner (default: dungeons_arise only).")
                .defineListAllowEmpty("targetNamespaces", List.of("dungeons_arise"), o -> o instanceof String);
        b.pop();

        b.push("reduction");
        MIN_SPAWNERS_EXEMPT = b.comment("Structures with total spawner count <= this value are never reduced, and reductions never drop a structure below this floor.")
                .defineInRange("minSpawnersExempt", 3, 0, 64);
        SMALL_VOLUME_EXEMPT = b.comment("Small structures with total bounding volume <= this (blocks^3) and <= 4 spawners are exempt from reduction.")
                .defineInRange("smallVolumeExempt", 8000, 0, 500000);
        SAFE_DENSITY_PER_10K = b.comment("Spawner density (spawners per 10,000 blocks of structure piece volume) below which medium/small structures are not reduced.")
                .defineInRange("safeDensityPer10k", 1.2, 0.0, 100.0);
        DENSE_DENSITY_CAP_PER_10K = b.comment("Spawner density at which medium-structure gradient reduction reaches maxMediumReduction.")
                .defineInRange("denseDensityCapPer10k", 6.0, 0.5, 100.0);
        MAX_MEDIUM_REDUCTION = b.comment("Maximum removal ratio for overly dense medium structures (0.0 - 0.85).")
                .defineInRange("maxMediumReduction", 0.45, 0.0, 0.85);
        LARGE_STRUCTURE_VOLUME_THRESHOLD = b.comment("Structures with total piece volume >= this value (blocks^3) are classified as large structures.")
                .defineInRange("largeStructureVolumeThreshold", 120000, 10000, 5000000);
        LARGE_STRUCTURE_REDUCTION = b.comment("Spawner removal ratio for large structures (default 0.50 = cut 50%).")
                .defineInRange("largeStructureReduction", 0.50, 0.0, 0.85);
        b.pop();

        b.push("monster_box");
        ENABLE_MONSTER_BOX_CONVERSION = b.comment("Convert eligible grounded, non-wall, non-flying WDA spawners into custom Quark Monster Boxes (without Quark extra loot).")
                .define("enableMonsterBoxConversion", true);
        MONSTER_BOX_CONVERT_CHANCE = b.comment("Fraction of eligible surviving WDA spawners converted into Monster Boxes (default 0.50 = 50%).")
                .defineInRange("monsterBoxConvertChance", 0.50, 0.0, 1.0);
        MIN_STANDING_SPOTS_STANDARD = b.comment("Minimum collision-free grounded standing spots around a spawner to convert standard-sized mobs (huge mobs require >= 1).")
                .defineInRange("minStandingSpotsStandard", 2, 1, 8);
        FLYING_ENTITIES = b.comment("Entity IDs always treated as flying/aerial and kept as normal spawners (in addition to all FlyingMob subclasses).")
                .defineListAllowEmpty("flyingEntities", Arrays.asList(
                        "minecraft:phantom",
                        "minecraft:blaze",
                        "minecraft:vex",
                        "minecraft:ghast",
                        "minecraft:bat",
                        "minecraft:bee",
                        "minecraft:allay",
                        "minecraft:parrot",
                        "minecraft:wither",
                        "minecraft:ender_dragon"
                ), o -> o instanceof String);
        STRONG_ELITE_ENTITIES = b.comment("Entity IDs treated as high-threat elites for adaptive burst sizing (1-2 for heavy/huge, 2-3 for medium elites).")
                .defineListAllowEmpty("strongEliteEntities", Arrays.asList(
                        "minecraft:ravager",
                        "minecraft:evoker",
                        "minecraft:vindicator",
                        "minecraft:piglin_brute",
                        "minecraft:wither_skeleton",
                        "minecraft:elder_guardian",
                        "minecraft:warden",
                        "minecraft:illusioner",
                        "minecraft:hoglin",
                        "minecraft:zoglin",
                        "minecraft:iron_golem",
                        "minecraft:shulker"
                ), o -> o instanceof String);
        b.pop();

        b.push("burst_counts");
        HEAVY_MIN_COUNT = b.comment("Min burst spawn count for large-hitbox / mounted / high-HP elite mobs.")
                .defineInRange("heavyMinCount", 1, 1, 4);
        HEAVY_MAX_COUNT = b.comment("Max burst spawn count for large-hitbox / mounted / high-HP elite mobs.")
                .defineInRange("heavyMaxCount", 2, 1, 4);
        MEDIUM_MIN_COUNT = b.comment("Min burst spawn count for medium-strength geared/elite mobs.")
                .defineInRange("mediumMinCount", 2, 1, 4);
        MEDIUM_MAX_COUNT = b.comment("Max burst spawn count for medium-strength geared/elite mobs.")
                .defineInRange("mediumMaxCount", 3, 1, 4);
        LIGHT_MIN_COUNT = b.comment("Min burst spawn count for normal/small mobs.")
                .defineInRange("lightMinCount", 2, 1, 4);
        LIGHT_MAX_COUNT = b.comment("Max burst spawn count for normal/small mobs.")
                .defineInRange("lightMaxCount", 4, 1, 4);
        b.pop();

        SPEC = b.build();
    }

    public static Set<String> getTargetNamespaces() {
        Set<String> set = new HashSet<>();
        for (String s : TARGET_NAMESPACES.get()) {
            if (s != null && !s.isBlank()) set.add(s.trim().toLowerCase());
        }
        return set;
    }

    public static Set<String> getFlyingEntities() {
        Set<String> set = new HashSet<>();
        for (String s : FLYING_ENTITIES.get()) {
            if (s != null && !s.isBlank()) set.add(s.trim().toLowerCase());
        }
        return set;
    }

    public static Set<String> getStrongEliteEntities() {
        Set<String> set = new HashSet<>();
        for (String s : STRONG_ELITE_ENTITIES.get()) {
            if (s != null && !s.isBlank()) set.add(s.trim().toLowerCase());
        }
        return set;
    }

    private WdaTunerConfig() {}
}
