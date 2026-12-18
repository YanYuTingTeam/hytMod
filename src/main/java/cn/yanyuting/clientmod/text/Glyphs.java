package cn.yanyuting.clientmod.text;

import java.util.*;

/** Tokens stay in the original string until the font measures or draws it. */
public final class Glyphs {
    public static final char BASE = '\uea40';
    private static final String[] FACES = {
        "微笑", "呲牙", "闭嘴", "生气", "惊讶", "睡觉", "敲头", "晕", "调皮", "偷笑", "委屈", "思考", "大哭", "亲亲", "舔嘴",
        "笑哭", "捂脸", "斜眼", "震惊", "幽灵", "OK", "赞", "踩", "+1"
    };
    private static final String[] RANKS = {"[VIP]", "[VIP+]", "[SVIP]", "[SVIP+]"};
    public static final int FACE_COUNT = FACES.length;
    private static final Map<Character, List<Map.Entry<String, Character>>> aliases =
            new HashMap<>();
    private static final Map<String, String> cache =
            new LinkedHashMap<String, String>(256, .75f, true) {
                protected boolean removeEldestEntry(Map.Entry<String, String> entry) {
                    return size() > 512;
                }
            };

    static {
        configure(new Properties());
    }

    private Glyphs() {}

    public static String faceName(int index) {
        return FACES[index];
    }

    public static String faceToken(int index) {
        if (index < 0 || index >= FACE_COUNT) throw new IndexOutOfBoundsException();
        return "[#A" + (101 + index) + "]";
    }

    public static synchronized void configure(Properties custom) {
        Map<String, Character> tokens = new HashMap<>();
        for (int i = 0; i < FACE_COUNT; i++) {
            tokens.put(faceToken(i), (char) (BASE + i));
        }
        for (int i = 0; i < RANKS.length; i++) {
            tokens.put(RANKS[i], (char) (BASE + FACE_COUNT + i));
        }
        for (String token : custom.stringPropertyNames()) {
            int id = Integer.parseInt(custom.getProperty(token).trim());
            if (token.isEmpty() || token.length() > 64 || id < 1 || id > FACE_COUNT)
                throw new IllegalArgumentException(token);
            tokens.put(token, (char) (BASE + id - 1));
        }
        aliases.clear();
        for (Map.Entry<String, Character> entry : tokens.entrySet())
            aliases.computeIfAbsent(entry.getKey().charAt(0), c -> new ArrayList<>()).add(entry);
        for (List<Map.Entry<String, Character>> list : aliases.values())
            list.sort(Comparator.comparingInt(e -> -e.getKey().length()));
        cache.clear();
    }

    public static boolean isGlyph(char c) {
        return c >= BASE && c < BASE + 28;
    }

    public static int width(char c) {
        switch (c - BASE) {
            case 24:
                return 27;
            case 25:
                return 33;
            case 26:
                return 31;
            case 27:
                return 37;
            default:
                return 11;
        }
    }

    public static int asset(int index) {
        return index < 24 ? index + 1 : index == 24 ? 997 : index == 25 ? 996 : index + 972;
    }

    static final class Match {
        final int end;
        final char glyph;
        final String format;

        Match(int end, char glyph, String format) {
            this.end = end;
            this.glyph = glyph;
            this.format = format;
        }
    }

    // A styled rank may contain resets and repeated colour codes even between individual letters.
    // Match its visible spelling exactly and retain the formatting in effect at the closing
    // bracket.
    private static Match styledRank(String text, int start) {
        int bracket = start;
        if (text.charAt(start) != '[') {
            if (start + 2 >= text.length()
                    || text.charAt(start + 2) != '['
                    || "fFrR".indexOf(text.charAt(start + 1)) < 0) return null;
            bracket += 2;
        }
        int p = bracket + 1;
        StringBuilder format = null;
        int letters = 0;
        boolean svip = false, plus = false;
        while (p < text.length()) {
            char c = text.charAt(p++);
            if ((c == '§' || c == '&') && p < text.length()) {
                char code = Character.toLowerCase(text.charAt(p++));
                if ("0123456789abcdefklmnor".indexOf(code) < 0) return null;
                if (format == null) {
                    format = new StringBuilder();
                    if (bracket > start) format.append('§').append(text.charAt(start + 1));
                }
                if ("0123456789abcdefr".indexOf(code) >= 0) format.setLength(0);
                format.append('§').append(code);
                continue;
            }
            if (letters == 0) svip = c == 's' || c == 'S';
            String name = svip ? "SVIP" : "VIP";
            if (letters < name.length()) {
                if (Character.toUpperCase(c) != name.charAt(letters++)) return null;
            } else if (c == '+' && !plus) {
                plus = true;
            } else if (c == ']' && format != null) {
                int index = (svip ? 2 : 0) + (plus ? 1 : 0);
                return new Match(p, (char) (BASE + FACE_COUNT + index), format.toString());
            } else return null;
        }
        return null;
    }

    static synchronized Match match(String text, int start) {
        char c = text.charAt(start);
        List<Map.Entry<String, Character>> choices = aliases.get(c);
        if (choices != null)
            for (Map.Entry<String, Character> entry : choices)
                if (text.startsWith(entry.getKey(), start))
                    return new Match(start + entry.getKey().length(), entry.getValue(), "");
        return c == '[' || c == '§' || c == '&' ? styledRank(text, start) : null;
    }

    static int tokenEnd(String text, int start) {
        Match match = match(text, start);
        if (match != null) return match.end;
        return Math.min(text.length(), start + (text.charAt(start) == '§' ? 2 : 1));
    }

    // Vanilla recursively wraps the same suffix forever if only colour codes fit before an icon.
    public static int wrapBreak(int end, String text) {
        if (end >= text.length() || !isGlyph(text.charAt(end))) return end;
        for (int i = 0; i < end; i += 2) if (text.charAt(i) != '§') return end;
        return end + 1;
    }

    public static synchronized String compact(String text) {
        if (text == null || text.isEmpty() || text.length() > 32767) return text;
        String hit = cache.get(text);
        if (hit != null) return text.equals(hit) ? text : hit;
        StringBuilder result = null;
        int copied = 0;
        for (int i = 0; i < text.length(); i++) {
            Match match = match(text, i);
            if (match == null) continue;
            if (result == null) result = new StringBuilder(text.length());
            result.append(text, copied, i).append(match.format).append(match.glyph);
            copied = match.end;
            i = copied - 1;
        }
        String value =
                result == null ? text : result.append(text, copied, text.length()).toString();
        if (text.length() <= 512) cache.put(text, value);
        return value;
    }
}
