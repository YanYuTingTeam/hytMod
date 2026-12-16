package com.hytmc.mod.ess.gui;

import net.minecraft.network.PacketBuffer;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class UiLayout {
    final long token;
    final boolean hud;
    final int width, height, backdrop;
    final String anchor;
    final Part[] parts;

    UiLayout(long token, PacketBuffer in) {
        this.token = token;
        hud = in.readBoolean();
        width = in.readUnsignedShort();
        height = in.readUnsignedShort();
        anchor = in.readString(16);
        backdrop = in.readInt();
        int count = in.readUnsignedShort();
        if (width < 1
                || height < 1
                || width > 4096
                || height > 4096
                || count < 1
                || count > 128
                || !anchor.matches("center|(?:top|bottom)_(?:left|right)"))
            throw new IllegalArgumentException("Invalid UI");
        parts = new Part[count];
        Set<String> buttons = new HashSet<>();
        for (int i = 0; i < count; i++) {
            Part p = new Part(in);
            if (p.x + p.width > width
                    || p.y + p.height > height
                    || (p.button
                            && (hud
                                    || !p.id.matches("[\\p{L}0-9._-]{1,32}")
                                    || !buttons.add(p.id))))
                throw new IllegalArgumentException("Invalid UI part");
            parts[i] = p;
        }
        if (in.isReadable()) throw new IllegalArgumentException("Trailing UI data");
    }

    static final class Part {
        final String id, text, tip, path, hoverPath, align;
        final int x, y, width, height, color, hoverColor, textColor;
        final float scale;
        final boolean shadow, button;
        List<String> lines;
        boolean unicode;

        Part(PacketBuffer in) {
            String type = in.readString(16);
            button = "button".equals(type);
            id = in.readString(64);
            x = in.readUnsignedShort();
            y = in.readUnsignedShort();
            width = in.readUnsignedShort();
            height = in.readUnsignedShort();
            color = in.readInt();
            hoverColor = in.readInt();
            textColor = in.readInt();
            scale = in.readFloat();
            shadow = in.readBoolean();
            align = in.readString(8);
            text = in.readString(512);
            tip = in.readString(256);
            path = image(in.readString(256));
            hoverPath = image(in.readString(256));
            if (!type.matches("texture|gif|color|button|label")
                    || width == 0
                    || height == 0
                    || !(scale >= .25f && scale <= 4)
                    || !align.matches("left|right|center"))
                throw new IllegalArgumentException("Invalid UI part");
        }

        private static String image(String path) {
            if (path.isEmpty()
                    || path.matches("fakegerm:[a-f0-9]{64}")
                    || (!path.contains("..")
                            && path.matches("(?:[a-z0-9_.-]+:)?[a-z0-9_][a-z0-9_./-]*\\.png")))
                return path;
            throw new IllegalArgumentException("Invalid UI image");
        }
    }

    final class View {
        final float scale;
        final int left, top;

        View(int screenWidth, int screenHeight) {
            scale =
                    Math.min(
                            1f,
                            Math.min((float) screenWidth / width, (float) screenHeight / height));
            int dx = Math.max(0, screenWidth - Math.round(width * scale));
            int dy = Math.max(0, screenHeight - Math.round(height * scale));
            left = anchor.equals("center") ? dx / 2 : anchor.endsWith("right") ? dx : 0;
            top = anchor.equals("center") ? dy / 2 : anchor.startsWith("bottom") ? dy : 0;
        }

        Part hit(int mouseX, int mouseY) {
            if (hud || scale <= 0) return null;
            float x = (mouseX - left) / scale, y = (mouseY - top) / scale;
            for (int i = parts.length - 1; i >= 0; i--) {
                Part p = parts[i];
                if ((p.button || !p.tip.isEmpty())
                        && x >= p.x
                        && x < p.x + p.width
                        && y >= p.y
                        && y < p.y + p.height) return p;
            }
            return null;
        }
    }
}
