package com.hytmc.mod.ess.option;

import com.hytmc.mod.ess.Ess;
import com.netease.mc.pcmod.libs.util.Compat;
import java.lang.reflect.Method;
import net.minecraftforge.common.config.Config;
import net.minecraftforge.common.config.ConfigCategory;
import net.minecraftforge.common.config.ConfigManager;
import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.common.config.Property;
import net.minecraftforge.fml.client.event.ConfigChangedEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.FMLLog;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.relauncher.Side;

@Config(modid = Ess.ESS_MODID, category = "animations")
public final class AnimationConfig {
    @Config.LangKey("ess.config.smoothSwordBlocking")
    public static boolean smoothSwordBlocking = true;

    @Config.LangKey("ess.config.groundSwing")
    public static boolean groundSwing = true;

    @Config.LangKey("ess.config.smoothSneak")
    public static boolean smoothSneak = true;

    public static void migrateLegacyOptions() {
        Method getConfiguration = Compat.findMethod(ConfigManager.class, "getConfiguration", String.class, String.class);
        if (getConfiguration == null) {
            return;
        }
        try {
            Configuration config = (Configuration)getConfiguration.invoke(null, Ess.ESS_MODID, Ess.ESS_MODID);
            if (config == null) {
                return;
            }
            ConfigCategory category = config.getCategory("animations");
            boolean hadSwingOptions = false;
            boolean anySwingEnabled = false;
            for (String key : new String[] {"swordGroundSwing", "eatingGroundSwing", "drinkingGroundSwing", "bowGroundSwing"}) {
                Property legacy = category.remove(key);
                if (legacy != null) {
                    hadSwingOptions = true;
                    anySwingEnabled |= legacy.getBoolean();
                }
            }
            Property legacyBlocking = category.remove("swordBlocking");
            if (hadSwingOptions || legacyBlocking != null) {
                if (hadSwingOptions) {
                    category.get("groundSwing").set(anySwingEnabled);
                    groundSwing = anySwingEnabled;
                }
                config.save();
            }
        } catch (ReflectiveOperationException exception) {
            FMLLog.log.warn("Could not migrate legacy animation options", exception);
        }
    }

    @Mod.EventBusSubscriber(modid = Ess.ESS_MODID, value = Side.CLIENT)
    public static final class Listener {
        @SubscribeEvent
        public static void onConfigChanged(ConfigChangedEvent.OnConfigChangedEvent event) {
            if (Ess.ESS_MODID.equals(event.getModID())) {
                ConfigManager.sync(Ess.ESS_MODID, Config.Type.INSTANCE);
            }
        }
    }
}
