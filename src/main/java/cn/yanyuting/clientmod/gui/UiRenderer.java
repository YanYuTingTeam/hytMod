package cn.yanyuting.clientmod.gui;

import cn.yanyuting.clientmod.player.nametag.PlateTextures;
import cn.yanyuting.clientmod.text.Glyphs;
import com.netease.mc.pcmod.libs.util.Compat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.client.config.GuiUtils;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class UiRenderer {
    private UiRenderer() {}

    static UiLayout.Part draw(UiLayout ui, int width, int height, int mouseX, int mouseY) {
        UiLayout.View view = ui.new View(width, height);
        UiLayout.Part hovered = view.hit(mouseX, mouseY);
        if (ui.entersAudibleButton(hovered)) ServerUi.playHoverSound();
        long hoverTime = ui.hover(hovered, Minecraft.getSystemTime());
        boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean alpha = GL11.glIsEnabled(GL11.GL_ALPHA_TEST);
        boolean tip = ui.hud && hovered != null && !hovered.tip.isEmpty();
        boolean lighting = tip && GL11.glIsEnabled(GL11.GL_LIGHTING);
        boolean rescale = tip && GL11.glIsEnabled(GL12.GL_RESCALE_NORMAL);
        GlStateManager.pushMatrix();
        try {
            GlStateManager.disableDepth();
            GlStateManager.enableAlpha();
            if (!ui.hud && ui.backdrop >>> 24 != 0) Gui.drawRect(0, 0, width, height, ui.backdrop);
            GlStateManager.translate(view.left, view.top, 0);
            GlStateManager.scale(view.scale, view.scale, 1);
            Minecraft mc = Minecraft.getMinecraft();
            for (UiTree.Entry entry : ui.paint) {
                UiLayout.Part p = entry.part;
                if (!ui.visible(p) || entry.bar != null && !entry.bar.shown()) continue;
                if (p.clip != null && !p.clip.intersects(p)) continue;
                if (p.clip != null) GL11.glPushAttrib(GL11.GL_SCISSOR_BIT);
                try {
                    if (p.clip != null) {
                        UiTree.Rect r = p.clip;
                        scissor(mc, view.left + r.left, view.top + r.top, r.right - r.left, r.bottom - r.top);
                    }
                    if (entry.bar != null) drawBar(entry.bar, view.bar == entry.bar);
                    else drawPart(ui, view, p, hovered, hoverTime, mouseX, mouseY);
                } finally {
                    if (p.clip != null) GL11.glPopAttrib();
                }
            }
            if (tip) {
                GlStateManager.translate(-view.left, -view.top, 0);
                GuiUtils.drawHoveringText(
                        Arrays.asList(hovered.tip.split("\n")), mouseX, mouseY, width, height, -1, mc.fontRenderer);
            }
        } finally {
            GlStateManager.popMatrix();
            GlStateManager.color(1, 1, 1, 1);
            // Forge 绘制提示后会开启物品光照, 后续的聊天输入框仍需按 HUD 亮度绘制.
            if (tip && !lighting) RenderHelper.disableStandardItemLighting();
            if (tip && !rescale) GlStateManager.disableRescaleNormal();
            if (depth) GlStateManager.enableDepth();
            else GlStateManager.disableDepth();
            if (blend) GlStateManager.enableBlend();
            else GlStateManager.disableBlend();
            if (!alpha) GlStateManager.disableAlpha();
        }
        return hovered;
    }

    private static void drawPart(UiLayout ui, UiLayout.View view, UiLayout.Part p,
                                 UiLayout.Part hovered, long hoverTime, int mouseX, int mouseY) {
        Minecraft mc = Minecraft.getMinecraft();
        int color = p == hovered ? p.hoverColor : p.color;
        if (color >>> 24 != 0) Gui.drawRect(p.x, p.y, p.x + p.width, p.y + p.height, color);
        ResourceLocation image = p == hovered ? PlateTextures.resolve(p.hoverPath, hoverTime) : null;
        if (image == null && !p.path.isEmpty()) image = PlateTextures.resolve(p.path);
        if (image != null) {
            GlStateManager.color(1, 1, 1, 1);
            GlStateManager.enableBlend();
            GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            mc.getTextureManager().bindTexture(image);
            // 仅放大贴图, 不扩大命中区或改变周围组件的布局.
            int w = p == hovered ? Math.round(p.width * p.hoverScale) : p.width;
            int h = p == hovered ? Math.round(p.height * p.hoverScale) : p.height;
            Gui.drawModalRectWithCustomSizedTexture(
                    p.x + (p.width - w) / 2, p.y + (p.height - h) / 2, 0, 0, w, h, w, h);
        }
        if (p.entity != null) p.entity.draw(p, view, mouseX, mouseY);
        if (p.field != null) {
            GlStateManager.pushMatrix();
            try {
                GlStateManager.translate(p.x, p.y, 0);
                p.field.drawTextBox();
            } finally {
                GlStateManager.popMatrix();
            }
            if (p.error != null) {
                int x = p.x + (p.width - mc.fontRenderer.getStringWidth(p.error)) / 2;
                mc.fontRenderer.drawString(p.error, x, p.y - mc.fontRenderer.FONT_HEIGHT - 4, 0xFFFF3333);
            }
        } else if (!p.displayText.isEmpty()) text(mc.fontRenderer, p, ui.textTime(p));
    }

    private static void drawBar(UiTree.Bar bar, boolean hovered) {
        UiTree.Scroll s = bar.owner.scroll;
        int x = bar.x(), y = bar.y(), start = bar.start();
        boolean h = bar.horizontal;
        barRect(x, y, h ? bar.length : bar.thickness, h ? bar.thickness : bar.length,
                s.trackColor, s.track);
        barRect(h ? x + start : x, h ? y : y + start,
                h ? bar.thumb : bar.thickness, h ? bar.thickness : bar.thumb,
                hovered ? s.hover : s.color, s.thumb);
    }

    private static void barRect(int x, int y, int w, int h, int color, String path) {
        if (w <= 0 || h <= 0 || color >>> 24 == 0) return;
        ResourceLocation texture = path.isEmpty() ? null : PlateTextures.resolve(path);
        if (texture == null) {
            Gui.drawRect(x, y, x + w, y + h, color);
            return;
        }
        GlStateManager.enableBlend();
        GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GlStateManager.color((color >>> 16 & 255) / 255f, (color >>> 8 & 255) / 255f,
                (color & 255) / 255f, (color >>> 24) / 255f);
        Minecraft.getMinecraft().getTextureManager().bindTexture(texture);
        Gui.drawModalRectWithCustomSizedTexture(x, y, 0, 0, w, h, w, h);
        GlStateManager.color(1, 1, 1, 1);
    }

    private static final IntBuffer SCISSOR = BufferUtils.createIntBuffer(16);

    // GL 的原点在左下；叠加实体预览或外部裁剪时只允许缩小已有范围。
    static void scissor(Minecraft mc, int x, int y, int w, int h) {
        int scale = new ScaledResolution(mc).getScaleFactor();
        int left = x * scale, bottom = mc.displayHeight - (y + h) * scale;
        int right = left + w * scale, top = bottom + h * scale;
        if (GL11.glIsEnabled(GL11.GL_SCISSOR_TEST)) {
            SCISSOR.clear();
            GL11.glGetInteger(GL11.GL_SCISSOR_BOX, SCISSOR);
            left = Math.max(left, SCISSOR.get(0));
            bottom = Math.max(bottom, SCISSOR.get(1));
            right = Math.min(right, SCISSOR.get(0) + SCISSOR.get(2));
            top = Math.min(top, SCISSOR.get(1) + SCISSOR.get(3));
        }
        GL11.glEnable(GL11.GL_SCISSOR_TEST);
        GL11.glScissor(left, bottom, Math.max(0, right - left), Math.max(0, top - bottom));
    }

    /** 等待界面图片时的加载动画: 居中的 "loading.." 与两侧各两块由内向外缩小的方块, 不画遮罩也不打开 GuiScreen. */
    static void drawLoading(int width, int height, int ticks) {
        boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean alpha = GL11.glIsEnabled(GL11.GL_ALPHA_TEST);
        GlStateManager.pushMatrix();
        try {
            GlStateManager.enableAlpha();
            Minecraft mc = Minecraft.getMinecraft();
            FontRenderer font = mc.fontRenderer;
            String label = "loading..";
            int textWidth = font.getStringWidth(label);
            int[] sizes = loadingSizes(ticks);
            int outer = sizes[0], inner = sizes[1];
            int gap = 4, margin = 9;
            int total = outer + gap + inner + margin + textWidth + margin + inner + gap + outer;
            int x = (width - total) / 2;
            int base = height / 2 + 4;
            int color = 0xFFFCE7D7;
            Gui.drawRect(x, base - outer, x + outer, base, color);
            x += outer + gap;
            Gui.drawRect(x, base - inner, x + inner, base, color);
            x += inner + margin;
            GlStateManager.enableBlend();
            GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            font.drawString(label, x, base - 8, 0xFF000000);
            x += textWidth + margin;
            Gui.drawRect(x, base - inner, x + inner, base, color);
            x += inner + gap;
            Gui.drawRect(x, base - outer, x + outer, base, color);
        } finally {
            GlStateManager.popMatrix();
            GlStateManager.color(1, 1, 1, 1);
            if (blend) GlStateManager.enableBlend();
            else GlStateManager.disableBlend();
            if (!alpha) GlStateManager.disableAlpha();
        }
    }

    /** 方块尺寸: 内侧 7~10, 外侧 10~7, 缓慢交替起伏; 峰值与参考图一致 (内 10 / 外 7). */
    static int[] loadingSizes(int ticks) {
        double wave = 0.5 + 0.5 * Math.sin(ticks * 0.3);
        int inner = (int) Math.round(7 + 3 * wave);
        return new int[] {17 - inner, inner};
    }

    private static List<String> wrap(FontRenderer font, UiLayout.Part p, int width, int height) {
        int limit = p.extended ? 64 : Math.min(32, (height + 2) / 11);
        List<String> lines = new ArrayList<>();
        // 1.8.9 原版字体会把全角左括号的 0x9c 字宽当成负数, 导致后续文字移出画面.
        String text = Compat.isNewApi() ? p.displayText : p.displayText.replace('（', '(').replace('）', ')');
        for (String line : Glyphs.compact(text).split("\n", -1)) {
            if (lines.size() >= limit) break;
            if (!p.wrap) {
                lines.add(line);
                continue;
            }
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

    private static void text(FontRenderer font, UiLayout.Part p, int time) {
        int width = (int) (p.width / p.scale), height = (int) (p.height / p.scale);
        if (p.lines == null || p.unicode != font.getUnicodeFlag()) {
            p.lines = wrap(font, p, width, height);
            p.unicode = font.getUnicodeFlag();
        }
        if (p.lines.isEmpty() || p.textColor >>> 24 == 0) return;
        GlStateManager.enableBlend();
        GlStateManager.blendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GlStateManager.pushMatrix();
        try {
            GlStateManager.translate(p.x, p.y, 0);
            GlStateManager.scale(p.scale, p.scale, 1);
            int step = p.extended ? 10 : 11;
            int free = height - p.lines.size() * step + (p.extended ? 1 : 3);
            int y = p.vertical.equals("top") ? 0 : p.vertical.equals("bottom") ? free : free / 2;
            // 始终按全文计算折行与对齐, 只裁掉未出现的字, 让已显示的文字保持原位.
            if (p.typing != null) p.typing.update(p.lines, time);
            for (int i = 0; i < p.lines.size(); i++) {
                String line = p.lines.get(i);
                int spare = width - font.getStringWidth(line);
                int x = p.align.equals("left") ? 0 : p.align.equals("right") ? spare : spare / 2;
                String shown = p.typing == null ? line : p.typing.line(i);
                if (!shown.isEmpty()) font.drawString(shown, x, y, p.textColor, p.shadow);
                y += step;
            }
        } finally {
            GlStateManager.popMatrix();
        }
    }
}
