package cn.yanyuting.clientmod.gui;

import cn.yanyuting.clientmod.gui.UiLayout.Part;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.PacketBuffer;

/** 组件坐标始终相对直接父组件。绘制与命中使用同一份先序列表和裁剪结果。 */
final class UiTree {
    private UiTree() {}

    static final class Rect {
        int left, top, right, bottom;

        void set(int x, int y, int w, int h, Rect clip) {
            left = clip == null ? x : Math.max(x, clip.left);
            top = clip == null ? y : Math.max(y, clip.top);
            right = clip == null ? x + w : Math.min(x + w, clip.right);
            bottom = clip == null ? y + h : Math.min(y + h, clip.bottom);
        }

        boolean contains(float x, float y) {
            return left <= x && x < right && top <= y && y < bottom;
        }

        boolean intersects(Part p) {
            return left < right && top < bottom && p.x < right && p.y < bottom
                    && p.x + p.width > left && p.y + p.height > top;
        }
    }

    // 滚动条画在本组件的所有后代之后、下一个同级组件之前。
    static final class Entry {
        final Part part;
        final Bar bar;

        Entry(Part part, Bar bar) {
            this.part = part;
            this.bar = bar;
        }
    }

    static List<Entry> read(UiLayout ui, PacketBuffer in) {
        List<Entry> order = new ArrayList<>(ui.parts.length);
        ArrayDeque<Part> path = new ArrayDeque<>();
        for (int i = 0; i < ui.parts.length; i++) {
            Part p = ui.parts[i];
            if (in != null) {
                int parent = in.readUnsignedByte(), mode = in.readUnsignedByte();
                if (parent > i || mode > 3) throw new IllegalArgumentException("Invalid UI hierarchy");
                p.parent = parent == 0 ? null : ui.parts[parent - 1];
                while (!path.isEmpty() && path.peek() != p.parent) finish(order, path.pop());
                if (path.peek() != p.parent || path.size() >= 16
                        || p.parent != null && p.parent.tab != 0 && p.tab != p.parent.tab)
                    throw new IllegalArgumentException("Invalid UI parent or tab");
                path.push(p);
                p.clip = p.parent == null ? null : p.parent.childClip;
                p.childClip = mode == 0 ? p.clip : new Rect();
                if (mode >= 2) p.scroll = new Scroll(ui, p, mode, in);
            }
            order.add(new Entry(p, null));
        }
        while (!path.isEmpty()) finish(order, path.pop());
        return order;
    }

    private static void finish(List<Entry> order, Part p) {
        if (p.scroll == null) return;
        order.add(new Entry(p, p.scroll.horizontal));
        order.add(new Entry(p, p.scroll.vertical));
    }

    // 以动画目标位置计算范围，避免滑入过程中滚动条跳动。visible 的后代也计入外层滚动范围。
    static void measure(UiLayout ui) {
        for (Part p : ui.parts) {
            p.minX = p.minY = 0;
            p.maxX = p.width;
            p.maxY = p.height;
        }
        for (int i = ui.parts.length - 1; i >= 0; i--) {
            Part p = ui.parts[i], parent = p.parent;
            if (!ui.visible(p)) continue;
            if (p.scroll != null) p.scroll.measure(p);
            if (parent == null) continue;
            boolean visible = p.childClip == p.clip;
            parent.minX = Math.min(parent.minX, p.targetX + (visible ? p.minX : 0));
            parent.minY = Math.min(parent.minY, p.targetY + (visible ? p.minY : 0));
            parent.maxX = Math.max(parent.maxX, p.targetX + (visible ? p.maxX : p.width));
            parent.maxY = Math.max(parent.maxY, p.targetY + (visible ? p.maxY : p.height));
        }
    }

    static void position(UiLayout ui) {
        for (Part p : ui.parts) {
            if (!ui.visible(p)) continue;
            Part parent = p.parent;
            p.x = p.localX;
            p.y = p.localY;
            if (parent != null) {
                p.x += parent.x;
                p.y += parent.y;
                if (parent.scroll != null) {
                    p.x -= parent.scroll.horizontal.offset;
                    p.y -= parent.scroll.vertical.offset;
                }
            }
            if (p.childClip != p.clip) p.childClip.set(p.x, p.y, p.width, p.height, p.clip);
            if (p.field != null && p.clip != null && !p.clip.intersects(p)) p.field.setFocused(false);
        }
    }

