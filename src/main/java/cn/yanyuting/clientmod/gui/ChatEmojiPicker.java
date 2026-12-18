package cn.yanyuting.clientmod.gui;

import cn.yanyuting.clientmod.text.GlyphRenderer;
import cn.yanyuting.clientmod.text.Glyphs;
import com.netease.mc.pcmod.libs.proxy.IModProxy;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiChat;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.client.event.GuiOpenEvent;
import net.minecraftforge.client.event.GuiScreenEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.relauncher.ReflectionHelper;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

import java.lang.reflect.Field;

/** Adds a picker to the existing chat without replacing its history, completion or send logic. */
public final class ChatEmojiPicker implements IModProxy {
    // 两版都有这些字段, 1.8.9 的事件没有对应的 getter.
    private static final Field GUI = ReflectionHelper.findField(GuiScreenEvent.class, "gui");
    private static final Field MOUSE_X = ReflectionHelper.findField(GuiScreenEvent.DrawScreenEvent.class, "mouseX");
    private static final Field MOUSE_Y = ReflectionHelper.findField(GuiScreenEvent.DrawScreenEvent.class, "mouseY");
    private static final Field INPUT = ReflectionHelper.findField(GuiChat.class, new String[]{"inputField", "field_146415_a"});
    private static final int CHAT_BOTTOM = 40;
    private static final ResourceLocation ICON = new ResourceLocation("yytmod", "textures/emoji/intro.png");
    private static Menu menu;
    private boolean consumedPress;

    private static boolean buttonVisible() {
        return menu != null
                && Minecraft.getMinecraft().currentScreen instanceof GuiChat
                && menu.input.getVisible();
    }

    static boolean covers(int x, int y) {
        return buttonVisible() && (menu.overButton(x, y) || menu.overPanel(x, y));
    }

    // Forge 从底部 48 处开始绘制, 1.8.9 的鼠标命中则从底部单独计算.
    public static float chatTranslateY() {
        return buttonVisible() ? 48 - CHAT_BOTTOM : 20;
    }

    public static int chatHitY() {
        return buttonVisible() ? CHAT_BOTTOM : 27;
    }

