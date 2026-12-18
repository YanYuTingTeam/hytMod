package cn.yanyuting.clientmod.text;

import net.minecraft.client.gui.FontRenderer;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.Style;
import net.minecraft.util.text.TextComponentString;

import java.util.ArrayList;
import java.util.List;

/** Joins tokens split across chat components before vanilla measures each piece independently. */
public final class ChatGlyphs {
    private ChatGlyphs() {}

    public static int prepare(List<ITextComponent> parts, int width) {
        join(parts);
        // Normal chat is at least 40 px wide. A narrower custom GUI must still be able to
        // consume one complete icon, or splitText will keep re-queuing the same component.
        if (width >= 38) return width;
        for (ITextComponent part : parts) {
            String text = Glyphs.compact(part.getUnformattedComponentText());
            boolean bold = part.getStyle().getBold();
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (c == '§' && i + 1 < text.length()) {
                    char code = Character.toLowerCase(text.charAt(++i));
                    if (code == 'l') bold = true;
                    if (code == 'r') bold = false;
                } else if (Glyphs.isGlyph(c)) {
                    width = Math.max(width, Glyphs.width(c) + (bold ? 1 : 0));
                }
            }
        }
        return width;
    }

    // This list is GuiUtilRenderComponents' temporary display copy. Never edit the source message.
    private static void join(List<ITextComponent> parts) {
        if (parts.size() < 2) return;
        int[] ends = new int[parts.size()];
        StringBuilder raw = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) {
            raw.append(parts.get(i).getUnformattedComponentText());
            if (raw.length() > 32767) return;
            ends[i] = raw.length();
        }
        String text = raw.toString();
        List<ITextComponent> display = null;
        int consumed = 0;
        for (int i = 0; i < parts.size(); i++) {
            int start = i == 0 ? 0 : ends[i - 1];
            int from = Math.max(start, consumed), to = ends[i];
            if (from >= to) continue;
            Glyphs.Match crossing = null;
            for (int pos = from; pos < to; ) {
                Glyphs.Match match = Glyphs.match(text, pos);
                if (match != null && match.end > to) {
                    crossing = match;
                    to = pos;
                    break;
                }
                pos = match == null ? pos + 1 : match.end;
            }
            if (crossing != null && display == null) display = new ArrayList<>(parts.subList(0, i));
            if (display == null) continue;
            ITextComponent part = parts.get(i);
            if (from == start && to == ends[i]) display.add(part);
            else if (from < to) {
                String codes = FontRenderer.getFormatFromString(text.substring(start, from));
                display.add(
                        new TextComponentString(codes + text.substring(from, to))
                                .setStyle(part.getStyle().createDeepCopy()));
            }
            if (crossing != null) {
                consumed = crossing.end;
                // The clickable/hoverable part may be the rank itself rather than its brackets.
                Style icon = new Style();
                for (int j = i; j < parts.size(); j++) {
                    Style style = parts.get(j).getStyle();
                    if (icon.getClickEvent() == null) icon.setClickEvent(style.getClickEvent());
                    if (icon.getHoverEvent() == null) icon.setHoverEvent(style.getHoverEvent());
                    if (icon.getInsertion() == null) icon.setInsertion(style.getInsertion());
                    if (ends[j] >= consumed) break;
                }
                display.add(new TextComponentString(String.valueOf(crossing.glyph)).setStyle(icon));
            }
        }
        if (display != null) {
            parts.clear();
            parts.addAll(display);
        }
    }
}
