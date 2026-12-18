package cn.yanyuting.clientmod.gui;

import cn.yanyuting.clientmod.AssetProtocol;

import net.minecraft.client.gui.GuiTextField;
import net.minecraft.network.PacketBuffer;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class UiLayout {
    static final int INTERACTIVE = 86, SELECT_TAB = 87, HOVER_CLICK = 88, MODEL_UI = 89, LAYER_UI = 90, TREE_UI = 91;
    final long token, order;
    final boolean hud, modal;
    final int zIndex;
    long focusedAt;
    int loadingTicks; // 非零时仍在等本窗口的贴图, 不参与命中和计时.
    final int width, height, backdrop;
    final String anchor;
    final Part[] parts;
    final List<UiTree.Entry> paint;
    final boolean nested;
    private final Set<String> assets = new HashSet<>();
    final boolean extended, closable;
    final int offsetX, offsetY, lifetime;
    int ticks;
    private int tab, tabStart;
    boolean hoverClick;
    private Part hovered;
    private long hoverStart;

    UiLayout(long token, PacketBuffer in) {
        this(token, in, false);
    }

    UiLayout(long token, PacketBuffer in, boolean extended) {
        this(token, in, extended, false);
    }

    UiLayout(long token, PacketBuffer in, boolean extended, boolean interactive) {
        this(token, in, extended, interactive, false, false, false);
    }

    static UiLayout read(int op, long token, PacketBuffer in) {
        boolean layered = op == LAYER_UI || op == TREE_UI;
        return new UiLayout(token, in, op != 76, op == INTERACTIVE,
                op == MODEL_UI || layered, layered, op == TREE_UI);
    }

    private UiLayout(long token, PacketBuffer in, boolean extended, boolean interactive,
                     boolean enhanced, boolean layered, boolean nested) {
        this.nested = nested;
        this.token = token;
        this.extended = extended;
        order = layered ? in.readLong() : 0;
        zIndex = layered ? in.readShort() : 0;
        modal = layered && in.readBoolean();
        if (enhanced) interactive = in.readBoolean();
        hud = in.readBoolean();
        if (order < 0 || hud && modal) throw new IllegalArgumentException("Invalid UI layer");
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
        int entities = 0;
        for (int i = 0; i < count; i++) {
            Part p = new Part(in, extended, enhanced, nested);
            if (p.entity != null && ++entities > 16) throw new IllegalArgumentException("Too many UI entities");
            if ((!extended && (p.x + p.width > width || p.y + p.height > height))
                    || (p.button || p.input)
                            && ((!extended && hud)
                                    || (hud && p.input)
                                    || !p.id.matches("[\\p{L}0-9._-]{1,32}")
                                    || !buttons.add(p.id)))
                throw new IllegalArgumentException("Invalid UI part");
            parts[i] = p;
            addAsset(p.path);
            addAsset(p.hoverPath);
        }
        if (interactive) readInteractions(in);
        paint = UiTree.read(this, nested ? in : null);
        if (nested) UiTree.measure(this);
        if (in.isReadable()) throw new IllegalArgumentException("Trailing UI data");
        move(0);
    }

    void addAsset(String path) {
        if (path.startsWith(AssetProtocol.HASH_PREFIX)) assets.add(path.substring(AssetProtocol.HASH_PREFIX.length()));
    }

    private void readInteractions(PacketBuffer in) {
        if (!extended || hud) throw new IllegalArgumentException("Invalid interactive UI");
        tab = in.readUnsignedByte();
        for (Part p : parts) {
            p.tab = in.readUnsignedByte();
            if (p.tab > parts.length || (p.tab != 0 && p.input))
                throw new IllegalArgumentException("Invalid UI tab");
            if (!p.button) continue;
            p.hoverScale = in.readFloat();
            if (!(p.hoverScale >= 1 && p.hoverScale <= 2))
                throw new IllegalArgumentException("Invalid UI hover scale");
            p.hoverName = in.readString(512);
            int target = in.readUnsignedByte();
            if (target == 0) continue;
            if (target > parts.length || !parts[target - 1].label)
                throw new IllegalArgumentException("Invalid UI hover target");
            p.hoverTarget = parts[target - 1];
            p.hoverText = in.readString(512);
        }
        for (Part p : parts)
            if (p.hoverTarget != null && p.hoverTarget.tab != 0)
                throw new IllegalArgumentException("Hidden UI hover target");
        checkTab(tab);
    }

    private void checkTab(int next) {
        if (next == 0) return;
        for (Part p : parts) if (p.tab == next) return;
        throw new IllegalArgumentException("Unknown UI tab");
    }

    void readTab(PacketBuffer in) {
        int next = in.readUnsignedByte();
        if (in.isReadable()) throw new IllegalArgumentException("Trailing UI tab data");
        checkTab(next);
        if (next == tab) return;
        tab = next;
        if (nested) UiTree.measure(this);
        tabStart = ticks;
        if (hovered != null && !visible(hovered)) hover(null, 0);
        move(ticks);
    }

    boolean visible(Part p) {
        return p.tab == 0 || p.tab == tab;
    }

    // 仅由真实绘制时的命中变化触发. 同一窗口重排恢复 hover 时不重播.
    boolean entersAudibleButton(Part next) {
        return hoverClick && next != null && next.button && next != hovered && visible(next);
    }

    // 按钮贴图和标题只在悬停时切换; 说明区域保留最后一次预览, 直到指向下一项.
    long hover(Part next, long now) {
        if (hovered != next) {
            if (hovered != null && !hovered.hoverName.isEmpty()) hovered.display(hovered.text);
            hovered = next;
            hoverStart = now;
            if (next != null) {
                if (!next.hoverName.isEmpty()) next.display(next.hoverName);
                next.preview(ticks);
            }
        }
        return Math.max(0L, now - hoverStart);
    }

    // 同一窗口的尺寸/变量更新不重播入场动画, 说明改用新布局中已经替换过变量的文字.
    void resume(UiLayout prior) {
        tabStart = tab == prior.tab ? prior.tabStart : prior.ticks;
        move(prior.ticks);
        for (int i = 0; i < Math.min(parts.length, prior.parts.length); i++) {
            Part p = parts[i], old = prior.parts[i];
            if (!p.id.equals(old.id)) continue;
            if (p.scroll != null && old.scroll != null) {
                p.scroll.horizontal.set(old.scroll.horizontal.offset);
                p.scroll.vertical.set(old.scroll.vertical.offset);
            }
            if (p.entity != null && p.entity.sameAs(old.entity)) p.entity = old.entity;
            if (!p.button) continue;
            if (old.hoverTarget != null && old.hoverTarget.source == old) p.preview(old.hoverTarget.textStart);
            if (prior.hovered == old && visible(p)) hover(p, prior.hoverStart);
        }
        if (nested) UiTree.position(this);
    }

    int textTime(Part part) {
        return ticks - (part.tab != 0 ? tabStart : part.textStart);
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
        return assets;
    }

    void move(int time) {
        ticks = time;
        for (Part p : parts) if (visible(p)) move(p, p.tab == 0 ? time : time - tabStart);
        if (nested) UiTree.position(this);
    }

    // 分组滑出通常只有几个 tick, 渲染帧间也要更新位置. 点击检测沿用最后一次绘制的坐标.
    void interpolateTab(float partialTicks) {
        if (tab == 0) return;
        for (Part p : parts)
            if (p.tab == tab && p.steps.length > 0) move(p, ticks - tabStart + partialTicks);
        if (nested) UiTree.position(this);
    }

    private static void move(Part p, double tick) {
        for (Step step : p.steps) {
            if (tick >= step.start + step.time) {
                p.x = p.localX = step.x2;
                p.y = p.localY = step.y2;
                continue;
            }
            double t = tick <= step.start ? 0 : (tick - step.start) / step.time;
            double n = EasingFunc.apply(t, step.easing, step.args);
            p.x = p.localX = (int) Math.round(step.x1 + (step.x2 - step.x1) * n);
            p.y = p.localY = (int) Math.round(step.y1 + (step.y2 - step.y1) * n);
            break;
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
        int x, y, localX, localY;
        final int targetX, targetY;
        Part parent;
        UiTree.Rect clip, childClip;
        UiTree.Scroll scroll;
        int minX, minY, maxX, maxY;
        final int width, height, color, hoverColor, textColor, maxString;
        final float scale;
        final boolean shadow, button, input, label, wrap, extended;
        final String vertical;
        final Step[] steps;
        GuiTextField field;
        String error;
        Part[] leftInputs, rightInputs;
        List<String> lines;
        boolean unicode;
        int tab;
        float hoverScale = 1;
        String hoverName = "", hoverText, displayText;
        Part hoverTarget, source;
        UiEntity entity;
        UiTypewriter typing;
        int textStart;

        void display(String value) {
            if (displayText.equals(value)) return;
            displayText = value;
            lines = null;
        }

        void preview(int now) {
            if (hoverTarget != null) {
                if (!hoverTarget.displayText.equals(hoverText)) hoverTarget.textStart = now;
                hoverTarget.source = this;
                hoverTarget.display(hoverText);
            }
        }

        Part(PacketBuffer in, boolean extended, boolean enhanced, boolean nested) {
            this.extended = extended;
            String type = in.readString(16);
            button = "button".equals(type);
            label = "label".equals(type);
            input = extended && "input".equals(type);
            id = in.readString(64);
            x = localX = extended ? in.readShort() : in.readUnsignedShort();
            y = localY = extended ? in.readShort() : in.readUnsignedShort();
            width = in.readUnsignedShort();
            height = in.readUnsignedShort();
            color = in.readInt();
            hoverColor = in.readInt();
            textColor = in.readInt();
            scale = in.readFloat();
            shadow = in.readBoolean();
            align = in.readString(8);
            displayText = text = in.readString(512);
            tip = in.readString(256);
            path = image(in.readString(256));
            hoverPath = image(in.readString(256));
            vertical = extended ? in.readString(8) : "center";
            wrap = !extended || in.readBoolean();
            maxString = extended ? in.readUnsignedShort() : 0;
            int count = extended ? in.readUnsignedByte() : 0;
            boolean model = enhanced && "entity".equals(type);
            if ((!input && !model && !(nested && "container".equals(type)) && !type.matches("texture|gif|color|button|label"))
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
            targetX = count == 0 ? x : steps[count - 1].x2;
            targetY = count == 0 ? y : steps[count - 1].y2;
            if (model) entity = new UiEntity(in);
            if (enhanced && label && in.readBoolean()) typing = new UiTypewriter(in);
        }

        static String image(String path) {
            if (path.isEmpty()
                    || path.matches(AssetProtocol.HASH_PREFIX + "[a-f0-9]{64}")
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

        boolean contains(int x, int y) {
            return x >= left && x < left + width * scale && y >= top && y < top + height * scale;
        }

        UiTree.Bar bar;

        boolean captures(int x, int y) {
            return hit(x, y) != null || bar != null;
        }

        boolean wheel(int mouseX, int mouseY, int delta, boolean horizontal) {
            if (delta == 0 || !nested) return false;
            Part hit = hit(mouseX, mouseY);
            boolean inside = false;
            for (Part p = bar == null ? hit : bar.owner; p != null; p = p.parent) {
                if (p.scroll == null) continue;
                UiTree.Scroll scroll = p.scroll;
                boolean useX = bar == scroll.horizontal || scroll.vertical.min == scroll.vertical.max
                        || horizontal && scroll.horizontal.min != scroll.horizontal.max;
                UiTree.Bar axis = useX ? scroll.horizontal : scroll.vertical;
                if (axis.min == axis.max) continue;
                inside = true;
                if (axis.set(axis.offset + (delta < 0 ? scroll.step : -scroll.step))) {
                    UiTree.position(UiLayout.this);
                    return true;
                }
            }
            return inside;
        }

        Part hit(int mouseX, int mouseY) {
            bar = null;
            if (mouseX == Integer.MIN_VALUE || (hud && !extended) || scale <= 0) return null;
            float x = (mouseX - left) / scale, y = (mouseY - top) / scale;
            Part hint = null;
            for (int i = paint.size() - 1; i >= 0; i--) {
                UiTree.Entry item = paint.get(i);
                Part p = item.part;
                if (!visible(p) || p.clip != null && !p.clip.contains(x, y)) continue;
                if (p.tab != 0 && p.steps.length > 0 && ticks - tabStart < p.steps[0].start) continue;
                if (item.bar != null) {
                    if (!item.bar.contains(x, y)) continue;
                    bar = item.bar;
                    return null;
                }
                if (x < p.x || x >= p.x + p.width || y < p.y || y >= p.y + p.height) continue;
                if (p.button || p.input) return p;
                if (p.scroll != null) return hint == null ? p : hint;
                if (hint == null && !p.tip.isEmpty()) {
                    if (!hud) return p;
                    hint = p;
                }
            }
            return hint;
        }
    }
}
