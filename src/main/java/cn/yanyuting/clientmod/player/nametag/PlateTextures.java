package cn.yanyuting.clientmod.player.nametag;

import cn.yanyuting.clientmod.AssetProtocol;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.util.ResourceLocation;

import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;

/**
 * 服务端下发的 fakegerm:&lt;sha256&gt; 图片. 永久缓存位于客户端目录 YanYuTing/assets.
 * 服务器先列出界面需要的资源, 客户端只上报缺少的, 服务端只补发缺少的文件;
 * 本地已有的资源直接读缓存, 不占服务端流量. 所有文件先做 SHA-256 校验再解码进内存供名牌和界面绘制.
 */
public final class PlateTextures {
    private static final Minecraft MC = Minecraft.getMinecraft();
    // 六张悬停 GIF 连同全屏背景约 3500 万帧像素, 不能在等待预载完成时互相淘汰.
    private static final int CACHE_PIXELS = 40 * 1024 * 1024;
    private static final Map<String, PlateTextures> CACHE = new LinkedHashMap<>(32, .75f, true);
    private static final Set<String> QUEUE = new LinkedHashSet<>();
    // 已通过 NEED 列表上报给服务端、等待对方推送的缺失资源.
    private static final Set<String> EXPECTED = new LinkedHashSet<>();
    private static final Map<String, Transfer> INCOMING = new HashMap<>();
    private static final Map<String, Integer> ATTEMPTS = new HashMap<>();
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
    private static final Set<String> DECODING = new HashSet<>();
    private static int generation;
    private final PlateImage data;
    private final DynamicTexture texture;
    private final ResourceLocation location;
    private int frame = 0;

    private PlateTextures(String hash, PlateImage data) {
        this.data = data;
        texture = new DynamicTexture(data.frames.get(0));
        location = new ResourceLocation("yytmod", "dynamic/plate/" + hash);
        MC.getTextureManager().loadTexture(location, texture);
    }

