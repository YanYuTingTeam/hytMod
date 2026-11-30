package com.hytmc.mod.ess.option;

import com.netease.mc.pcmod.libs.proxy.IModProxy;
import com.netease.mc.pcmod.libs.util.Compat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiOptions;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiYesNo;
import net.minecraft.client.gui.GuiYesNoCallback;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.settings.GameSettings;
import net.minecraftforge.client.event.GuiScreenEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

public final class OptionsPreset implements IModProxy {
    @Override
    public void onFMLInit(FMLInitializationEvent event) {
        if (Compat.isNewApi()) {
            MinecraftForge.EVENT_BUS.register(new OptionsMenu());
        }
    }

    public static final class OptionsMenu {
        private GuiButton preset;

        @SubscribeEvent
        public void addPreset(GuiScreenEvent.InitGuiEvent.Post event) {
            if (!(event.getGui() instanceof GuiOptions)) {
                return;
            }
            preset = null;
            for (GuiButton button : event.getButtonList()) {
                if (button.id == 200 && button.getButtonWidth() == 200) {
                    // Share the vanilla Done button's row, including at small GUI sizes.
                    button.setWidth(98);
                    preset = new GuiButton(-1, button.x + 102, button.y, 98, 20,
                            I18n.format("ess.options.preset"));
                    break;
                }
            }
            if (preset != null) {
                event.getButtonList().add(preset);
            }
        }

        @SubscribeEvent
        public void confirmPreset(GuiScreenEvent.ActionPerformedEvent.Pre event) {
            if (!(event.getGui() instanceof GuiOptions) || event.getButton() != preset) {
                return;
            }
            event.setCanceled(true);
            Minecraft mc = Minecraft.getMinecraft();
            GuiScreen options = event.getGui();
            mc.displayGuiScreen(new GuiYesNo(new GuiYesNoCallback() {
                @Override
                public void confirmClicked(boolean confirmed, int id) {
                    if (confirmed) {
                        GameSettings settings = mc.gameSettings;
                        if (settings.autoJump || settings.attackIndicator != 0) {
                            settings.autoJump = false;
                            settings.attackIndicator = 0;
                            settings.saveOptions();
                        }
                    }
                    mc.displayGuiScreen(options);
                }
            }, I18n.format("ess.options.preset"), I18n.format("ess.options.preset.confirm"), 0));
        }
    }
}
