package com.hytmc.mod.ess.gui;

import com.hytmc.mod.ess.player.nametag.PlateTextures;
import com.hytmc.mod.ess.text.Glyphs;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.util.ResourceLocation;

import org.lwjgl.opengl.GL11;

import java.util.ArrayList;
import java.util.List;

final class UiRenderer {
    private UiRenderer() {}

    static UiLayout.Part draw(UiLayout ui, int width, int height, int mouseX, int mouseY) {
        UiLayout.View view = ui.new View(width, height);
        UiLayout.Part hovered = view.hit(mouseX, mouseY);
        boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean alpha = GL11.glIsEnabled(GL11.GL_ALPHA_TEST);
        GlStateManager.pushMatrix();
        try {
            GlStateManager.disableDepth();
            GlStateManager.enableAlpha();
            if (!ui.hud && ui.backdrop >>> 24 != 0) Gui.drawRect(0, 0, width, height, ui.backdrop);
            GlStateManager.translate(view.left, view.top, 0);
            GlStateManager.scale(view.scale, view.scale, 1);
            Minecraft mc = Minecraft.getMinecraft();
            for (UiLayout.Part p : ui.parts) {
                int color = p == hovered ? p.hoverColor : p.color;
                if (color >>> 24 != 0) Gui.drawRect(p.x, p.y, p.x + p.width, p.y + p.height, color);
                ResourceLocation image = p == hovered ? PlateTextures.resolve(p.hoverPath) : null;
                if (image == null && !p.path.isEmpty()) image = PlateTextures.resolve(p.path);
                if (image != null) {
                    GlStateManager.color(1, 1, 1, 1);
                    GlStateManager.enableBlend();
                    GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                    mc.getTextureManager().bindTexture(image);
                    Gui.drawModalRectWithCustomSizedTexture(
                            p.x, p.y, 0, 0, p.width, p.height, p.width, p.height);
                }
                if (!p.text.isEmpty()) text(mc.fontRenderer, p);
            }
        } finally {
            GlStateManager.popMatrix();
            GlStateManager.color(1, 1, 1, 1);
            if (depth) GlStateManager.enableDepth();
            if (blend) GlStateManager.enableBlend();
            else GlStateManager.disableBlend();
            if (!alpha) GlStateManager.disableAlpha();
        }
        return hovered;
    }

    private static List<String> wrap(FontRenderer font, String text, int width, int height) {
        int limit = Math.min(32, (height + 2) / 11);
        List<String> lines = new ArrayList<>();
        for (String line : Glyphs.compact(text).split("\n", -1)) {
            if (lines.size() >= limit) break;
            if (line.isEmpty()) lines.add("");
            while (!line.isEmpty() && lines.size() < limit) {
                String fit = font.trimStringToWidth(line, width);
                if (fit.isEmpty() || font.getStringWidth(fit) == 0) break;
                lines.add(fit);
                if (fit.length() >= line.length()) break;
                line = FontRenderer.getFormatFromString(fit) + line.substring(fit.length());
            }
        }
        return lines;
    }

    private static void text(FontRenderer font, UiLayout.Part p) {
        int width = (int) (p.width / p.scale), height = (int) (p.height / p.scale);
        if (p.lines == null || p.unicode != font.getUnicodeFlag()) {
            p.lines = wrap(font, p.text, width, height);
            p.unicode = font.getUnicodeFlag();
        }
        if (p.lines.isEmpty() || p.textColor >>> 24 == 0) return;
        GlStateManager.enableBlend();
        GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GlStateManager.pushMatrix();
        try {
            GlStateManager.translate(p.x, p.y, 0);
            GlStateManager.scale(p.scale, p.scale, 1);
            int y = (height - p.lines.size() * 11 + 3) / 2;
            for (String line : p.lines) {
                int spare = width - font.getStringWidth(line);
                int x = p.align.equals("left") ? 0 : p.align.equals("right") ? spare : spare / 2;
                font.drawString(line, x, y, p.textColor, p.shadow);
                y += 11;
            }
        } finally {
            GlStateManager.popMatrix();
        }
    }
}
