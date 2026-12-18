package cn.yanyuting.clientmod.text;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.util.ResourceLocation;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

import java.nio.FloatBuffer;

public final class GlyphRenderer {
    private static final ResourceLocation[] TEXTURES = new ResourceLocation[28];
    // LWJGL 2 validates a full matrix-sized buffer even for GL_CURRENT_COLOR.
    private static final FloatBuffer COLOR = BufferUtils.createFloatBuffer(16);

    static {
        for (int i = 0; i < TEXTURES.length; i++)
            TEXTURES[i] = new ResourceLocation("yytmod", "textures/emoji/" + Glyphs.asset(i) + ".png");
    }

    private GlyphRenderer() {}

    public static void drawFace(int index, int x, int y, int size) {
        Minecraft.getMinecraft().getTextureManager().bindTexture(TEXTURES[index]);
        Gui.drawModalRectWithCustomSizedTexture(x, y, 0, 0, size, size, size, size);
    }

    // Vanilla chat uses the returned substring length against the unmodified message.
    public static String trim(Object renderer, String text, int limit, boolean reverse) {
        net.minecraft.client.gui.FontRenderer font =
                (net.minecraft.client.gui.FontRenderer) renderer;
        // Use the same measurement as the caller. OptiFine rounds a run of fractional advances
        // only once, so summing getCharWidth for each character can cut the run too early or late.
        if (font.getStringWidth(text) <= limit) return text;
        int[] offsets = new int[text.length() + 1];
        int count = 0;
        for (int i = 0; i < text.length(); ) {
            i = Glyphs.tokenEnd(text, i);
            offsets[++count] = i;
        }
        int fit = 0, overflow = count;
        while (fit + 1 < overflow) {
            int n = (fit + overflow) >>> 1;
            String candidate =
                    reverse ? text.substring(offsets[count - n]) : text.substring(0, offsets[n]);
            if (font.getStringWidth(candidate) <= limit) fit = n;
            else overflow = n;
        }
        return reverse ? text.substring(offsets[count - fit]) : text.substring(0, offsets[fit]);
    }

    public static float draw(char c, float x, float y, boolean shadow) {
        int width = Glyphs.width(c);
        if (shadow) return width;
        int height = c < Glyphs.BASE + 24 ? 10 : 9;
        COLOR.clear();
        GL11.glGetFloat(GL11.GL_CURRENT_COLOR, COLOR);
        boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
        GlStateManager.pushMatrix();
        try {
            GlStateManager.translate(x, y + (8 - height) * .5f, 0);
            GlStateManager.color(1, 1, 1, COLOR.get(3));
            if (!blend) {
                GlStateManager.enableBlend();
                GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            }
            Minecraft.getMinecraft().getTextureManager().bindTexture(TEXTURES[c - Glyphs.BASE]);
            Gui.drawModalRectWithCustomSizedTexture(
                    0, 0, 0, 0, width - 1, height, width - 1, height);
        } finally {
            if (!blend) GlStateManager.disableBlend();
            GlStateManager.color(COLOR.get(0), COLOR.get(1), COLOR.get(2), COLOR.get(3));
            GlStateManager.popMatrix();
        }
        return width;
    }
}
