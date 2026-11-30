package com.mchyt.sidebarmod;

import com.mchyt.sidebarmod.gui.GuiSidebar;
import com.mchyt.sidebarmod.gui.screen.GuiScreenSidebar;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.init.Blocks;
import net.minecraft.scoreboard.ScoreObjective;
import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import org.apache.logging.log4j.Logger;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

@Mod(modid="sidebarmod", name="SidebarMod", acceptedMinecraftVersions="[1.8.9,1.12.2]")
public class SidebarMod {
    public static final String MODID = "sidebarmod";
    public static final String NAME = "SidebarMod";
    public static final String VERSION = "1.0";
    private static GuiSidebar guiSidebar;
    private boolean enabled;
    private static Logger logger;

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        logger = event.getModLog();
        Configuration config = new Configuration(event.getSuggestedConfigurationFile());
        config.load();
        enabled = config.getBoolean("enabled", Configuration.CATEGORY_GENERAL, true,
                "Use the sidebar without red score numbers. Disable to use the client's normal scoreboard.");
        if (config.hasChanged()) {
            config.save();
        }
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        logger.info("DIRT BLOCK >> " + getDirtRegistryName());
        guiSidebar = new GuiSidebar();
        guiSidebar.enabled = enabled;
    }

    public static String getDirtRegistryName() {
        try {
            Method method = Blocks.DIRT.getClass().getMethod("getRegistryName");
            return String.valueOf(method.invoke(Blocks.DIRT));
        } catch (Throwable ignore) {
        }
        try {
            Class<?> blockClass = Class.forName("net.minecraft.block.Block");
            Field registryField = blockClass.getField("blockRegistry");
            Object registry = registryField.get(null);
            Method nameMethod = registry.getClass().getMethod("getNameForObject", blockClass);
            return String.valueOf(nameMethod.invoke(registry, Blocks.DIRT));
        } catch (Throwable ignore) {
        }
        return "minecraft:dirt";
    }

    public GuiSidebar getSidebarGui() {
        return guiSidebar;
    }

    // Object parameters keep the injected descriptor independent of Forge's mapping stage.
    public static boolean renderSidebar(Object objective, Object resolution) {
        if (guiSidebar == null || !guiSidebar.enabled) {
            return false;
        }
        if (!(Minecraft.getMinecraft().currentScreen instanceof GuiScreenSidebar)) {
            guiSidebar.drawSidebar((ScoreObjective) objective, (ScaledResolution) resolution);
        }
        return true;
    }
}

