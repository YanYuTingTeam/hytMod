package cn.yanyuting.clientmod.player.nametag;

import cn.yanyuting.clientmod.text.Glyphs;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.*;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.StringUtils;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.*;

/**
 * A custom TTF is supplied by the local resource pack. Minecraft handles formatted labels and
 * missing glyphs.
 */
final class PlateFonts {
    private static final Minecraft MC = Minecraft.getMinecraft();
    private static final Map<String, Optional<Font>> FONTS = new HashMap<>();
    private static final Map<String, PlateFonts> LABELS = new LinkedHashMap<>(64, .75f, true);
    private final ResourceLocation texture;
    private final int width;

    private PlateFonts(Font font, String text) {
        BufferedImage scratch = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = scratch.createGraphics();
        FontMetrics metrics = g.getFontMetrics(font);
        width = Math.max(1, Math.min(2048, metrics.stringWidth(text) + 2));
        g.dispose();
        BufferedImage image = new BufferedImage(width, 36, BufferedImage.TYPE_INT_ARGB);
        g = image.createGraphics();
        g.setFont(font);
        g.setColor(Color.WHITE);
        g.setRenderingHint(
                RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.drawString(text, 1, (36 - metrics.getHeight()) / 2 + metrics.getAscent());
        g.dispose();
        texture =
                MC.getTextureManager()
                        .getDynamicTextureLocation("yytmod_label", new DynamicTexture(image));
    }

    private static Optional<Font> load(String id) {
        if (!id.matches("[a-z0-9_]+")) return Optional.empty();
        for (String domain : new String[]{"yytmod", "ess"}) {
            try (InputStream stream = MC.getResourceManager()
                    .getResource(new ResourceLocation(domain, "font/" + id + ".ttf")).getInputStream()) {
                return Optional.of(Font.createFont(Font.TRUETYPE_FONT, stream).deriveFont(30f));
            } catch (Exception ignored) {
                // 旧资源包仍可通过 assets/ess/font 提供字体.
            }
        }
        return Optional.empty();
    }

    static void draw(String font, String text, int color) {
        FontRenderer fr = MC.fontRenderer;
        if ("bold".equals(font)) text = "§l" + text;
        if (!"default".equals(font)
                && !"bold".equals(font)
                && (FONTS.size() < 32 || FONTS.containsKey(font))) {
            Font face = FONTS.computeIfAbsent(font, PlateFonts::load).orElse(null);
            String unformatted = StringUtils.stripControlCodes(text);
            if (face != null
                    && Glyphs.compact(text).equals(text)
                    && face.canDisplayUpTo(unformatted) < 0) {
                String key = font + '\0' + unformatted;
                PlateFonts label =
                        LABELS.computeIfAbsent(key, k -> new PlateFonts(face, unformatted));
                if (LABELS.size() > 128)
                    MC.getTextureManager()
                            .deleteTexture(
                                    LABELS.remove(LABELS.keySet().iterator().next()).texture);
                GlStateManager.pushMatrix();
                GlStateManager.scale(.25f, .25f, 1);
                GlStateManager.color(1, 1, 1, (color >>> 24) / 255f);
                MC.getTextureManager().bindTexture(label.texture);
                Gui.drawModalRectWithCustomSizedTexture(
                        -label.width / 2, 0, 0, 0, label.width, 36, label.width, 36);
                GlStateManager.popMatrix();
                return;
            }
        }
        fr.drawString(text, -fr.getStringWidth(text) / 2f, 0, color, true);
    }

    static void clear() {
        for (PlateFonts label : LABELS.values())
            MC.getTextureManager().deleteTexture(label.texture);
        LABELS.clear();
        FONTS.clear();
    }
}
