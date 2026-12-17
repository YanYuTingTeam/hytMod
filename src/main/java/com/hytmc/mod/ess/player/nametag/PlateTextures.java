package com.hytmc.mod.ess.player.nametag;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.util.ResourceLocation;

import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;

/**
 * 服务端下发的 fakegerm:&lt;sha256&gt; 图片. 先在本地缓存目录查找, 没有再向服务端请求;
 * 全部经过 SHA-256 校验, 解码完成后才进入内存缓存供名牌和界面绘制.
 */
public final class PlateTextures {
    private static final Minecraft MC = Minecraft.getMinecraft();
    private static final Map<String, PlateTextures> CACHE = new LinkedHashMap<>(32, .75f, true);
    private static final Set<String> QUEUE = new LinkedHashSet<>();
    private static final Map<String, Integer> ATTEMPTS = new HashMap<>();
    private static final long DISK_LIMIT = 64L * 1024 * 1024;
    private static final Executor DECODER =
            Executors.newSingleThreadExecutor(
                    r -> {
                        Thread t = new Thread(r, "ess-nameplate");
                        t.setDaemon(true);
                        return t;
                    });
    private static AssetDiskCache disk;
    private static Transfer active;
    private static int pixels;
    private static boolean decoding;
    private static int generation;
    private final PlateImage data;
    private final DynamicTexture texture;
    private final ResourceLocation location;
    private int frame = 0;

    private PlateTextures(String hash, PlateImage data) {
        this.data = data;
        texture = new DynamicTexture(data.frames.get(0));
        location = new ResourceLocation("ess", "dynamic/plate/" + hash);
        MC.getTextureManager().loadTexture(location, texture);
    }

    private ResourceLocation current() {
        int now = data.index(Minecraft.getSystemTime());
        if (now != frame) {
            BufferedImage image = data.frames.get(now);
            image.getRGB(
                    0,
                    0,
                    image.getWidth(),
                    image.getHeight(),
                    texture.getTextureData(),
                    0,
                    image.getWidth());
            texture.updateDynamicTexture();
            frame = now;
        }
        return location;
    }

    /** 设置玩家本地的资源缓存目录, null 表示只使用内存缓存. */
    public static void setCacheDir(Path dir) {
        disk = dir == null ? null : new AssetDiskCache(dir, DISK_LIMIT);
    }

    /** 资源是否已经在内存中可直接绘制. */
    public static boolean loaded(String hash) {
        return CACHE.containsKey(hash);
    }

    /** 多次下载仍失败, 等待资源的界面不应再为它卡住. */
    public static boolean failed(String hash) {
        return ATTEMPTS.getOrDefault(hash, 0) >= 3;
    }

    /** 预加载一份资源: 已缓存则忽略, 否则排队(先查本地缓存, 再请求服务端). */
    public static void request(String hash) {
        if (hash == null || !hash.matches("[a-f0-9]{64}")) return;
        if (CACHE.containsKey(hash)) return;
        if (active != null && active.hash.equals(hash)) return;
        if (QUEUE.size() < 128 && ATTEMPTS.getOrDefault(hash, 0) < 3) QUEUE.add(hash);
    }

    public static ResourceLocation resolve(String path) {
        if (path.isEmpty()) return null;
        if (!path.startsWith("fakegerm:")) {
            if (!path.endsWith(".png") || path.contains("..") || path.startsWith("/")) return null;
            return path.contains(":")
                    ? new ResourceLocation(path)
                    : new ResourceLocation("ess", path);
        }
        String hash = path.substring(9);
        PlateTextures texture = CACHE.get(hash);
        if (texture != null) return texture.current();
        request(hash);
        return null;
    }

    static void requestNext() {
        if (decoding) return;
        if (active != null && System.nanoTime() - active.started > 5000000000L) active = null;
        if (active != null) return;
        while (!QUEUE.isEmpty()) {
            String hash = QUEUE.iterator().next();
            QUEUE.remove(hash);
            if (CACHE.containsKey(hash)) continue;
            if (loadDisk(hash)) return;
            active = new Transfer(hash);
            ATTEMPTS.merge(hash, 1, Integer::sum);
            TagChannel.send(TagChannel.ASSET, hash);
            return;
        }
    }

    /** 本地命中时从磁盘解码, 不占用服务端流量; 文件损坏会被删除并回退到网络请求. */
    private static boolean loadDisk(final String hash) {
        final AssetDiskCache cache = disk;
        if (cache == null || !cache.has(hash)) return false;
        final int gen = generation;
        decoding = true;
        CompletableFuture.supplyAsync(
                        () -> {
                            byte[] bytes = cache.load(hash);
                            if (bytes == null) return null;
                            try {
                                return PlateImage.read(bytes);
                            } catch (Exception e) {
                                cache.discard(hash);
                                return null;
                            }
                        },
                        DECODER)
                .whenComplete(
                        (decoded, err) ->
                                MC.addScheduledTask(
                                        () -> {
                                            decoding = false;
                                            if (gen != generation) return;
                                            if (decoded == null) {
                                                request(hash);
                                                return;
                                            }
                                            put(hash, decoded);
                                        }));
        return true;
    }

    static void chunk(byte[] packet) {
        if (active == null || decoding) return;
        final Transfer request = active;
        byte[] image;
        try {
            image = request.accept(packet);
        } catch (IllegalArgumentException ex) {
            active = null;
            return;
        }
        if (image == null) return;
        decoding = true;
        final int gen = generation;
        final byte[] bytes = image;
        CompletableFuture.supplyAsync(
                        () -> {
                            try {
                                PlateImage decoded = PlateImage.read(bytes);
                                AssetDiskCache cache = disk;
                                if (cache != null) cache.store(request.hash, bytes);
                                return decoded;
                            } catch (Exception e) {
                                throw new CompletionException(e);
                            }
                        },
                        DECODER)
                .whenComplete(
                        (decoded, err) ->
                                MC.addScheduledTask(
                                        () -> {
                                            decoding = false;
                                            if (request != active || gen != generation) return;
                                            active = null;
                                            if (err != null) {
                                                ATTEMPTS.put(request.hash, 3);
                                                return;
                                            }
                                            put(request.hash, decoded);
                                        }));
    }

    private static void put(String hash, PlateImage decoded) {
        while (!CACHE.isEmpty()
                && (pixels + decoded.pixels > 8388608 || CACHE.size() >= 64)) {
            PlateTextures old = CACHE.remove(CACHE.keySet().iterator().next());
            pixels -= old.data.pixels;
            MC.getTextureManager().deleteTexture(old.location);
        }
        CACHE.put(hash, new PlateTextures(hash, decoded));
        pixels += decoded.pixels;
        ATTEMPTS.remove(hash);
        QUEUE.remove(hash);
    }

    static void clear() {
        generation++;
        active = null;
        QUEUE.clear();
        ATTEMPTS.clear();
        for (PlateTextures t : CACHE.values()) MC.getTextureManager().deleteTexture(t.location);
        CACHE.clear();
        pixels = 0;
    }
}
