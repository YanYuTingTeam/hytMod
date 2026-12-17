package com.hytmc.mod.ess.gui;

import net.minecraft.client.gui.GuiTextField;
import net.minecraft.network.PacketBuffer;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class UiLayout {
    final long token;
    final boolean hud;
    final int width, height, backdrop;
    final String anchor;
    final Part[] parts;
    final boolean extended, closable;
    final int offsetX, offsetY, lifetime;
    int ticks;

    UiLayout(long token, PacketBuffer in) {
        this(token, in, false);
    }

    UiLayout(long token, PacketBuffer in, boolean extended) {
        this.token = token;
        this.extended = extended;
        hud = in.readBoolean();
        width = in.readUnsignedShort();
        height = in.readUnsignedShort();
        anchor = in.readString(16);
        backdrop = in.readInt();
        offsetX = extended ? in.readShort() : 0;
        offsetY = extended ? in.readShort() : 0;
        closable = !extended || in.readBoolean();
        lifetime = extended ? in.readInt() : 0;
        int max = extended ? 16384 : 4096;
        int count = in.readUnsignedShort();
        if (width < 1
                || height < 1
                || width > max
                || height > max
                || lifetime < 0
                || count < 1
                || count > 128
                || !anchor.matches("center|(?:top|bottom)_(?:left|right)"))
            throw new IllegalArgumentException("Invalid UI");
        parts = new Part[count];
        Set<String> buttons = new HashSet<>();
        for (int i = 0; i < count; i++) {
            Part p = new Part(in, extended);
            if ((!extended && (p.x + p.width > width || p.y + p.height > height))
                    || (p.button || p.input)
                            && ((!extended && hud)
                                    || (hud && p.input)
                                    || !p.id.matches("[\\p{L}0-9._-]{1,32}")
                                    || !buttons.add(p.id)))
                throw new IllegalArgumentException("Invalid UI part");
            parts[i] = p;
        }
        if (in.isReadable()) throw new IllegalArgumentException("Trailing UI data");
        move(0);
    }

    void readInputError(PacketBuffer in) {
        String id = in.readString(64);
        String text = in.readString(96);
        if (!extended || hud || in.isReadable() || text.isEmpty()) return;
        for (Part p : parts) {
            if (p.input && p.id.equals(id)) {
                p.error = text;
                return;
            }
        }
    }

    void readSubmissions(PacketBuffer in) {
        int count = in.readUnsignedShort();
        if (!extended || hud || count < 1 || count > parts.length * 2)
            throw new IllegalArgumentException("Invalid UI submission table");
        Part[][] table = new Part[parts.length * 2][];
        for (int i = 0; i < count; i++) {
            int button = in.readUnsignedByte(), mouse = in.readUnsignedByte();
            int size = in.readUnsignedByte(), slot = button * 2 + mouse;
            if (button >= parts.length || !parts[button].button || mouse > 1
                    || size < 1 || size > 16 || table[slot] != null)
                throw new IllegalArgumentException("Invalid UI submission button");
            Part[] fields = new Part[size];
            for (int j = 0; j < size; j++) {
                int index = in.readUnsignedByte();
                if (index >= parts.length || !parts[index].input
                        || Arrays.asList(fields).contains(parts[index]))
                    throw new IllegalArgumentException("Invalid UI submission field");
                fields[j] = parts[index];
            }
            table[slot] = fields;
        }
        if (in.isReadable()) throw new IllegalArgumentException("Trailing UI submission data");
        for (int i = 0; i < parts.length; i++) {
            parts[i].leftInputs = table[i * 2];
            parts[i].rightInputs = table[i * 2 + 1];
        }
    }

    /** 该布局引用的服务端图片 (fakegerm:<sha256>) 哈希, 用于打开前预加载. */
    Set<String> assets() {
        Set<String> hashes = new HashSet<>();
        for (Part p : parts) {
            if (p.path.startsWith("fakegerm:")) hashes.add(p.path.substring(9));
            if (p.hoverPath.startsWith("fakegerm:")) hashes.add(p.hoverPath.substring(9));
        }
        return hashes;
    }

    void move(int tick) {
        ticks = tick;
        for (Part p : parts) {
            for (Step step : p.steps) {
                if (tick >= step.start + step.time) {
                    p.x = step.x2;
                    p.y = step.y2;
                    continue;
                }
                double t = tick <= step.start ? 0 : (double) (tick - step.start) / step.time;
                double n = EasingFunc.apply(t, step.easing, step.args);
                p.x = (int) Math.round(step.x1 + (step.x2 - step.x1) * n);
                p.y = (int) Math.round(step.y1 + (step.y2 - step.y1) * n);
                break;
            }
        }
    }

    private static final class Step {
        final int start, time, x1, y1, x2, y2;
        final String easing;
        final double[] args;

        Step(PacketBuffer in) {
            start = in.readInt();
            time = in.readUnsignedShort();
            if (start < 0 || start > 5000000)
                throw new IllegalArgumentException("Invalid UI animation");
            x1 = in.readShort();
            y1 = in.readShort();
            x2 = in.readShort();
            y2 = in.readShort();
            easing = in.readString(16);
            args = new double[easing.equals("cubic-bezier") ? 4 : 0];
            for (int i = 0; i < args.length; i++) {
                args[i] = in.readFloat();
                if (!(Math.abs(args[i]) <= 10))
                    throw new IllegalArgumentException("Invalid easing");
            }
        }
    }

    static final class Part {
        final String id, text, tip, path, hoverPath, align;
        int x, y;
        final int width, height, color, hoverColor, textColor, maxString;
        final float scale;
        final boolean shadow, button, input, wrap, extended;
        final String vertical;
        final Step[] steps;
        GuiTextField field;
        String error;
        Part[] leftInputs, rightInputs;
        List<String> lines;
        boolean unicode;

        Part(PacketBuffer in, boolean extended) {
            this.extended = extended;
            String type = in.readString(16);
            button = "button".equals(type);
            input = extended && "input".equals(type);
            id = in.readString(64);
            x = extended ? in.readShort() : in.readUnsignedShort();
            y = extended ? in.readShort() : in.readUnsignedShort();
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
            vertical = extended ? in.readString(8) : "center";
            wrap = !extended || in.readBoolean();
            maxString = extended ? in.readUnsignedShort() : 0;
            int count = extended ? in.readUnsignedByte() : 0;
            if ((!input && !type.matches("texture|gif|color|button|label"))
                    || (input && (maxString < 1 || maxString > 512 || count != 0))
                    || count > 32
                    || width > 16384
                    || height > 16384
                    || !vertical.matches("top|center|bottom")
                    || width == 0
                    || height == 0
                    || !(scale >= .25f && scale <= 4)
                    || !align.matches("left|right|center"))
                throw new IllegalArgumentException("Invalid UI part");
            steps = new Step[count];
            for (int i = 0; i < count; i++) steps[i] = new Step(in);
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
            if (extended) {
                scale = 1;
                left = offsetX;
                top = offsetY;
                return;
            }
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
            if ((hud && !extended) || scale <= 0) return null;
            float x = (mouseX - left) / scale, y = (mouseY - top) / scale;
            Part hint = null;
            for (int i = parts.length - 1; i >= 0; i--) {
                Part p = parts[i];
                if (x < p.x || x >= p.x + p.width || y < p.y || y >= p.y + p.height) continue;
                if (p.button || p.input) return p;
                if (hint == null && !p.tip.isEmpty()) {
                    if (!hud) return p;
                    hint = p;
                }
            }
            return hint;
        }
    }
}
