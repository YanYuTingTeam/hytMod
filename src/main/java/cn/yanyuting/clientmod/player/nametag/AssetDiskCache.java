package cn.yanyuting.clientmod.player.nametag;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.AtomicMoveNotSupportedException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

/**
 * 玩家本地的永久资源缓存 (客户端目录下 YanYuTing/assets). 按 SHA-256 内容寻址;
 * 同一个资源名只要文件还在就直接使用, 不会因容量淘汰; 损坏的文件会被删除后由服务端重新下发.
 */
final class AssetDiskCache {
    private final Path dir;

    AssetDiskCache(Path dir) {
        this.dir = dir;
    }

    boolean has(String hash) {
        return valid(hash) && Files.isRegularFile(dir.resolve(hash));
    }

    /** 读取本地缓存; 缺失、损坏或超限时返回 null, 损坏的文件会被删除. */
    byte[] load(String hash) {
        if (!valid(hash)) return null;
        Path file = dir.resolve(hash);
        if (!Files.isRegularFile(file)) return null;
        try {
            long size = Files.size(file);
            if (size <= 0L || size > Transfer.MAX_FILE) throw new IOException("Invalid size");
            byte[] bytes = Files.readAllBytes(file);
            if (!hash.equals(hex(bytes))) {
                Files.deleteIfExists(file);
                return null;
            }
            return bytes;
        } catch (IOException | RuntimeException e) {
            discard(hash);
            return null;
        }
    }

    /** 保存一张校验过的图片到永久缓存. 文件名必须等于内容 SHA-256, 写入失败不影响本次显示. */
    void store(String hash, byte[] bytes) {
        if (!valid(hash) || bytes == null || bytes.length == 0 || bytes.length > Transfer.MAX_FILE) return;
        if (!hash.equals(hex(bytes))) return;
        try {
            Files.createDirectories(dir);
            Path tmp = Files.createTempFile(dir, hash, ".tmp");
            try {
                Files.write(tmp, bytes);
                try {
                    Files.move(tmp, dir.resolve(hash), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(tmp, dir.resolve(hash), StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(tmp);
            }
        } catch (IOException | RuntimeException ignored) {
            // 本地缓存不可用时仍继续使用内存纹理
        }
    }

    void discard(String hash) {
        if (!valid(hash)) return;
        try {
            Files.deleteIfExists(dir.resolve(hash));
        } catch (IOException | RuntimeException ignored) {
        }
    }

    private static boolean valid(String hash) {
        return hash != null && hash.matches("[a-f0-9]{64}");
    }

    static String hex(byte[] bytes) {
        try {
            StringBuilder out = new StringBuilder(64);
            for (byte b : MessageDigest.getInstance("SHA-256").digest(bytes))
                out.append(String.format(Locale.ROOT, "%02x", b & 255));
            return out.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }
}
