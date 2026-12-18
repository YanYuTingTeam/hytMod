package cn.yanyuting.clientmod.gui;

import net.minecraft.network.PacketBuffer;

import java.util.List;

/** 时间以客户端 tick 计. 输入是已折行、已压缩表情的全文, 格式码不消耗字数. */
final class UiTypewriter {
    private final int start, duration, interval;
    private List<String> lines;
    private String[] shown;
    private int total, last;

    UiTypewriter(PacketBuffer in) {
        start = in.readInt();
        duration = in.readUnsignedShort();
        interval = in.readUnsignedByte();
        if (start < 0 || start > 5000000 || duration == 0 || interval > 100)
            throw new IllegalArgumentException("Invalid typewriter timing");
    }

    String line(int i) {
        return shown[i];
    }

    void update(List<String> text, int tick) {
        if (lines != text) {
            lines = text;
            shown = new String[lines.size()];
            total = 0;
            for (String line : lines) {
                for (int i = 0; i < line.length();) {
                    int end = next(line, i);
                    if (!format(line, i)) total++;
                    i = end;
                }
            }
            last = -1;
        }
        int age = tick - start;
        int count;
        if (age < 0) count = 0;
        else if (interval > 0) count = Math.min(total, 1 + age / interval);
        else if (age >= duration - 1 || total == 0) count = total;
        else count = 1 + (total - 1) * age / (duration - 1);
        if (last == count) return;
        last = count;
        for (int row = 0; row < lines.size(); row++) {
            String line = lines.get(row);
            int i = 0;
            while (i < line.length() && count > 0) {
                if (!format(line, i)) count--;
                i = next(line, i);
            }
            shown[row] = line.substring(0, i);
        }
    }

    private static boolean format(String s, int i) {
        return s.charAt(i) == '§' && i + 1 < s.length();
    }

    private static int next(String s, int i) {
        if (format(s, i)) return i + 2;
        i += Character.charCount(s.codePointAt(i));
        while (i < s.length()) {
            int c = s.codePointAt(i);
            int type = Character.getType(c);
            if (type != Character.NON_SPACING_MARK && type != Character.COMBINING_SPACING_MARK
                    && type != Character.ENCLOSING_MARK) break;
            i += Character.charCount(c);
        }
        return i;
    }
}
