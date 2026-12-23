package dev.dsh.wdatuner;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Handles bursting of WDA-converted Quark Monster Boxes:
 *  - Preserves 100% of WDA custom mob NBT (appearance, enchanted gear, attributes, potion effects, drops, riders)
 *  - Computes adaptive count (1..4) based on mob size & strength
 *  - Spawns mobs at verified collision-free floor spots in the same room (no wall suffocation)
 *  - Intentionally omits "quark:monster_box_spawned" so ZERO Quark extra loot is added
 */
public final class WdaMonsterBoxHandler {
    private static final int TAG_STRING = 8;
    private static final int TAG_LIST = 9;
    private static final int TAG_COMPOUND = 10;
    private static final int TAG_ANY_NUMERIC = 99;

    public static boolean tryHandleCustomSpawn(BlockEntity be) {
        if (be == null) return false;
        CompoundTag persistent = be.getPersistentData();
        if (!persistent.m_128425_(WdaSpawnerManager.TAG_CUSTOM_SPAWNER, TAG_COMPOUND)) {
            // Ordinary native Quark Monster Box — let Quark run untouched!
            return false;
        }

        Level rawLevel = be.m_58904_();
        if (!(rawLevel instanceof ServerLevel level)) {
            return true;
        }

        BlockPos pos = be.m_58899_();
        CompoundTag payload = persistent.m_128469_(WdaSpawnerManager.TAG_CUSTOM_SPAWNER);
        RandomSource random = level.f_46441_;

        CompoundTag repRaw = pickWeightedEntityNbt(payload, random);
        CompoundTag repUnwrapped = WdaSpawnerAnalyzer.unwrapFireworkLauncher(repRaw);
        if (repUnwrapped == null) {
            WdaTunerMod.LOGGER.warn("[WdaTuner] Custom Monster Box at {} had empty entity NBT; skipping spawn.", pos);
            return true;
        }

        int origSpawnCount = payload.m_128425_("SpawnCount", TAG_ANY_NUMERIC) ? payload.m_128451_("SpawnCount") : 3;
        int burstCount = WdaSpawnerAnalyzer.computeAdaptiveBurstCount(repUnwrapped, origSpawnCount, random);
        EntityDimensions dims = WdaSpawnerAnalyzer.computeEffectiveDimensions(repUnwrapped);

        List<Vec3> safeSpots = WdaSpawnerAnalyzer.findSafeBurstSpots(level, pos, dims, 2);
        if (safeSpots.isEmpty()) {
            // Ultimate fallback: center of the box (which is being removed on this tick)
            safeSpots = new ArrayList<>();
            safeSpots.add(new Vec3(pos.m_123341_() + 0.5, pos.m_123342_() + 0.1, pos.m_123343_() + 0.5));
        }

        int spawned = 0;
        for (int i = 0; i < burstCount; i++) {
            CompoundTag rawChoice = (i == 0) ? repRaw : pickWeightedEntityNbt(payload, random);
            CompoundTag unwrapped = WdaSpawnerAnalyzer.unwrapFireworkLauncher(rawChoice);
            if (unwrapped == null) continue;

            CompoundTag cleanTag = sanitizeEntityTree(unwrapped.m_6426_());
            Vec3 spot = safeSpots.get(i % safeSpots.size());
            // Slight random jitter inside safe cell only for small mobs, never pushing into walls
            double jitter = dims.f_20377_ <= 0.8f ? 0.15 : 0.0;
            double sx = spot.f_82479_ + (random.m_188500_() - 0.5) * jitter;
            double sy = spot.f_82480_;
            double sz = spot.f_82481_ + (random.m_188500_() - 0.5) * jitter;
            float yaw = random.m_188501_() * 360.0f;

            boolean vanillaMinimal = cleanTag.m_128431_().size() == 1 && cleanTag.m_128425_("id", TAG_STRING);

            Entity spawnedEntity = EntityType.m_20645_(cleanTag, level, entity -> {
                entity.m_7678_(sx, sy, sz, yaw, 0.0f); // moveTo(x,y,z,yaw,pitch)
                // Gentle vertical hop without launching into adjacent walls
                entity.m_20334_(
                        (random.m_188500_() - 0.5) * 0.12,
                        0.15,
                        (random.m_188500_() - 0.5) * 0.12
                );
                // Ensure Quark's extra loot tag is NOT set (preserve WDA-only drops)
                entity.getPersistentData().m_128473_("quark:monster_box_spawned");
                return entity;
            });

            if (spawnedEntity != null) {
                if (vanillaMinimal && spawnedEntity instanceof Mob mob) {
                    mob.m_6518_(level, level.m_6436_(pos), MobSpawnType.SPAWNER, null, null);
                }
                level.m_47205_(spawnedEntity); // addFreshEntityWithPassengers
                spawned++;
            }
        }

        level.m_142346_(null, GameEvent.f_157810_, pos);
        if (WdaTunerConfig.DEBUG_LOGGING.get()) {
            WdaTunerMod.LOGGER.info("[WdaTuner] Burst custom WDA Monster Box at {}: spawned {}/{} of {}",
                    pos, spawned, burstCount, repUnwrapped.m_128461_("id"));
        }
        return true;
    }

    private static CompoundTag pickWeightedEntityNbt(CompoundTag payload, RandomSource random) {
        if (payload.m_128425_("SpawnPotentials", TAG_LIST)) {
            ListTag list = payload.m_128437_("SpawnPotentials", TAG_COMPOUND);
            int totalWeight = 0;
            for (int i = 0; i < list.size(); i++) {
                CompoundTag entry = list.m_128728_(i);
                int w = entry.m_128425_("weight", TAG_ANY_NUMERIC) ? Math.max(1, entry.m_128451_("weight")) : 1;
                totalWeight += w;
            }
            if (totalWeight > 0) {
                int roll = random.m_188503_(totalWeight);
                int acc = 0;
                for (int i = 0; i < list.size(); i++) {
                    CompoundTag entry = list.m_128728_(i);
                    int w = entry.m_128425_("weight", TAG_ANY_NUMERIC) ? Math.max(1, entry.m_128451_("weight")) : 1;
                    acc += w;
                    if (roll < acc) {
                        CompoundTag data = entry.m_128469_("data");
                        if (data.m_128425_("entity", TAG_COMPOUND)) {
                            return data.m_128469_("entity");
                        }
                    }
                }
            }
        }
        if (payload.m_128425_("SpawnData", TAG_COMPOUND)) {
            CompoundTag sd = payload.m_128469_("SpawnData");
            if (sd.m_128425_("entity", TAG_COMPOUND)) {
                return sd.m_128469_("entity");
            }
        }
        return null;
    }

    /**
     * Strips UUID / Pos / Motion / Rotation recursively so multiple spawned clones
     * each get a fresh unique UUID while preserving every custom attribute, effect,
     * armor/hand item, loot table, and passenger rider.
     */
    private static CompoundTag sanitizeEntityTree(CompoundTag tag) {
        tag.m_128473_("UUID");
        tag.m_128473_("Pos");
        tag.m_128473_("Motion");
        tag.m_128473_("Rotation");
        if (tag.m_128425_("Passengers", TAG_LIST)) {
            ListTag passengers = tag.m_128437_("Passengers", TAG_COMPOUND);
            for (int i = 0; i < passengers.size(); i++) {
                sanitizeEntityTree(passengers.m_128728_(i));
            }
        }
        return tag;
    }

    private WdaMonsterBoxHandler() {}
}
