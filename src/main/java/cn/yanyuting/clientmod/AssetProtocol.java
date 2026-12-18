package cn.yanyuting.clientmod;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * RainX 资源协商协议: 服务端用 NEED(84) 列出资源哈希, 客户端用 MISSING(85) 只回报本地缺少的哈希.
 * 格式: int op, long token, int count, count x (VarInt 长度 + UTF-8 SHA-256 哈希).
 * fg:ui 与 fg:asset 共用; 旧的资源分块以 64 字节 ASCII 哈希开头, 不会与 op84/85 混淆.
 */
public final class AssetProtocol {
    public static final int NEED = 84, MISSING = 85, MAX_HASHES = 4096;
    // 线上哈希 URI 是既有协议的一部分, 不是插件名或本地资源域.
    public static final String HASH_PREFIX = "fakegerm:";
    private static final int HASH_LENGTH = 64;

    private AssetProtocol() {}

    public static final class Packet {
        public final long token;
        public final List<String> hashes;

        Packet(long token, List<String> hashes) {
            this.token = token;
            this.hashes = Collections.unmodifiableList(hashes);
        }
    }

    public static boolean isNeed(byte[] data) {
        return op(data) == NEED;
    }

    public static boolean isMissing(byte[] data) {
        return op(data) == MISSING;
    }

    private static int op(byte[] data) {
        if (data == null || data.length < 16) return -1;
        return ((data[0] & 255) << 24)
                | ((data[1] & 255) << 16)
                | ((data[2] & 255) << 8)
                | (data[3] & 255);
    }

    public static Packet decodeNeed(byte[] data) throws IOException {
        return decode(data, NEED);
    }

    public static Packet decodeMissing(byte[] data) throws IOException {
        return decode(data, MISSING);
    }

    private static Packet decode(byte[] data, int expected) throws IOException {
        if (data == null) throw new IOException("Empty asset packet");
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(data))) {
            if (in.readInt() != expected) throw new IOException("Unexpected asset op");
            long token = in.readLong();
            int count = in.readInt();
            if (count < 0 || count > MAX_HASHES) throw new IOException("Invalid asset count");
            List<String> hashes = new ArrayList<String>(count);
            for (int i = 0; i < count; i++) {
                String hash = readString(in);
                if (!isHash(hash)) throw new IOException("Invalid asset hash");
                hashes.add(hash);
            }
            if (in.available() != 0) throw new IOException("Trailing asset data");
            return new Packet(token, hashes);
        }
    }

    public static byte[] encodeNeed(long token, Collection<String> hashes) {
        return encode(NEED, token, hashes);
    }

    public static byte[] encodeMissing(long token, Collection<String> hashes) {
        return encode(MISSING, token, hashes);
    }

    private static byte[] encode(int op, long token, Collection<String> hashes) {
        try {
            ByteArrayOutputStream data = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(data);
            out.writeInt(op);
            out.writeLong(token);
            out.writeInt(hashes.size());
            for (String hash : hashes) {
                if (!isHash(hash)) throw new IllegalArgumentException("Invalid asset hash");
                writeString(out, hash);
            }
            out.flush();
            return data.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    public static boolean isHash(String hash) {
        if (hash == null || hash.length() != HASH_LENGTH) return false;
        for (int i = 0; i < hash.length(); i++) {
            char c = hash.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f'))) return false;
        }
        return true;
    }

    private static void writeString(DataOutputStream out, String value) throws IOException {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        int n = bytes.length;
        while (n >= 128) {
            out.writeByte((n & 127) | 128);
            n >>>= 7;
        }
        out.writeByte(n);
        out.write(bytes);
    }

    private static String readString(DataInputStream in) throws IOException {
        int n = 0;
        for (int shift = 0; shift <= 14; shift += 7) {
            int b = in.readUnsignedByte();
            n |= (b & 127) << shift;
            if (n > HASH_LENGTH) throw new IOException("Oversized asset string");
            if (b < 128) {
                byte[] bytes = new byte[n];
                in.readFully(bytes);
                return new String(bytes, StandardCharsets.UTF_8);
            }
        }
        throw new IOException("Invalid VarInt");
    }
}
