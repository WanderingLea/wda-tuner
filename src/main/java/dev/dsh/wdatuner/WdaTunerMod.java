package dev.dsh.wdatuner;

import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

@Mod(WdaTunerMod.MOD_ID)
public class WdaTunerMod {
    public static final String MOD_ID = "wda_tuner";
    public static final Logger LOGGER = LogManager.getLogger("WdaTuner");

    public WdaTunerMod() {
        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, WdaTunerConfig.SPEC, "wda_tuner-common.toml");
        MinecraftForge.EVENT_BUS.register(new WdaSpawnerManager());
        LOGGER.info("[WdaTuner] Registered server-side When Dungeons Arise spawner density & Monster Box tuner.");
    }
}
