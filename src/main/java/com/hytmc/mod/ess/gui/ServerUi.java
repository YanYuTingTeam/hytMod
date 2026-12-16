package com.hytmc.mod.ess.gui;

import io.netty.buffer.Unpooled;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiChat;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.network.PacketBuffer;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.network.internal.FMLProxyPacket;
import net.minecraftforge.fml.relauncher.ReflectionHelper;

import java.lang.reflect.Field;
import java.util.Arrays;

public final class ServerUi {
    public static final String CHANNEL = "fg:ui";
    private static final Field TYPE = ReflectionHelper.findField(RenderGameOverlayEvent.class, "type");
    private static final Field SIZE = ReflectionHelper.findField(RenderGameOverlayEvent.class, "resolution");
    private final Minecraft game = Minecraft.getMinecraft();
    private UiLayout hud;
    private Screen active;
    private long world;

    public void hello() {
        if (world == 0) world = System.nanoTime();
        send(1, world, null, 0);
    }

    public void clear() {
        world = 0;
        hud = null;
        dismiss();
    }

    private void dismiss() {
        Screen screen = active;
        active = null;
        if (screen != null && game.currentScreen == screen && game.world != null)
            game.displayGuiScreen(null);
    }

    public void receive(int op, PacketBuffer in) {
        if (world == 0 || game.world == null || game.player == null) return;
        long token = in.readLong();
        if (op == 77 && !in.isReadable()) {
            if (active != null && active.ui.token == token) dismiss();
            if (hud != null && hud.token == token) hud = null;
        } else if (op == 76) {
            UiLayout ui = new UiLayout(token, in);
            if (ui.hud) {
                hud = ui;
                return;
            }
            if (game.currentScreen instanceof GuiContainer) game.player.closeScreen();
            if (game.currentScreen != null
                    && !(game.currentScreen instanceof GuiChat)
                    && game.currentScreen != active) {
                send(11, token, null, 0);
                return;
            }
            active = new Screen(ui);
            game.displayGuiScreen(active);
            if (game.currentScreen != active) {
                active = null;
                send(11, token, null, 0);
            }
        }
    }

    @SubscribeEvent
    public void overlay(RenderGameOverlayEvent.Post event) throws IllegalAccessException {
        if (hud == null
                || TYPE.get(event) != RenderGameOverlayEvent.ElementType.ALL
                || game.gameSettings.hideGUI
                || game.world == null) return;
        ScaledResolution size = (ScaledResolution) SIZE.get(event);
        UiRenderer.draw(hud, size.getScaledWidth(), size.getScaledHeight(), -1, -1);
    }

    static PacketBuffer packet(int op, long token, String button, int mouse) {
        PacketBuffer data = new PacketBuffer(Unpooled.buffer());
        data.writeInt(op);
        data.writeLong(token);
        if (button != null) {
            data.writeString(button);
            data.writeInt(mouse);
        }
        return data;
    }

    private void send(int op, long token, String button, int mouse) {
        if (game.getConnection() != null)
            game.getConnection()
                    .sendPacket(
                            new FMLProxyPacket(packet(op, token, button, mouse), CHANNEL).toC17Packet());
    }

    private final class Screen extends GuiScreen {
        private final UiLayout ui;

        Screen(UiLayout ui) {
            this.ui = ui;
        }

        @Override
        public boolean doesGuiPauseGame() {
            return false;
        }

        @Override
        public void drawScreen(int mouseX, int mouseY, float partialTicks) {
            UiLayout.Part p = UiRenderer.draw(ui, width, height, mouseX, mouseY);
            if (p != null && !p.tip.isEmpty())
                drawHoveringText(Arrays.asList(p.tip.split("\n")), mouseX, mouseY);
        }

        @Override
        protected void mouseClicked(int x, int y, int button) {
            if (active != this || (button != 0 && button != 1)) return;
            UiLayout.Part p = ui.new View(width, height).hit(x, y);
            if (p == null || !p.button) return;
            new GuiButton(0, 0, 0, "").playPressSound(game.getSoundHandler());
            send(13, ui.token, p.id, button);
        }

        @Override
        public void onGuiClosed() {
            if (active == this) {
                active = null;
                send(11, ui.token, null, 0);
            }
        }
    }
}
