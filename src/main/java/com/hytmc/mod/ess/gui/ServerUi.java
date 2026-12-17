package com.hytmc.mod.ess.gui;

import com.hytmc.mod.ess.AssetProtocol;
import com.hytmc.mod.ess.player.nametag.PlateTextures;
import com.netease.mc.pcmod.libs.util.Compat;
import io.netty.buffer.Unpooled;

import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.ISound;
import net.minecraft.client.audio.PositionedSoundRecord;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiChat;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.network.PacketBuffer;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.client.event.GuiOpenEvent;
import net.minecraftforge.client.event.GuiScreenEvent;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.InputEvent;
import net.minecraftforge.fml.common.network.internal.FMLProxyPacket;
import net.minecraftforge.fml.relauncher.ReflectionHelper;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.Display;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;

public final class ServerUi {
    public static final String CHANNEL = "fg:ui";
    private static final Field TYPE =
            ReflectionHelper.findField(RenderGameOverlayEvent.class, "type");
    private static final Field SIZE =
            ReflectionHelper.findField(RenderGameOverlayEvent.class, "resolution");
    private static final Field BUTTONS =
            ReflectionHelper.findField(GuiScreen.class, new String[] {"buttonList", "field_146292_n"});
    private final Minecraft game = Minecraft.getMinecraft();
    private final boolean[] hudPressed = new boolean[2];
    private final ServerKeys keys = new ServerKeys(
            code -> code >= 1000 ? Mouse.isButtonDown(code - 1000) : Keyboard.isKeyDown(code),
            (token, index, state) -> send(15, token, null, (index << 8) | state));
    private UiLayout hud;
    private Screen active;
    // 资源未下载完的界面先挂起, 全部就绪或失败后再真正显示.
    private UiLayout pendingGui, pendingHud;
    private int pendingTicks;
    private long world;
    private int screenW, screenH;

    public void hello() {
        if (world == 0) world = System.nanoTime();
        size(true);
        send(1, world, null, 0);
        send(14, world, null, 0);
    }

    private void size(boolean force) {
        ScaledResolution r = new ScaledResolution(game);
        int w = r.getScaledWidth(), h = r.getScaledHeight();
        if (!force && screenW == w && screenH == h) return;
        screenW = w;
        screenH = h;
        send(2, world, null, (w << 16) | h);
    }

    public void tick(int ticks) {
        if (world == 0) return;
        if (ticks % 5 == 0) size(false);
        keys.tick(playing(), ticks);
        if (active != null) active.ui.move(active.ui.ticks + 1);
        tickPending();
        if (hud == null) return;
        hud.move(hud.ticks + 1);
        if (hud.lifetime > 0 && hud.ticks >= hud.lifetime) {
            send(11, hud.token, null, 0);
            hud = null;
        }
    }

    public void clear() {
        world = 0;
        keys.clear();
        Arrays.fill(hudPressed, false);
        hud = null;
        pendingGui = null;
        pendingHud = null;
        pendingTicks = 0;
        dismiss();
    }

    private void tickPending() {
        if (pendingGui == null && pendingHud == null) return;
        pendingTicks++;
        if (pendingGui != null) {
            if (assetsReady(pendingGui) || pendingTicks > 400) {
                UiLayout ui = pendingGui;
                pendingGui = null;
                showGui(ui);
            } else preload(pendingGui);
        }
        if (pendingHud != null) {
            if (assetsReady(pendingHud) || pendingTicks > 400) {
                UiLayout ui = pendingHud;
                pendingHud = null;
                showHud(ui);
            } else preload(pendingHud);
        }
    }

    /** 所有服务端图片都已在内存中, 或重试多次已判定失败. */
    private static boolean assetsReady(UiLayout ui) {
        for (String hash : ui.assets())
            if (!PlateTextures.loaded(hash) && !PlateTextures.failed(hash)) return false;
        return true;
    }

    private static void preload(UiLayout ui) {
        for (String hash : ui.assets()) PlateTextures.request(hash);
    }

    private void showHud(UiLayout ui) {
        long token = ui.token;
        if (hud != null && hud.token == token) ui.resume(hud);
        else if (ui.extended) send(12, token, null, 0);
        hud = ui;
    }

