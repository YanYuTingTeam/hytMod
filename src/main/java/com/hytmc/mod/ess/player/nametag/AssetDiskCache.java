package com.hytmc.mod.ess.player.nametag;

import java.io.File;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * 玩家本地的名牌/界面图片缓存. 按 SHA-256 内容寻址, 同一份图片重启客户端或切换世界后不需要重新下载.
 * 只保存通过摘要校验的原始 PNG/GIF 字节, 总量超过上限时先删除最久未使用的文件.
 */
final class AssetDiskCache {
    private final Path dir;
    private final long limit;

    AssetDiskCache(Path dir, long limit) {
        this.dir = dir;
        this.limit = limit;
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
            if (Files.size(file) > 1048576L || Files.size(file) == 0L) throw new IOException("Invalid size");
            byte[] bytes = Files.readAllBytes(file);
            if (!hash.equals(hex(bytes))) {
                Files.deleteIfExists(file);
                return null;
            }
            Files.setLastModifiedTime(file, FileTime.fromMillis(System.currentTimeMillis()));
            return bytes;
        } catch (IOException | RuntimeException e) {
            discard(hash);
            return null;
        }
    }

    /** 保存一张图片并为目录腾出空间. 写入失败不影响本次显示. */
    void store(String hash, byte[] bytes) {
        if (!valid(hash) || bytes == null || bytes.length == 0 || bytes.length > 1048576L) return;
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
            trim();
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

    private void trim() {
        File[] files = dir.toFile().listFiles();
        if (files == null) return;
        long total = 0;
        List<File> kept = new ArrayList<File>();
        for (File f : files) {
            if (!f.isFile()) continue;
            if (f.getName().endsWith(".tmp")) {
                if (System.currentTimeMillis() - f.lastModified() > 60000L) f.delete();
                continue;
            }
            kept.add(f);
            total += f.length();
        }
        if (total <= limit) return;
        java.util.Collections.sort(
                kept,
                new Comparator<File>() {
                    public int compare(File a, File b) {
                        return Long.compare(a.lastModified(), b.lastModified());
                    }
                });
        for (File f : kept) {
            if (total <= limit) break;
            long length = f.length();
            if (f.delete()) total -= length;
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