    @Override
    public void onFMLInit(FMLInitializationEvent event) {
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onOpen(GuiOpenEvent event) {
        menu = null;
        consumedPress = false;
    }

    @SubscribeEvent
    public void onInit(GuiScreenEvent.InitGuiEvent.Post event) throws IllegalAccessException {
        Object screen = GUI.get(event);
        if (!(screen instanceof GuiChat)) return;
        GuiChat chat = (GuiChat) screen;
        GuiTextField input = (GuiTextField) INPUT.get(chat);
        menu = input == null ? null : new Menu(input, chat.width);
    }

    @SubscribeEvent
    public void draw(GuiScreenEvent.DrawScreenEvent.Post event) throws IllegalAccessException {
        if (menu != null && GUI.get(event) instanceof GuiChat && menu.input.getVisible()) {
            menu.draw(Minecraft.getMinecraft().fontRenderer, MOUSE_X.getInt(event), MOUSE_Y.getInt(event));
        }
    }

    @SubscribeEvent
    public void mouse(GuiScreenEvent.MouseInputEvent.Pre event) throws IllegalAccessException {
        if (menu == null || !menu.input.getVisible()) return;
        Object screen = GUI.get(event);
        if (!(screen instanceof GuiChat)) return;
        GuiChat chat = (GuiChat) screen;
        if (Mouse.getEventButton() != 0) return;
        if (!Mouse.getEventButtonState()) {
            if (consumedPress) event.setCanceled(true);
            consumedPress = false;
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        int x = Mouse.getEventX() * chat.width / mc.displayWidth;
        int y = chat.height - Mouse.getEventY() * chat.height / mc.displayHeight - 1;
        // GuiChat checks clickable messages before its own buttons. Consume picker clicks first.
        consumedPress = menu.click(x, y);
        if (consumedPress) {
            event.setCanceled(true);
            if (!menu.input.isFocused()) menu.input.setFocused(true);
        }
    }

    @SubscribeEvent
    public void key(GuiScreenEvent.KeyboardInputEvent.Pre event) throws IllegalAccessException {
        if (menu != null
                && menu.open
                && GUI.get(event) instanceof GuiChat
                && Keyboard.getEventKeyState()
                && Keyboard.getEventKey() == Keyboard.KEY_ESCAPE) {
            menu.open = false;
            event.setCanceled(true);
        }
    }

    static final class Menu {
        static final int BUTTON_WIDTH = 50, BUTTON_HEIGHT = 18;
        static final int COLS = 6, CELL = 20, PAD = 4;
        static final int ROWS = (Glyphs.FACE_COUNT + COLS - 1) / COLS;
        final GuiTextField input;
        final int right, buttonY, left, top;
        boolean open;

        Menu(GuiTextField input, int screenWidth) {
            this.input = input;
            int panelWidth = COLS * CELL + 2 * PAD;
            left = Math.max(0, Math.min(input.x, screenWidth - 3 - panelWidth));
            right = left + panelWidth;
            buttonY = input.y - BUTTON_HEIGHT - 4;
            top = buttonY - 2 - ROWS * CELL - 2 * PAD;
        }

        boolean overButton(int x, int y) {
            return x >= left
                    && x < left + BUTTON_WIDTH
                    && y >= buttonY
                    && y < buttonY + BUTTON_HEIGHT;
        }

        boolean overPanel(int x, int y) {
            return open && x >= left && x < right && y >= top && y < buttonY - 2;
        }

        int faceAt(int x, int y) {
            int dx = x - left - PAD, dy = y - top - PAD;
            if (dx < 0 || dx >= COLS * CELL || dy < 0 || dy >= ROWS * CELL) return -1;
            int index = dy / CELL * COLS + dx / CELL;
            return index < Glyphs.FACE_COUNT ? index : -1;
        }

        private boolean fits(String token) {
            int selected = Math.abs(input.getCursorPosition() - input.getSelectionEnd());
            return input.getText().length() - selected + token.length()
                    <= input.getMaxStringLength();
        }

        boolean click(int x, int y) {
            if (overButton(x, y)) {
                open = !open;
                return true;
            }
            if (!overPanel(x, y)) {
                open = false;
                return false;
            }
            int index = faceAt(x, y);
            if (index >= 0) {
                String token = Glyphs.faceToken(index);
                // Vanilla writeText truncates at the input limit. Only insert complete tokens.
                if (fits(token)) input.writeText(token);
            }
            return true;
        }

        void draw(FontRenderer font, int mouseX, int mouseY) {
            boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
            boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
            GlStateManager.disableDepth();
            try {
                boolean highlight = open || overButton(mouseX, mouseY);
                GlStateManager.enableBlend();
                GlStateManager.color(1, 1, 1, 1);
                Minecraft.getMinecraft().getTextureManager().bindTexture(ICON);
                Gui.drawModalRectWithCustomSizedTexture(
                        left,
                        buttonY,
                        0,
                        0,
                        BUTTON_WIDTH,
                        BUTTON_HEIGHT,
                        BUTTON_WIDTH,
                        BUTTON_HEIGHT);
                if (highlight) {
                    GlStateManager.color(1, 1, 1, .22f);
                    Gui.drawModalRectWithCustomSizedTexture(
                            left,
                            buttonY,
                            0,
                            0,
                            BUTTON_WIDTH,
                            BUTTON_HEIGHT,
                            BUTTON_WIDTH,
                            BUTTON_HEIGHT);
                }
                if (open) drawPanel(faceAt(mouseX, mouseY));
            } finally {
                if (depth) GlStateManager.enableDepth();
                if (!blend) GlStateManager.disableBlend();
                GlStateManager.color(1, 1, 1, 1);
            }
        }

        private void drawPanel(int hover) {
            Gui.drawRect(left, top, right, buttonY - 2, 0xF5141821);
            if (hover >= 0) {
                int x = left + PAD + hover % COLS * CELL, y = top + PAD + hover / COLS * CELL;
                Gui.drawRect(x, y, x + CELL, y + CELL, 0xFF504636);
            }
            GlStateManager.enableBlend();
            GlStateManager.color(1, 1, 1, 1);
            for (int i = 0; i < Glyphs.FACE_COUNT; i++) {
                int x = left + PAD + i % COLS * CELL, y = top + PAD + i / COLS * CELL;
                GlyphRenderer.drawFace(i, x + 3, y + 3, 14);
            }
        }
    }
}
