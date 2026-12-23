package dev.dsh.wdatuner;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Per-dimension persistent ledger tracking tuned WDA structure instances
 * so late-loading chunks of the same structure reuse the exact same
 * reduction decision and never double-process spawners.
 */
public class WdaTunerSavedData extends SavedData {
    private static final String DATA_NAME = "wda_tuner_data";

    public static final class StructureRecord {
        public double reductionRatio = -1.0; // <0 means not yet decided
        public int totalSeen = 0;
        public int totalRemoved = 0;
        public int totalConverted = 0;
        public int totalKept = 0;
        public final Set<Long> processedPositions = new HashSet<>();
    }

    private final Map<String, StructureRecord> structures = new HashMap<>();

    public static WdaTunerSavedData get(ServerLevel level) {
        return level.m_8895_().m_164861_(WdaTunerSavedData::load, WdaTunerSavedData::new, DATA_NAME);
    }

    public StructureRecord getOrCreate(String structureKey) {
        return structures.computeIfAbsent(structureKey, k -> {
            m_77762_(); // setDirty
            return new StructureRecord();
        });
    }

    public void markDirty() {
        m_77762_();
    }

    public static WdaTunerSavedData load(CompoundTag root) {
        WdaTunerSavedData data = new WdaTunerSavedData();
        ListTag list = root.m_128437_("structures", 10);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.m_128728_(i);
            String key = entry.m_128461_("key");
            if (key == null || key.isEmpty()) continue;
            StructureRecord rec = new StructureRecord();
            rec.reductionRatio = entry.m_128459_("ratio");
            rec.totalSeen = entry.m_128451_("seen");
            rec.totalRemoved = entry.m_128451_("removed");
            rec.totalConverted = entry.m_128451_("converted");
            rec.totalKept = entry.m_128451_("kept");
            long[] posArr = entry.m_128467_("positions");
            if (posArr != null) {
                for (long p : posArr) rec.processedPositions.add(p);
            }
            data.structures.put(key, rec);
        }
        return data;
    }

    @Override
    public CompoundTag m_7176_(CompoundTag root) {
        ListTag list = new ListTag();
        for (Map.Entry<String, StructureRecord> e : structures.entrySet()) {
            StructureRecord rec = e.getValue();
            CompoundTag entry = new CompoundTag();
            entry.m_128359_("key", e.getKey());
            entry.m_128347_("ratio", rec.reductionRatio);
            entry.m_128405_("seen", rec.totalSeen);
            entry.m_128405_("removed", rec.totalRemoved);
            entry.m_128405_("converted", rec.totalConverted);
            entry.m_128405_("kept", rec.totalKept);
            long[] posArr = new long[rec.processedPositions.size()];
            int idx = 0;
            for (Long p : rec.processedPositions) posArr[idx++] = p;
            entry.m_128388_("positions", posArr);
            list.add(entry);
        }
        root.m_128365_("structures", list);
        return root;
    }
}
