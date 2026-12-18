package cn.yanyuting.clientmod.gui;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** GUI 与 HUD 分栈. 顺序来自服务端, 与变量、图片的到达顺序无关. */
final class UiStack {
    private static final Comparator<UiLayout> ORDER = Comparator
            .comparingInt((UiLayout u) -> u.zIndex).thenComparingLong(u -> u.order);
    final List<UiLayout> layers = new ArrayList<>();
    private long focusSequence;

    UiLayout find(long token) {
        for (UiLayout ui : layers) if (ui.token == token) return ui;
        return null;
    }

    UiLayout top() {
        for (int i = layers.size() - 1; i >= 0; i--) {
            UiLayout ui = layers.get(i);
            if (ui.loadingTicks == 0) return ui;
        }
        return null;
    }

    void focus(UiLayout ui) {
        ui.focusedAt = ++focusSequence;
    }

    // 记住用户最后点选的窗口. 新弹窗临时获得焦点, 关闭后仍可回到之前的输入框.
    UiLayout keyboard() {
        UiLayout result = null;
        for (int i = layers.size() - 1; i >= 0; i--) {
            UiLayout ui = layers.get(i);
            if (ui.loadingTicks != 0) continue;
            if (result == null || ui.focusedAt > result.focusedAt) result = ui;
            if (ui.modal) break;
        }
        return result;
    }

    // 旧协议和普通窗口共用 order=0. 只替换基础层, 其它层由服务端按 token 撤回,
    // 否则迟到的基础布局或尺寸更新会把已经显示的弹窗一起清掉.
    UiLayout put(UiLayout next) {
        UiLayout prior = find(next.token);
        if (prior != null) {
            if (prior.order != next.order || prior.zIndex != next.zIndex || prior.modal != next.modal)
                throw new IllegalArgumentException("UI layer changed during refresh");
            next.focusedAt = prior.focusedAt;
            next.loadingTicks = prior.loadingTicks;
            next.resume(prior);
            layers.set(layers.indexOf(prior), next);
            return prior;
        }
        if (next.order == 0) layers.removeIf(ui -> ui.order == 0);
        if (layers.size() >= 16) throw new IllegalArgumentException("Too many UI layers");
        layers.add(next);
        layers.sort(ORDER);
        return null;
    }

    UiLayout pointer(int w, int h, int x, int y) {
        if (x == Integer.MIN_VALUE) return null;
        for (int i = layers.size() - 1; i >= 0; i--) {
            UiLayout ui = layers.get(i);
            if (ui.loadingTicks != 0) continue;
            UiLayout.View view = ui.new View(w, h);
            // 普通窗口的空白区域不穿透. HUD 覆盖全屏, 只有实际命中才占用指针.
            if (ui.modal || !ui.hud && view.contains(x, y) || view.hit(x, y) != null) return ui;
        }
        // 窗外仍可让最上层的实体跟随鼠标.
        return top();
    }
}
