package cn.yanyuting.clientmod.player.nametag;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.*;

/** Each request has exactly one contiguous stream. Never allocate from an unsolicited frame. */
final class Transfer {
    static final int MAX_FILE = 2 * 1024 * 1024;
    final String hash;
    final long started = System.nanoTime();
    private byte[] bytes;
    private int pos;

    Transfer(String hash) {
        this.hash = hash;
    }

    byte[] accept(byte[] packet) {
        if (packet.length <= 72
                || packet.length > 24072
                || !hash.equals(new String(packet, 0, 64, StandardCharsets.US_ASCII))) return null;
        ByteBuffer b = ByteBuffer.wrap(packet);
        b.position(64);
        int size = b.getInt(), offset = b.getInt();
        if (offset != pos || size <= 0 || size > MAX_FILE || b.remaining() > size - pos) return null;
        if (bytes == null) bytes = new byte[size];
        if (size != bytes.length) return null;
        int n = b.remaining();
        b.get(bytes, pos, n);
        pos += n;
        if (pos != size) return null;
        try {
            StringBuilder digest = new StringBuilder();
            for (byte c : MessageDigest.getInstance("SHA-256").digest(bytes))
                digest.append(String.format(java.util.Locale.ROOT, "%02x", c & 255));
            if (!hash.contentEquals(digest))
                throw new IllegalArgumentException("Incorrect texture digest");
            return bytes;
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }
}
