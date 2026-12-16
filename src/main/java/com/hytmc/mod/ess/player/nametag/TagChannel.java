package com.hytmc.mod.ess.player.nametag;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.network.PacketBuffer;
import net.minecraft.network.play.client.CPacketCustomPayload;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.common.network.FMLNetworkEvent;
import net.minecraftforge.fml.common.network.NetworkRegistry;

import java.nio.charset.StandardCharsets;
import java.util.*;

public final class TagChannel {
    static final String UPDATE = "germplugin-netease", ASSET = "fg:asset";
    static final Map<String, Tag> TAGS = new HashMap<>();
    private WorldClient world;
    private int ticks;
    private boolean ready;
    private final Minecraft mc = Minecraft.getMinecraft();

    TagChannel() {
        NetworkRegistry.INSTANCE.newEventDrivenChannel(UPDATE).register(this);
        NetworkRegistry.INSTANCE.newEventDrivenChannel(ASSET).register(this);
    }

    @SubscribeEvent
    public void packet(FMLNetworkEvent.ClientCustomPacketEvent event) {
        String channel = event.getPacket().channel();
        ByteBuf payload = event.getPacket().payload();
        if (payload.readableBytes() > 32767 || payload.readableBytes() < 4) return;
        byte[] data = new byte[payload.readableBytes()];
        payload.getBytes(payload.readerIndex(), data);
        mc.addScheduledTask(
                () -> {
                    if (mc.getConnection() == null
                            || mc.getConnection().getNetworkManager() != event.getManager()) return;
                    if (ASSET.equals(channel)) {
                        if (data.length == 5
                                && "ready".equals(new String(data, StandardCharsets.US_ASCII)))
                            ready = true;
                        else PlateTextures.chunk(data);
                        return;
                    }
                    PacketBuffer in = new PacketBuffer(Unpooled.wrappedBuffer(data));
                    try {
                        int op = in.readInt();
                        if (op != 78 && op != 710) return;
                        String name = in.readString(64);
                        int type = in.readInt();
                        if (type < 3 || type > 5 || name.isEmpty()) return;
                        String value = op == 78 ? in.readString(8192) : null;
                        if (in.isReadable() || (TAGS.size() >= 2048 && !TAGS.containsKey(name)))
                            return;
                        Tag tag = TAGS.getOrDefault(name, new Tag());
                        tag.set(type, value);
                        if (tag.empty()) TAGS.remove(name);
                        else TAGS.put(name, tag);
                    } catch (RuntimeException ignored) {
                        /* Never disconnect on an unrelated or malformed message. */
                    } finally {
                        in.release();
                    }
                });
    }

    @SubscribeEvent
    public void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (mc.world != world) {
            world = mc.world;
            ticks = 0;
            ready = false;
            TAGS.clear();
            PlateTextures.clear();
            PlateFonts.clear();
        }
        if (world == null || mc.getConnection() == null || mc.player == null) return;
        ticks++;
        // Vanilla servers may not advertise Forge channels. Explicitly subscribe before asking for
        // the table.
        if (ticks == 5 || (!ready && ticks == 30)) {
            if (ticks == 5) send("REGISTER", UPDATE + "\0" + ASSET);
            send(ASSET, "hello");
        }
        if (ticks % 5 == 0) PlateTextures.requestNext();
    }

    static void send(String channel, String data) {
        Minecraft.getMinecraft()
                .getConnection()
                .sendPacket(
                        new CPacketCustomPayload(
                                channel,
                                new PacketBuffer(
                                        Unpooled.wrappedBuffer(
                                                data.getBytes(StandardCharsets.US_ASCII)))));
    }
}
