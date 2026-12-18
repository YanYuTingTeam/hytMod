package cn.yanyuting.clientmod.player.nametag;

import com.google.gson.*;

/** Accept RainX JSON (a YAML flow mapping) and Germ's flat, single-root YAML. */
final class Tag {
    private static final Gson JSON = new Gson();
    String below;
    String[] above = {};
    Display display;

    static final class Display {
        String displayName, prefix = "", url = "", font = "default";
        float fontScale = 1, offsetNameY;

        String label(String player) {
            return displayName == null ? player : displayName;
        }
    }

    /** 服务端没有提供 NPC 名字时会保留 {player} 占位符, 由客户端用实体自己的名字替换. */
    static String fill(String text, String player) {
        return text.replace("{player}", player)
                .replace("%player%", player)
                .replace("%player_name%", player);
    }

    static Display parse(String data) {
        String text = data.trim();
        JsonObject obj;
        if (text.startsWith("{")) {
            obj = new JsonParser().parse(text).getAsJsonObject();
            if (!obj.entrySet().isEmpty()) {
                JsonElement first = obj.entrySet().iterator().next().getValue();
                if (first.isJsonObject()) obj = first.getAsJsonObject();
            }
        } else {
            obj = new JsonObject();
            for (String line : text.split("\n")) {
                int colon = line.indexOf(':');
                if (colon < 0) continue;
                String key = line.substring(0, colon).trim(),
                        value = line.substring(colon + 1).trim();
                if (value.isEmpty()) continue;
                if (value.startsWith("\"") && value.endsWith("\""))
                    value = new JsonParser().parse(value).getAsString();
                else if (value.startsWith("'") && value.endsWith("'") && value.length() > 1)
                    value = value.substring(1, value.length() - 1).replace("''", "'");
                obj.addProperty(key, value);
            }
        }
        Display d = JSON.fromJson(obj, Display.class);
        if (d.font == null
                || d.url == null
                || d.prefix == null
                || d.prefix.length() > 256
                || d.url.length() > 256
                || d.font.length() > 96
                || (d.displayName != null && d.displayName.length() > 256)
                || !(d.fontScale >= .25f && d.fontScale <= 4)
                || !(Math.abs(d.offsetNameY) <= 8))
            throw new IllegalArgumentException("Invalid nameplate");
        return d;
    }

    void set(int type, String text) {
        if (type == 3) {
            if (text == null || text.length() <= 512) below = text;
        } else if (type == 4) {
            String[] lines = text == null ? new String[0] : text.split("\\r?\\n", 9);
            if (lines.length > 8) return;
            for (String l : lines) if (l.length() > 512) return;
            above = lines;
        } else if (type == 5) display = text == null ? null : parse(text);
    }

    boolean empty() {
        return below == null && above.length == 0 && display == null;
    }
}