    private ResourceLocation current(long time) {
        int now = data.index(time);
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

    /** 设置玩家本地的永久资源缓存目录, null 表示只使用内存缓存. */
    public static void setCacheDir(Path dir) {
        disk = dir == null ? null : new AssetDiskCache(dir);
    }

    /** 资源是否已经在内存中可直接绘制. */
    public static boolean loaded(String hash) {
        return CACHE.containsKey(hash);
    }

    /** 内存或本地永久缓存目录里已存在该资源. */
    public static boolean cached(String hash) {
        if (CACHE.containsKey(hash)) return true;
        AssetDiskCache cache = disk;
        return cache != null && cache.has(hash);
    }

    /** 多次下载仍失败, 等待资源的界面不应再为它卡住. */
    public static boolean failed(String hash) {
        return ATTEMPTS.getOrDefault(hash, 0) >= 3;
    }

    /** 处理服务端的 NEED 列表: 本地已有则从永久缓存异步读取, 返回仍然缺少的哈希. */
    public static List<String> missing(Collection<String> hashes) {
        List<String> missing = new ArrayList<>();
        for (String hash : hashes) {
            if (!AssetProtocol.isHash(hash) || DECODING.contains(hash)) continue;
            if (cached(hash)) request(hash);
            else missing.add(hash);
        }
        return missing;
    }

    /** 服务端已通知缺少这些资源, 之后的 fg:asset 分块会按缺失列表主动下发. */
    public static void expect(Collection<String> hashes) {
        for (String hash : hashes)
            if (AssetProtocol.isHash(hash) && !CACHE.containsKey(hash))
                EXPECTED.add(hash);
    }

    /** 预加载一份资源: 已缓存则忽略, 否则排队(先查本地缓存, 再请求服务端). */
    public static void request(String hash) {
        if (!AssetProtocol.isHash(hash)) return;
        if (CACHE.containsKey(hash) || EXPECTED.contains(hash) || DECODING.contains(hash)) return;
        if (active != null && active.hash.equals(hash)) return;
        if (QUEUE.size() < 128 && ATTEMPTS.getOrDefault(hash, 0) < 3) QUEUE.add(hash);
    }

    public static ResourceLocation resolve(String path) {
        return resolve(path, Minecraft.getSystemTime());
    }

    /** 按给定播放时间取帧, 悬停时从进入该按钮的时刻开始计时. */
    public static ResourceLocation resolve(String path, long time) {
        if (path.isEmpty()) return null;
        if (!path.startsWith(AssetProtocol.HASH_PREFIX)) {
            if (!path.endsWith(".png") || path.contains("..") || path.startsWith("/")) return null;
            // 已发布的菜单可能直接引用旧版内置表情. 其他旧资源域 (包括装备) 不迁移.
            if (path.startsWith("ess:textures/emoji/")) path = path.substring(4);
            if (path.startsWith("textures/emoji/")) return new ResourceLocation("yytmod", path);
            return path.contains(":") ? new ResourceLocation(path) : new ResourceLocation("ess", path);
        }
        String hash = path.substring(AssetProtocol.HASH_PREFIX.length());
        PlateTextures texture = CACHE.get(hash);
        if (texture != null) return texture.current(time);
        request(hash);
        return null;
    }

    static void requestNext() {
        if (!DECODING.isEmpty()) return;
        if (active != null && System.nanoTime() - active.started > 5000000000L) active = null;
        if (active != null) return;
        while (!QUEUE.isEmpty()) {
            String hash = QUEUE.iterator().next();
            QUEUE.remove(hash);
            if (CACHE.containsKey(hash) || EXPECTED.contains(hash) || failed(hash)) continue;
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
        DECODING.add(hash);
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
                                            if (gen != generation) return;
                                            DECODING.remove(hash);
                                            if (decoded == null) {
                                                request(hash);
                                                return;
                                            }
                                            put(hash, decoded);
                                            // 已经在磁盘上的多张菜单贴图不必每张再等 5 tick.
                                            requestNext();
                                        }));
        return true;
    }

    /** 接收 fg:asset 分块: 既有我方哈希请求的回复, 也有服务端按缺失列表主动补发的文件. */
    static void chunk(byte[] packet) {
        if (packet == null || packet.length <= 72 || packet.length > 24072) return;
        String hash = new String(packet, 0, 64, StandardCharsets.US_ASCII);
        Transfer transfer;
        if (active != null && active.hash.equals(hash)) {
            transfer = active;
        } else if (EXPECTED.contains(hash)) {
            transfer = INCOMING.get(hash);
            if (transfer == null) {
                transfer = new Transfer(hash);
                INCOMING.put(hash, transfer);
            }
        } else return;
        byte[] image;
        try {
            image = transfer.accept(packet);
        } catch (IllegalArgumentException ex) {
            if (transfer == active) active = null;
            else INCOMING.remove(hash);
            return;
        }
        if (image == null) return;
        if (transfer == active) active = null;
        else INCOMING.remove(hash);
        EXPECTED.remove(hash);
        decode(hash, image);
    }

    private static void decode(final String hash, final byte[] bytes) {
        final int gen = generation;
        if (!DECODING.add(hash)) return;
        CompletableFuture.supplyAsync(
                        () -> {
                            try {
                                PlateImage decoded = PlateImage.read(bytes);
                                AssetDiskCache cache = disk;
                                if (cache != null) cache.store(hash, bytes);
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
                                            if (gen != generation) return;
                                            DECODING.remove(hash);
                                            if (err != null) {
                                                ATTEMPTS.put(hash, 3);
                                                return;
                                            }
                                            put(hash, decoded);
                                        }));
    }

    private static void put(String hash, PlateImage decoded) {
        if (CACHE.containsKey(hash)) return;
        while (!CACHE.isEmpty()
                && (pixels + decoded.pixels > CACHE_PIXELS || CACHE.size() >= 64)) {
            PlateTextures old = CACHE.remove(CACHE.keySet().iterator().next());
            pixels -= old.data.pixels;
            MC.getTextureManager().deleteTexture(old.location);
        }
        CACHE.put(hash, new PlateTextures(hash, decoded));
        pixels += decoded.pixels;
        ATTEMPTS.remove(hash);
        QUEUE.remove(hash);
        EXPECTED.remove(hash);
    }

    static void clear() {
        generation++;
        active = null;
        QUEUE.clear();
        DECODING.clear();
        EXPECTED.clear();
        INCOMING.clear();
        ATTEMPTS.clear();
        for (PlateTextures t : CACHE.values()) MC.getTextureManager().deleteTexture(t.location);
        CACHE.clear();
        pixels = 0;
    }
}
