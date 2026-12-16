package com.hytmc.mod.ess.player.nametag;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.util.ResourceLocation;

import java.awt.image.BufferedImage;
import java.util.*;
import java.util.concurrent.*;

public final class PlateTextures {
    private static final Minecraft MC = Minecraft.getMinecraft();
    private static final Map<String, PlateTextures> CACHE = new LinkedHashMap<>(32, .75f, true);
    private static final Set<String> QUEUE = new LinkedHashSet<>();
    private static final Map<String, Integer> ATTEMPTS = new HashMap<>();
    private static final Executor DECODER =
            Executors.newSingleThreadExecutor(
                    r -> {
                        Thread t = new Thread(r, "ess-nameplate");
                        t.setDaemon(true);
                        return t;
                    });
    private static Transfer active;
    private static int pixels;
    private static boolean decoding;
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
        if ((active == null || !active.hash.equals(hash))
                && QUEUE.size() < 128
                && ATTEMPTS.getOrDefault(hash, 0) < 3
                && hash.matches("[a-f0-9]{64}")) QUEUE.add(hash);
        return null;
    }

    static void requestNext() {
        if (decoding) return;
        if (active != null && System.nanoTime() - active.started > 5000000000L) active = null;
        if (active != null || QUEUE.isEmpty()) return;
        String hash = QUEUE.iterator().next();
        QUEUE.remove(hash);
        active = new Transfer(hash);
        ATTEMPTS.merge(hash, 1, Integer::sum);
        TagChannel.send(TagChannel.ASSET, hash);
    }

    static void chunk(byte[] packet) {
        if (active == null || decoding) return;
        Transfer request = active;
        byte[] image;
        try {
            image = request.accept(packet);
        } catch (IllegalArgumentException ex) {
            active = null;
            return;
        }
        if (image == null) return;
        decoding = true;
        CompletableFuture.supplyAsync(
                        () -> {
                            try {
                                return PlateImage.read(image);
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
                                            if (request != active) return;
                                            active = null;
                                            if (err != null) {
                                                ATTEMPTS.put(request.hash, 3);
                                                return;
                                            }
                                            while (!CACHE.isEmpty()
                                                    && (pixels + decoded.pixels > 8388608
                                                            || CACHE.size() >= 64)) {
                                                PlateTextures old =
                                                        CACHE.remove(
                                                                CACHE.keySet().iterator().next());
                                                pixels -= old.data.pixels;
                                                MC.getTextureManager().deleteTexture(old.location);
                                            }
                                            CACHE.put(
                                                    request.hash,
                                                    new PlateTextures(request.hash, decoded));
                                            pixels += decoded.pixels;
                                            ATTEMPTS.remove(request.hash);
                                        }));
    }

    static void clear() {
        active = null;
        QUEUE.clear();
        ATTEMPTS.clear();
        for (PlateTextures t : CACHE.values()) MC.getTextureManager().deleteTexture(t.location);
        CACHE.clear();
        pixels = 0;
    }
}
