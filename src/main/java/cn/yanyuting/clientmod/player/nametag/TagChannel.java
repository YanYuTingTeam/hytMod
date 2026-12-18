package cn.yanyuting.clientmod.player.nametag;

import cn.yanyuting.clientmod.AssetProtocol;
import cn.yanyuting.clientmod.gui.ServerUi;
import com.netease.mc.pcmod.libs.log.Logger;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.network.PacketBuffer;
import net.minecraft.network.NetworkManager;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.common.network.FMLNetworkEvent;
import net.minecraftforge.fml.common.network.NetworkRegistry;
import net.minecraftforge.fml.common.network.internal.FMLProxyPacket;
import net.minecraftforge.fml.relauncher.ReflectionHelper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;

public final class TagChannel {
    static final String UPDATE = "germplugin-netease", ASSET = "fg:asset";
    static final Map<String, Tag> TAGS = new HashMap<>();

    /** 玩家名牌按实体名字索引, 假人 NPC 的名牌按实体 UUID 字符串索引. */
    static Tag tag(AbstractClientPlayer player) {
        Tag tag = TAGS.get(player.getName());
        return tag != null ? tag : TAGS.get(player.getUniqueID().toString());
    }
    private final TagSync sync = new TagSync();
    private WorldClient world;
    private NetworkManager connection;
    private int ticks;
    private final boolean tags;
    private final ServerUi ui;
    private final Minecraft mc = Minecraft.getMinecraft();

    TagChannel(boolean tags, boolean serverUi) {
        this.tags = tags;
        ui = serverUi ? new ServerUi() : null;
        if (tags) NetworkRegistry.INSTANCE.newEventDrivenChannel(UPDATE).register(this);
        NetworkRegistry.INSTANCE.newEventDrivenChannel(ASSET).register(this);
        if (ui != null) {
            NetworkRegistry.INSTANCE.newEventDrivenChannel(ServerUi.CHANNEL).register(this);
            MinecraftForge.EVENT_BUS.register(ui);
        }
    }

    @SubscribeEvent
    public void packet(FMLNetworkEvent.ClientCustomPacketEvent event) {
        FMLProxyPacket packet = ReflectionHelper.getPrivateValue(
                FMLNetworkEvent.CustomPacketEvent.class, event, "packet");
        NetworkManager manager = ReflectionHelper.getPrivateValue(FMLNetworkEvent.class, event, "manager");
        String channel = packet.channel();
        ByteBuf payload = packet.payload();
        if (payload.readableBytes() > 32767 || payload.readableBytes() < 4) return;
        byte[] data = new byte[payload.readableBytes()];
        payload.getBytes(payload.readerIndex(), data);
        mc.addScheduledTask(
                () -> {
                    if (mc.world == null || mc.getConnection() == null
                            || mc.getConnection().getNetworkManager() != manager) return;
                    // Respawn 和新世界的 78/NEED 可能在同一帧到达, 在写入之前完成旧世界清理.
                    enterWorld(mc.world, manager);
                    if (ASSET.equals(channel)) {
                        if (data.length == 5
                                && "ready".equals(new String(data, StandardCharsets.US_ASCII)))
                            sync.ready();
                        else if (AssetProtocol.isNeed(data)) {
                            // 名牌资源协商: 已缓存(内存或 YanYuTing/assets)则直接读取, 只回报缺少的.
                            if (!tags) return;
                            try {
                                AssetProtocol.Packet need = AssetProtocol.decodeNeed(data);
                                List<String> missing = PlateTextures.missing(need.hashes);
                                PlateTextures.expect(missing);
                                sendPacket(ASSET, AssetProtocol.encodeMissing(need.token, missing));
                            } catch (IOException | RuntimeException ignored) {
                                /* 畸形或无关的协商包直接忽略. */
                            }
                        } else PlateTextures.chunk(data);
                        return;
                    }
                    PacketBuffer in = new PacketBuffer(Unpooled.wrappedBuffer(data));
                    try {
                        int op = in.readInt();
                        if (ServerUi.CHANNEL.equals(channel)) {
                            if (ui != null && world == mc.world) ui.receive(op, in);
                            return;
                        }
                        if (!tags || !UPDATE.equals(channel)) return;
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
                        else {
                            TAGS.put(name, tag);
                            if (op == 78) sync.received();
                        }
                    } catch (RuntimeException ignored) {
                        /* Never disconnect on an unrelated or malformed message. */
                    } finally {
                        in.release();
                    }
                });
    }

    private void enterWorld(WorldClient next, NetworkManager manager) {
        if (world == next && connection == manager) return;
        world = next;
        connection = manager;
        ticks = 0;
        sync.reset();
        if (ui != null) ui.clear();
        TAGS.clear();
        PlateTextures.clear();
        PlateFonts.clear();
        Nameplates.resetScene();
    }

    @SubscribeEvent
    public void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        NetworkManager manager = mc.world == null || mc.getConnection() == null
                ? null : mc.getConnection().getNetworkManager();
        enterWorld(mc.world, manager);
        if (world == null || manager == null || mc.player == null) return;
        ticks++;
        // Vanilla servers may not advertise Forge channels. Explicitly subscribe before asking for
        // the table.
        if (ticks == 5)
            send("REGISTER", (tags ? UPDATE + "\0" : "") + ASSET
                    + (ui == null ? "" : "\0" + ServerUi.CHANNEL));
        if (tags && mc.playerController != null) {
            if (sync.tick(mc.player, mc.playerController.isSpectator())) Nameplates.resetScene();
            if (sync.request()) send(ASSET, "hello");
            if (sync.report())
                Logger.info("[yytMod/Nameplates] {} tags={} players={} {}", sync.status(),
                        TAGS.size(), world.playerEntities.size(), Nameplates.renderStatus());
        }
        if (ui != null && (ticks == 5 || ticks == 30)) ui.hello();
        if (ui != null) ui.tick(ticks);
        if (ticks % 5 == 0) PlateTextures.requestNext();
    }

    static void send(String channel, String data) {
        sendPacket(channel, data.getBytes(StandardCharsets.US_ASCII));
    }

    static void sendPacket(String channel, byte[] payload) {
        if (Minecraft.getMinecraft().getConnection() == null) return;
        PacketBuffer buffer = new PacketBuffer(Unpooled.wrappedBuffer(payload));
        Minecraft.getMinecraft().getConnection().sendPacket(new FMLProxyPacket(buffer, channel).toC17Packet());
    }
}