    private void showGui(UiLayout ui) {
        long token = ui.token;
        if (active != null && active.ui.token == token && game.currentScreen == active) {
            active.layout(ui);
            return;
        }
        if (game.currentScreen instanceof GuiContainer) game.player.closeScreen();
        if (game.currentScreen != null
                && !isChat(game.currentScreen)
                && game.currentScreen != active) {
            send(11, token, null, 0);
            return;
        }
        active = new Screen(ui);
        game.displayGuiScreen(active);
        if (game.currentScreen != active) {
            active = null;
            send(11, token, null, 0);
        } else if (ui.extended) send(12, token, null, 0);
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
        if (op == 81) {
            if (token == world) keys.receive(in);
        } else if (op == 82 || op == 83 || op == UiLayout.SELECT_TAB || op == UiLayout.HOVER_CLICK) {
            // 更新必须落在最新的布局上, 包括同窗口重排后还在等待图片的布局.
            UiLayout ui =
                    pendingGui != null && pendingGui.token == token ? pendingGui
                            : active != null && game.currentScreen == active && active.ui.token == token
                                    ? active.ui : null;
            if (ui != null) {
                if (op == 82) ui.readSubmissions(in);
                else if (op == UiLayout.SELECT_TAB) ui.readTab(in);
                else if (op == UiLayout.HOVER_CLICK) {
                    if (!in.isReadable()) ui.hoverClick = true;
                } else ui.readInputError(in);
            }
        } else if (op == AssetProtocol.NEED) {
            int count = in.readInt();
            if (count < 0 || count > AssetProtocol.MAX_HASHES) return;
            List<String> hashes = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                String hash = in.readString(64);
                if (!AssetProtocol.isHash(hash)) return;
                hashes.add(hash);
            }
            if (in.isReadable()) return;
            announceAssets(token, hashes);
        } else if (op == 77 && !in.isReadable()) {
            if (pendingGui != null && pendingGui.token == token) pendingGui = null;
            if (pendingHud != null && pendingHud.token == token) pendingHud = null;
            if (active != null && active.ui.token == token) dismiss();
            if (hud != null && hud.token == token) hud = null;
        } else if (op == 76 || op == 80 || op == UiLayout.INTERACTIVE || op == UiLayout.MODEL_UI) {
            UiLayout ui = UiLayout.read(op, token, in);
            if (ui.hud) {
                pendingHud = null;
                if (!assetsReady(ui)) {
                    pendingHud = ui;
                    pendingTicks = 0;
                    preload(ui);
                    return;
                }
                showHud(ui);
                return;
            }
            pendingGui = null;
            if (!assetsReady(ui)) {
                pendingGui = ui;
                pendingTicks = 0;
                preload(ui);
                return;
            }
            showGui(ui);
        }
    }

    // 服务端通知界面需要的资源: 本地内存或 YanYuTing 永久缓存已有就直接读取, 只把缺少的上报给服务端.
    private void announceAssets(long token, List<String> hashes) {
        List<String> missing = PlateTextures.missing(hashes);
        PlateTextures.expect(missing);
        send(new PacketBuffer(Unpooled.wrappedBuffer(AssetProtocol.encodeMissing(token, missing))));
    }

    private boolean playing() {
        return world != 0 && game.player != null && game.world != null && game.currentScreen == null
                && game.inGameHasFocus && Display.isActive();
    }

    @SubscribeEvent
    public void keyboard(InputEvent.KeyInputEvent event) {
        if (playing() && !Keyboard.isRepeatEvent())
            keys.input(Keyboard.getEventKey(), Keyboard.getEventKeyState());
    }

    @SubscribeEvent
    public void mouse(InputEvent.MouseInputEvent event) {
        int button = Mouse.getEventButton();
        if (button >= 0 && button <= 2 && playing())
            keys.input(1000 + button, Mouse.getEventButtonState());
    }

    private static boolean isChat(GuiScreen screen) {
        if (screen == null) return false;
        if (screen instanceof GuiChat) return true;
        // VexView 的频道聊天直接继承 GuiScreen, 不依赖它的类加载.
        String name = screen.getClass().getName();
        return name.equals("lk.vexview.chat.CustomChatGui")
                || name.equals("lk.vexview.mc1122.chat.CustomChatGui");
    }

    private boolean hudPointer(int x, int y) throws IllegalAccessException {
        GuiScreen screen = game.currentScreen;
        if (hud == null
                || !hud.extended
                || game.gameSettings.hideGUI
                || game.world == null
                || !isChat(screen)
                || y >= screen.height - 14
                || ChatEmojiPicker.covers(x, y)) return false;
        @SuppressWarnings("unchecked")
        List<GuiButton> buttons = (List<GuiButton>) BUTTONS.get(screen);
        for (GuiButton b : buttons) {
            if (b.visible && x >= b.x && x < b.x + b.width && y >= b.y && y < b.y + b.height)
                return false;
        }
        return true;
    }

    @SubscribeEvent
    public void overlay(RenderGameOverlayEvent.Post event) throws IllegalAccessException {
        if (TYPE.get(event) != RenderGameOverlayEvent.ElementType.ALL
                || game.gameSettings.hideGUI
                || game.world == null) return;
        ScaledResolution size = (ScaledResolution) SIZE.get(event);
        int w = size.getScaledWidth(), h = size.getScaledHeight();
        // 只画 HUD 叠加层, 不打开 GuiScreen, 等待图片时鼠标仍保持抓取.
        if (pendingGui != null) UiRenderer.drawLoading(w, h, pendingTicks);
        if (hud == null) return;
        int x = Mouse.getX() * w / game.displayWidth,
                y = h - Mouse.getY() * h / game.displayHeight - 1;
        if (!hudPointer(x, y)) x = y = Integer.MIN_VALUE;
        UiRenderer.draw(hud, w, h, x, y);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void hidePreviewName(RenderLivingEvent.Specials.Pre<?> event) {
        if (UiEntity.drawing()) event.setCanceled(true);
    }

    @SubscribeEvent
    public void screenChanged(GuiOpenEvent event) {
        Arrays.fill(hudPressed, false);
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public void hudClick(GuiScreenEvent.MouseInputEvent.Pre event) throws IllegalAccessException {
        int button = Mouse.getEventButton();
        if (button < 0 || button >= hudPressed.length) return;
        if (!Mouse.getEventButtonState()) {
            if (hudPressed[button]) event.setCanceled(true);
            hudPressed[button] = false;
            return;
        }
        if (hud == null || game.currentScreen == null) return;
        int w = game.currentScreen.width, h = game.currentScreen.height;
        int x = Mouse.getEventX() * w / game.displayWidth,
                y = h - Mouse.getEventY() * h / game.displayHeight - 1;
        if (!hudPointer(x, y)) return;
        UiLayout.Part p = hud.new View(w, h).hit(x, y);
        if (p == null || !p.button) return;
        hudPressed[button] = true;
        event.setCanceled(true);
        click(hud, p, button);
    }

    // 1.8.9 的 random.click 与按下按钮是两个独立的音效事件. 1.12.2 改用 ui.button.click.
    private static final Method LEGACY_CLICK = legacyClick();

    private static Method legacyClick() {
        if (Compat.isNewApi()) return null;
        Method m = Compat.findMethod(PositionedSoundRecord.class, "func_147674_a", ResourceLocation.class, float.class);
        return m != null ? m : Compat.findMethod(PositionedSoundRecord.class, "create", ResourceLocation.class, float.class);
    }

    static void playHoverSound() {
        Minecraft mc = Minecraft.getMinecraft();
        if (LEGACY_CLICK != null) {
            try {
                ISound sound = (ISound) LEGACY_CLICK.invoke(null, new ResourceLocation("random.click"), 1f);
                mc.getSoundHandler().playSound(sound);
                return;
            } catch (ReflectiveOperationException ignored) {
                // 未知映射下使用原版按钮音, 同样引用 random/click.ogg.
            }
        }
        new GuiButton(0, 0, 0, "").playPressSound(mc.getSoundHandler());
    }

    private void click(UiLayout ui, UiLayout.Part p, int button) {
        new GuiButton(0, 0, 0, "").playPressSound(game.getSoundHandler());
        if (game.getConnection() == null) return;
        PacketBuffer data = clickPacket(ui, p, button, part -> part.field == null ? null : part.field.getText());
        if (data != null) send(data);
    }

    static PacketBuffer clickPacket(UiLayout ui, UiLayout.Part p, int mouse,
                                    Function<UiLayout.Part, String> read) {
        if (!ui.visible(p)) return null;
        UiLayout.Part[] fields = mouse == 0 ? p.leftInputs : p.rightInputs;
        if (fields == null) return packet(13, ui.token, p.id, mouse);
        PacketBuffer data = packet(16, ui.token, p.id, mouse);
        boolean complete = false;
        try {
            data.writeByte(fields.length);
            for (UiLayout.Part field : fields) {
                String text = read.apply(field);
                if (text == null || text.length() > field.maxString) return null;
                data.writeString(text);
            }
            if (data.readableBytes() > 25000) return null;
            complete = true;
            return data;
        } finally {
            if (!complete) data.release();
        }
    }

    static PacketBuffer packet(int op, long token, String button, int mouse) {
        PacketBuffer data = new PacketBuffer(Unpooled.buffer());
        data.writeInt(op);
        data.writeLong(token);
        if (op == 2) data.writeInt(mouse);
        if (op == 15) data.writeShort(mouse);
        if (button != null) {
            data.writeString(button);
            data.writeInt(mouse);
        }
        return data;
    }

    private void send(int op, long token, String button, int mouse) {
        if (game.getConnection() != null) send(packet(op, token, button, mouse));
    }

    private void send(PacketBuffer data) {
        game.getConnection().sendPacket(new FMLProxyPacket(data, CHANNEL).toC17Packet());
    }

    private final class Screen extends GuiScreen {
        private UiLayout ui;

        Screen(UiLayout ui) {
            layout(ui);
        }

        void layout(UiLayout next) {
            if (ui != null) next.resume(ui);
            int id = 0;
            for (UiLayout.Part p : next.parts) {
                if (!p.input) continue;
                p.field = new GuiTextField(id++, game.fontRenderer, p.x, p.y, p.width, p.height);
                p.field.setMaxStringLength(p.maxString);
                p.field.setText(p.text);
                if (ui != null)
                    for (UiLayout.Part prior : ui.parts) {
                        if (prior.field != null && prior.id.equals(p.id)) {
                            p.field.setText(prior.field.getText());
                            p.field.setFocused(prior.field.isFocused());
                            p.error = prior.error;
                        }
                    }
            }
            ui = next;
        }

        @Override
        public void updateScreen() {
            for (UiLayout.Part p : ui.parts) if (p.field != null) p.field.updateCursorCounter();
        }

        @Override
        protected void keyTyped(char c, int key) throws IOException {
            if (key == Keyboard.KEY_ESCAPE) {
                if (ui.closable || isShiftKeyDown()) super.keyTyped(c, key);
                return;
            }
            for (UiLayout.Part p : ui.parts)
                if (p.field != null && p.field.isFocused()) {
                    String before = p.field.getText();
                    p.field.textboxKeyTyped(c, key);
                    if (!before.equals(p.field.getText())) p.error = null;
                    return;
                }
            if (ui.extended
                    && ui.closable
                    && key == game.gameSettings.keyBindInventory.getKeyCode())
                game.displayGuiScreen(null);
            else super.keyTyped(c, key);
        }

        @Override
        public boolean doesGuiPauseGame() {
            return false;
        }

        @Override
        public void drawScreen(int mouseX, int mouseY, float partialTicks) {
            ui.interpolateTab(partialTicks);
            UiLayout.Part p = UiRenderer.draw(ui, width, height, mouseX, mouseY);
            if (p != null && !p.tip.isEmpty())
                drawHoveringText(Arrays.asList(p.tip.split("\n")), mouseX, mouseY);
        }

        @Override
        protected void mouseClicked(int x, int y, int button) {
            if (active != this || (button != 0 && button != 1)) return;
            UiLayout.Part p = ui.new View(width, height).hit(x, y);
            for (UiLayout.Part field : ui.parts)
                if (field.field != null) field.field.setFocused(field == p);
            if (p == null || !p.button) return;
            click(ui, p, button);
        }

        @Override
        public void onGuiClosed() {
            if (active == this) {
                active = null;
                if (pendingGui != null && pendingGui.token == ui.token) pendingGui = null;
                send(11, ui.token, null, 0);
            }
        }
    }
}
