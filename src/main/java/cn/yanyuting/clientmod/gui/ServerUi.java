package cn.yanyuting.clientmod.gui;

import cn.yanyuting.clientmod.AssetProtocol;
import cn.yanyuting.clientmod.player.nametag.PlateTextures;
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
import java.util.ArrayDeque;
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
    private final UiStack guis = new UiStack(), huds = new UiStack();
    // Esc / HUD 到期的通知和已在途的重排包可能交错, 只记最近关闭的编号, 不持有布局.
    private final ArrayDeque<Long> locallyClosed = new ArrayDeque<>();
    private Screen active;
    private UiTree.Drag drag;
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
        tick(guis);
        tick(huds);
    }

    private void tick(UiStack stack) {
        for (int i = stack.layers.size() - 1; i >= 0; i--) {
            UiLayout ui = stack.layers.get(i);
            if (ui.loadingTicks != 0) {
                if (assetsReady(ui) || ++ui.loadingTicks > 400) show(ui);
                else preload(ui);
                continue;
            }
            ui.move(ui.ticks + 1);
            if (ui.hud && ui.lifetime > 0 && ui.ticks >= ui.lifetime) {
                stack.layers.remove(i);
                notifyClosed(ui.token);
            }
        }
    }

    public void clear() {
        world = 0;
        drag = null;
        keys.clear();
        locallyClosed.clear();
        Arrays.fill(hudPressed, false);
        huds.layers.clear();
        guis.layers.clear();
        dismiss();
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

    private void accept(UiLayout ui) {
        UiStack stack = ui.hud ? huds : guis;
        UiLayout prior = stack.put(ui);
        if (drag != null && drag.ui.hud == ui.hud) drag = null;
        if (prior != null && prior.loadingTicks == 0) {
            // 同一 token 的重排不会更换图片或重播动画. 从 76 升级时才需要补发打开确认.
            if (ui.extended && !prior.extended) send(12, ui.token, null, 0);
            if (!ui.hud) {
                initFields(ui, prior);
                if (active != null && active.ui == prior) active.ui = ui;
            }
        } else if (assetsReady(ui)) show(ui);
        else {
            if (ui.loadingTicks == 0) ui.loadingTicks = 1;
            preload(ui);
            if (!ui.hud) restoreFocus();
        }
    }

    private void show(UiLayout ui) {
        ui.loadingTicks = 0;
        if (!ui.hud) {
            if (game.currentScreen instanceof GuiContainer) game.player.closeScreen();
            if (game.currentScreen != null && !isChat(game.currentScreen) && game.currentScreen != active) {
                guis.layers.remove(ui);
                notifyClosed(ui.token);
                return;
            }
            initFields(ui, null);
            if (guis.top() == ui) guis.focus(ui);
            if (active == null) {
                active = new Screen(ui);
                game.displayGuiScreen(active);
                if (game.currentScreen != active) {
                    active = null;
                    guis.layers.remove(ui);
                    notifyClosed(ui.token);
                    return;
                }
            } else restoreFocus();
        }
        if (ui.extended) send(12, ui.token, null, 0);
    }

    private void restoreFocus() {
        if (active == null) return;
        UiLayout next = guis.keyboard();
        if (next == null) dismiss();
        else active.ui = next;
    }

    private void notifyClosed(long token) {
        if (locallyClosed.size() == 64) locallyClosed.removeFirst();
        locallyClosed.addLast(token);
        send(11, token, null, 0);
    }

    private void close(long token) {
        if (drag != null && drag.ui.token == token) drag = null;
        huds.layers.removeIf(ui -> ui.token == token);
        if (guis.layers.removeIf(ui -> ui.token == token)) restoreFocus();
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
            // 更新按窗口号路由, 包括被遮挡和仍在等待图片的窗口.
            UiLayout ui = guis.find(token);
            if (ui != null) {
                if (op == 82) ui.readSubmissions(in);
                else if (op == UiLayout.SELECT_TAB) ui.readTab(in);
                else if (op == UiLayout.HOVER_CLICK) {
                    if (!in.isReadable()) ui.hoverClick = true;
                } else ui.readInputError(in);
            }
        } else if (op == AssetProtocol.NEED) {
            if (locallyClosed.contains(token)) return;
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
            close(token);
        } else if (op == 76 || op == 80 || op == UiLayout.INTERACTIVE
                || op == UiLayout.MODEL_UI || op == UiLayout.LAYER_UI || op == UiLayout.TREE_UI) {
            if (!locallyClosed.contains(token)) accept(UiLayout.read(op, token, in));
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
        if (huds.layers.isEmpty()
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
        if (active == null) drawLoading(w, h);
        if (huds.layers.isEmpty()) return;
        int x = Mouse.getX() * w / game.displayWidth,
                y = h - Mouse.getY() * h / game.displayHeight - 1;
        if (!hudPointer(x, y)) x = y = Integer.MIN_VALUE;
        draw(huds, w, h, x, y);
    }

    private void drawLoading(int width, int height) {
        for (UiLayout ui : guis.layers) {
            if (ui.loadingTicks == 0) continue;
            UiRenderer.drawLoading(width, height, ui.loadingTicks);
            break;
        }
    }

    private static UiLayout.Part draw(UiStack stack, int w, int h, int x, int y) {
        UiLayout target = stack.pointer(w, h, x, y);
        UiLayout.Part hit = null;
        for (UiLayout ui : stack.layers) {
            if (ui.loadingTicks != 0) continue;
            if (ui == target) hit = UiRenderer.draw(ui, w, h, x, y);
            else UiRenderer.draw(ui, w, h, Integer.MIN_VALUE, Integer.MIN_VALUE);
        }
        return hit;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void hidePreviewName(RenderLivingEvent.Specials.Pre<?> event) {
        if (UiEntity.drawing()) event.setCanceled(true);
    }

    @SubscribeEvent
    public void screenChanged(GuiOpenEvent event) {
        drag = null;
        Arrays.fill(hudPressed, false);
    }

    private boolean wheel(UiStack stack, int w, int h, int x, int y, int delta) {
        UiLayout target = stack.pointer(w, h, x, y);
        return target != null && target.new View(w, h).wheel(x, y, delta, GuiScreen.isShiftKeyDown());
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public void hudClick(GuiScreenEvent.MouseInputEvent.Pre event) throws IllegalAccessException {
        int button = Mouse.getEventButton();
        if (button >= hudPressed.length) return;
        if (button >= 0 && !Mouse.getEventButtonState()) {
            if (button == 0 && drag != null && drag.ui.hud) drag = null;
            if (hudPressed[button]) event.setCanceled(true);
            hudPressed[button] = false;
            return;
        }
        if (huds.layers.isEmpty() || game.currentScreen == null) return;
        int w = game.currentScreen.width, h = game.currentScreen.height;
        int x = Mouse.getEventX() * w / game.displayWidth,
                y = h - Mouse.getEventY() * h / game.displayHeight - 1;
        if (drag != null && drag.ui.hud && button < 0) {
            if (Mouse.isButtonDown(0) && huds.find(drag.ui.token) == drag.ui) {
                drag.move(x, y);
                event.setCanceled(true);
                return;
            }
            drag = null;
        }
        int delta = Mouse.getEventDWheel();
        if ((button < 0 && delta == 0) || !hudPointer(x, y)) return;
        if (delta != 0) {
            if (wheel(huds, w, h, x, y, delta)) event.setCanceled(true);
            return;
        }
        UiLayout hud = huds.pointer(w, h, x, y);
        if (hud == null) return;
        UiLayout.View view = hud.new View(w, h);
        UiLayout.Part p = view.hit(x, y);
        if (view.bar == null && (p == null || !p.button)) return;
        hudPressed[button] = true;
        event.setCanceled(true);
        if (view.bar != null) {
            if (button == 0) drag = new UiTree.Drag(hud, view.bar, x, y);
        } else click(hud, p, button);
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

    private void initFields(UiLayout next, UiLayout prior) {
        int id = 0;
        for (UiLayout.Part p : next.parts) {
            if (!p.input) continue;
            p.field = new GuiTextField(id++, game.fontRenderer, 0, 0, p.width, p.height);
            p.field.setMaxStringLength(p.maxString);
            p.field.setText(p.text);
            if (prior == null) continue;
            for (UiLayout.Part old : prior.parts) {
                if (old.field == null || !old.id.equals(p.id)) continue;
                p.field.setText(old.field.getText());
                p.field.setFocused(old.field.isFocused() && (p.clip == null || p.clip.intersects(p)));
                p.error = old.error;
                break;
            }
        }
    }

    // 整个 GUI 栈共用一个原版 Screen. 叠层开关不触发下层的 onGuiClosed.
    private final class Screen extends GuiScreen {
        private UiLayout ui; // 键盘焦点, 非模态时允许点选下层输入框.

        Screen(UiLayout ui) {
            this.ui = ui;
        }

        @Override
        public void updateScreen() {
            for (UiLayout.Part p : ui.parts) if (p.field != null) p.field.updateCursorCounter();
        }

        private void closeTop(UiLayout top) {
            close(top.token);
            notifyClosed(top.token);
        }

        @Override
        protected void keyTyped(char c, int key) throws IOException {
            UiLayout top = guis.top();
            if (active != this || top == null) return;
            if (key == Keyboard.KEY_ESCAPE) {
                if (top.closable || isShiftKeyDown()) closeTop(top);
                return;
            }
            for (UiLayout.Part p : ui.parts)
                if (p.field != null && p.field.isFocused()) {
                    String before = p.field.getText();
                    p.field.textboxKeyTyped(c, key);
                    if (!before.equals(p.field.getText())) p.error = null;
                    return;
                }
            if (top.extended && top.closable && key == game.gameSettings.keyBindInventory.getKeyCode())
                closeTop(top);
            else super.keyTyped(c, key);
        }

        @Override
        public boolean doesGuiPauseGame() {
            return false;
        }

        @Override
        public void drawScreen(int mouseX, int mouseY, float partialTicks) {
            for (UiLayout layer : guis.layers)
                if (layer.loadingTicks == 0) layer.interpolateTab(partialTicks);
            UiLayout.Part p = draw(guis, width, height, mouseX, mouseY);
            drawLoading(width, height);
            if (p != null && !p.tip.isEmpty())
                drawHoveringText(Arrays.asList(p.tip.split("\n")), mouseX, mouseY);
        }

        @Override
        public void handleMouseInput() throws IOException {
            super.handleMouseInput();
            int delta = Mouse.getEventDWheel();
            if (active == this && delta != 0 && drag == null) {
                int x = Mouse.getEventX() * width / game.displayWidth;
                int y = height - Mouse.getEventY() * height / game.displayHeight - 1;
                wheel(guis, width, height, x, y, delta);
            }
        }

        @Override
        protected void mouseClickMove(int x, int y, int button, long elapsed) {
            if (button == 0 && drag != null && !drag.ui.hud && active == this) drag.move(x, y);
        }

        @Override
        protected void mouseReleased(int x, int y, int button) {
            if (button == 0) drag = null;
        }

        @Override
        protected void mouseClicked(int x, int y, int button) {
            if (active != this || (button != 0 && button != 1)) return;
            UiLayout target = guis.pointer(width, height, x, y);
            if (target == null) return;
            guis.focus(target);
            ui = target;
            UiLayout.View view = ui.new View(width, height);
            UiLayout.Part p = view.hit(x, y);
            if (button == 0) drag = null;
            if (view.bar != null) {
                if (button == 0) drag = new UiTree.Drag(ui, view.bar, x, y);
                return;
            }
            for (UiLayout.Part field : ui.parts)
                if (field.field != null) field.field.setFocused(field == p);
            if (p == null || !p.button) return;
            click(ui, p, button);
        }

        @Override
        public void onGuiClosed() {
            drag = null;
            if (active == this) {
                active = null;
                for (UiLayout layer : guis.layers) notifyClosed(layer.token);
                guis.layers.clear();
            }
        }
    }
}