    static final class Scroll {
        final Bar horizontal, vertical;
        final int show, width, step, color, hover, trackColor;
        final String thumb, track;
        final boolean always;

        Scroll(UiLayout ui, Part owner, int mode, PacketBuffer in) {
            show = in.readUnsignedByte();
            width = in.readUnsignedByte();
            step = in.readUnsignedShort();
            if (show > 2 || width < 1 || width > 64 || step < 1 || step > 16384)
                throw new IllegalArgumentException("Invalid UI scrollbar");
            always = show == 1 || show == 0 && mode == 3;
            color = in.readInt();
            hover = in.readInt();
            trackColor = in.readInt();
            thumb = Part.image(in.readString(256));
            track = Part.image(in.readString(256));
            ui.addAsset(thumb);
            ui.addAsset(track);
            horizontal = new Bar(owner, true);
            vertical = new Bar(owner, false);
        }

        void measure(Part p) {
            horizontal.range(p.minX, p.maxX - p.width);
            vertical.range(p.minY, p.maxY - p.height);
            boolean x = show != 2 && horizontal.max > horizontal.min;
            boolean y = show != 2 && (always || vertical.max > vertical.min);
            int size = Math.min(width, Math.min(p.width, p.height));
            horizontal.layout(x ? size : 0, p.width - (y ? size : 0));
            vertical.layout(y ? size : 0, p.height - (x ? size : 0));
        }
    }

    /** 两个方向共用滑块、拖动、点击轨道及滚轮换算。offset 也可为负（向左或向上溢出）。 */
    static final class Bar {
        final Part owner;
        final boolean horizontal;
        int min, max, offset, thickness, length, thumb;

        Bar(Part owner, boolean horizontal) {
            this.owner = owner;
            this.horizontal = horizontal;
        }

        void range(int low, int high) {
            min = low;
            max = high;
            set(offset);
        }

        void layout(int size, int track) {
            thickness = size;
            length = track;
            if (track <= 1) {
                thumb = track;
                return;
            }
            int view = horizontal ? owner.width : owner.height;
            int minThumb = Math.min(8, Math.max(1, length / 2));
            thumb = max == min ? length : Math.min(length - 1,
                    Math.max(minThumb, (int) Math.round((double) length * view / (view + max - min))));
        }

        boolean shown() { return thickness > 0 && length > 0; }
        int x() { return owner.x + (horizontal ? 0 : owner.width - thickness); }
        int y() { return owner.y + (horizontal ? owner.height - thickness : 0); }
        int along(int x, int y) { return horizontal ? x - x() : y - y(); }

        boolean contains(float x, float y) {
            return shown() && x >= x() && y >= y() && x < x() + (horizontal ? length : thickness)
                    && y < y() + (horizontal ? thickness : length);
        }

        int start() {
            return min == max ? 0 : (int) Math.round((double) (offset - min) * (length - thumb) / (max - min));
        }

        boolean set(int value) {
            int old = offset;
            offset = Math.max(min, Math.min(max, value));
            return old != offset;
        }
    }

    static final class Drag {
        final UiLayout ui;
        final Bar bar;
        final int grab;

        Drag(UiLayout ui, Bar bar, int x, int y) {
            this.ui = ui;
            this.bar = bar;
            int pos = bar.along(x - ui.offsetX, y - ui.offsetY) - bar.start();
            grab = pos >= 0 && pos < bar.thumb ? pos : bar.thumb / 2;
            if (pos < 0 || pos >= bar.thumb) move(x, y);
        }

        void move(int x, int y) {
            int travel = bar.length - bar.thumb;
            if (!bar.shown() || travel <= 0 || !ui.visible(bar.owner)) return;
            int distance = bar.along(x - ui.offsetX, y - ui.offsetY) - grab;
            double fraction = Math.max(0, Math.min(1, (double) distance / travel));
            if (bar.set(bar.min + (int) Math.round(fraction * (bar.max - bar.min)))) position(ui);
        }
    }
}
