package cn.yanyuting.clientmod.player.nametag;

import cn.yanyuting.clientmod.player.animation.JointPlayer;
import com.hytmc.mod.ess.player.info.RenderPlayerHeadArmourTip;
import cn.yanyuting.clientmod.text.Glyphs;
import com.netease.mc.pcmod.libs.proxy.ModProxy;
import com.netease.mc.pcmod.libs.util.Compat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.entity.Entity;
import net.minecraft.scoreboard.ScorePlayerTeam;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.client.MinecraftForgeClient;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.fml.common.event.*;
import net.minecraftforge.fml.common.eventhandler.*;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.ReflectionHelper;

import org.lwjgl.opengl.GL11;

import java.io.*;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Properties;

public final class Nameplates extends ModProxy {
    private static final Field ENTITY = ReflectionHelper.findField(RenderLivingEvent.class, "entity");
    private static final Field RENDERER = ReflectionHelper.findField(RenderLivingEvent.class, "renderer");
    private static final Field X = ReflectionHelper.findField(RenderLivingEvent.class, "x");
    private static final Field Y = ReflectionHelper.findField(RenderLivingEvent.class, "y");
    private static final Field Z = ReflectionHelper.findField(RenderLivingEvent.class, "z");
    private static final Field RIDER = Compat.isNewApi() ? null :
            ReflectionHelper.findField(Entity.class, new String[]{"riddenByEntity", "field_70153_n"});
    private static boolean enabled, equipment, showSelf, hideBehindWalls;
    private static final PlateDepth terrain = new PlateDepth();
    private static final List<Pending> pending = new ArrayList<>();
    private static boolean collecting, waitForRenderLast;
    private static int deferred, rendered;

    // 同连接切世界可能从不出现 world == null 的绘制帧. 不复用上一场的深度附件或待绘制实体.
    static void resetScene() {
        collecting = waitForRenderLast = false;
        pending.clear();
        terrain.clear();
        deferred = rendered = 0;
    }

    static String renderStatus() {
        return "deferred=" + deferred + " rendered=" + rendered + " immediate=" + waitForRenderLast
                + " gui=" + Minecraft.isGuiEnabled();
    }

    @Override
    public void onFMLPreInit(FMLPreInitializationEvent event) {
        super.onFMLPreInit(event);
        Path clientRoot = configDir.toPath().toAbsolutePath();
        Path parent = clientRoot.getParent();
        PlateTextures.setCacheDir((parent == null ? clientRoot : parent).resolve("YanYuTing").resolve("assets"));
        // 只在新配置不存在时导入旧版设置, 旧文件原样保留.
        for (String suffix : new String[]{"-appearance.cfg", "-emoji.properties"}) {
            Path old = clientRoot.resolve("hytMod" + suffix);
            Path next = clientRoot.resolve("yytMod" + suffix);
            try {
                if (Files.notExists(next) && Files.isRegularFile(old)) Files.copy(old, next);
            } catch (IOException ex) {
                event.getModLog().warn("Cannot import " + old.getFileName(), ex);
            }
        }
        Configuration cfg = new Configuration(clientRoot.resolve("yytMod-appearance.cfg").toFile());
        cfg.load();
        JointPlayer.enabled = cfg.getBoolean("jointSneak", "appearance", true, "启用第三人称下蹲动作");
        JointPlayer.disableMoreBends =
                cfg.getBoolean("disableMoreBends", "appearance", true, "使用普通下蹲，关闭额外屈膝和弯肘");
        enabled = cfg.getBoolean("nameplates", "appearance", true, "接收自定义名牌");
        boolean serverUi = cfg.getBoolean("serverUi", "appearance", true, "接收服务端菜单和 HUD");
        equipment = cfg.getBoolean("equipment", "appearance", true, "头顶盔甲和手持剑图标");
        showSelf = cfg.getBoolean("showSelf", "appearance", true, "第三人称显示自己的自定义名牌");
        hideBehindWalls = cfg.getBoolean("hideBehindWalls", "appearance", false, "遮挡时隐藏自定义名牌");
        if (cfg.hasChanged()) cfg.save();
        Path aliases = clientRoot.resolve("yytMod-emoji.properties");
        try {
            if (!Files.exists(aliases))
                Files.write(
                        aliases,
                        "# UTF-8  每行一个额外触发词，编号 1-24\n# [笑]=1\n".getBytes(StandardCharsets.UTF_8));
            Properties props = new Properties();
            try (Reader reader = Files.newBufferedReader(aliases, StandardCharsets.UTF_8)) {
                props.load(reader);
            }
            Glyphs.configure(props);
        } catch (IOException | IllegalArgumentException ex) {
            event.getModLog().warn("Invalid yytMod emoji aliases", ex);
        }
        if (enabled || serverUi) MinecraftForge.EVENT_BUS.register(new TagChannel(enabled, serverUi));
        if (enabled || equipment) MinecraftForge.EVENT_BUS.register(this);
    }

    public static void beginEntities() {
        if ((!enabled && !equipment) || MinecraftForgeClient.getRenderPass() != 0) return;
        collecting = false;
        pending.clear();
        Minecraft mc = Minecraft.getMinecraft();
        if (waitForRenderLast || mc.world == null || mc.player == null || !OpenGlHelper.isFramebufferEnabled()) return;
        if (mc.world.playerEntities.size() <= 1
                && !(enabled && showSelf && mc.gameSettings.thirdPersonView != 0
                        && TagChannel.TAGS.containsKey(mc.player.getName()))) return;
        collecting = terrain.capture(mc.getFramebuffer());
    }

    // Queue the call before Specials.Pre so cancellation and vanilla visibility run exactly once.
    public static boolean defer(Object renderer, Object entity, double x, double y, double z) {
        if (!collecting || !(renderer instanceof RenderPlayer)
                || !(entity instanceof AbstractClientPlayer) || MinecraftForgeClient.getRenderPass() != 0)
            return false;
        AbstractClientPlayer player = (AbstractClientPlayer) entity;
        if (player.world != Minecraft.getMinecraft().world) return false;
        pending.add(new Pending((RenderPlayer) renderer, player, x, y, z));
        deferred++;
        return true;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void drawPending(RenderWorldLastEvent event) {
        collecting = false;
        waitForRenderLast = false;
        if (pending.isEmpty()) return;
        Minecraft mc = Minecraft.getMinecraft();
        boolean lighting = GL11.glIsEnabled(GL11.GL_LIGHTING);
        try {
            if (mc.world == null || mc.player == null) return;
            pending.sort(Comparator.comparingDouble((Pending p) -> p.distanceSq).reversed());
            terrain.draw(mc.getFramebuffer(), () -> {
                for (Pending name : pending)
                    if (name.player.world == mc.world)
                        name.renderer.renderName(name.player, name.x, name.y, name.z);
            });
        } finally {
            pending.clear();
            if (lighting) GlStateManager.enableLighting();
            else GlStateManager.disableLighting();
        }
    }

    @SubscribeEvent
    public void endFrame(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        collecting = false;
        // 若这一帧没有收到 RenderWorldLast, 下一帧先走原版调用位置, 不再逐帧吞掉整批名字.
        if (!pending.isEmpty()) waitForRenderLast = true;
        pending.clear();
        if (Minecraft.getMinecraft().world == null) terrain.clear();
    }

    private static final class Pending {
        final RenderPlayer renderer;
        final AbstractClientPlayer player;
        final double x, y, z, distanceSq;

        Pending(RenderPlayer renderer, AbstractClientPlayer player, double x, double y, double z) {
            this.renderer = renderer;
            this.player = player;
            this.x = x;
            this.y = y;
            this.z = z;
            distanceSq = x * x + y * y + z * z;
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void self(RenderLivingEvent.Specials.Pre<?> e) throws IllegalAccessException {
        Minecraft mc = Minecraft.getMinecraft();
        if (!enabled
                || !showSelf
                || mc.player == null
                || mc.gameSettings.thirdPersonView == 0
                || mc.getRenderViewEntity() != mc.player
                || ENTITY.get(e) != mc.player
                || !(RENDERER.get(e) instanceof RenderPlayer)
                || !Minecraft.isGuiEnabled()
                || mc.player.isInvisible()
                || mc.player.isSpectator()
                || (RIDER == null ? mc.player.isBeingRidden() : RIDER.get(mc.player) != null)) return;
        Tag tag = TagChannel.TAGS.get(mc.player.getName());
        if (tag != null && tag.display != null) {
            e.setCanceled(true);
            render(mc.player, X.getDouble(e), Y.getDouble(e), Z.getDouble(e), mc.player.getName(), 0);
        }
    }

    /** Hook after Forge/vanilla have checked canRenderName, team visibility and sneak range. */
    public static boolean render(
            Object entity, double x, double y, double z, String vanilla, double distanceSq) {
        if (!enabled && !equipment) return false;
        AbstractClientPlayer p = (AbstractClientPlayer) entity;
        if (Compat.isNewApi() && p.getTags().contains("cancelRenderName")) return true;
        rendered++;
        Minecraft mc = Minecraft.getMinecraft();
        Tag tag = enabled ? TagChannel.tag(p) : null;
        Tag.Display display = tag == null ? null : tag.display;
        String who = p.getName();
        boolean replace = display != null || tag != null && tag.below != null;
        boolean sneak = p.isSneaking();
        double top =
                y + p.height + .5 - (sneak ? .25 : 0) + (display == null ? 0 : display.offsetNameY);
        double line = mc.fontRenderer.FONT_HEIGHT * .02875;
        if (tag != null && tag.below != null) {
            if (distanceSq <= 48 * 48) line(Tag.fill(tag.below, who), x, top, z, sneak);
            top += line;
        }
        if (display != null) {
            String team =
                    p.getTeam() instanceof ScorePlayerTeam
                            ? ((ScorePlayerTeam) p.getTeam()).getPrefix()
                            : "";
            String text = Tag.fill(team + display.prefix + display.label(who), who);
            billboard(x, top, z, display.fontScale, () -> draw(display, text, sneak));
            top += line * display.fontScale;
        } else {
            if (replace && distanceSq <= 48 * 48) line(vanilla, x, top, z, sneak);
            if (!replace
                    && distanceSq < 100
                    && p.getWorldScoreboard().getObjectiveInDisplaySlot(2) != null) top += line;
            top += line;
        }
        if (tag != null && distanceSq <= 48 * 48)
            for (String text : tag.above) {
                line(Tag.fill(text, who), x, top, z, sneak);
                top += line;
            }
        if (equipment && !p.isSpectator() && !p.isInvisibleToPlayer(mc.player))
            billboard(
                    x,
                    top + .02875,
                    z,
                    1.15f,
                    () -> {
                        GlStateManager.color(1, 1, 1, sneak ? .5f : 1);
                        RenderPlayerHeadArmourTip.draw(p);
                    });
        return replace;
    }

    private static void line(String text, double x, double y, double z, boolean sneak) {
        Minecraft mc = Minecraft.getMinecraft();
        if (!Compat.isNewApi()) {
            billboard(x, y, z, 1, () -> {
                int half = mc.fontRenderer.getStringWidth(text) / 2;
                if (!sneak && !hideBehindWalls) GlStateManager.disableDepth();
                Gui.drawRect(-half - 1, -1, half + 1, 8, 0x40000000);
                GlStateManager.enableBlend();
                if (!sneak && !hideBehindWalls) {
                    mc.fontRenderer.drawString(text, -half, 0, 0x20FFFFFF);
                    GlStateManager.enableDepth();
                }
                mc.fontRenderer.drawString(text, -half, 0, sneak ? 0x20FFFFFF : 0xFFFFFFFF);
            });
            return;
        }
        RenderManager r = mc.getRenderManager();
        EntityRenderer.drawNameplate(
                mc.fontRenderer,
                text,
                (float) x,
                (float) y,
                (float) z,
                0,
                r.playerViewY,
                r.playerViewX,
                mc.gameSettings.thirdPersonView == 2,
                sneak || hideBehindWalls);
    }

    private static void draw(Tag.Display display, String text, boolean sneak) {
        ResourceLocation texture = PlateTextures.resolve(display.url);
        if (texture != null) {
            Minecraft.getMinecraft().getTextureManager().bindTexture(texture);
            GlStateManager.color(1, 1, 1, sneak ? .5f : 1);
            GlStateManager.pushMatrix();
            GlStateManager.translate(.2f, -9.5f, 0);
            Gui.drawModalRectWithCustomSizedTexture(-56, 0, 0, 0, 112, 27, 112, 27);
            GlStateManager.popMatrix();
        }
        if (!sneak && !hideBehindWalls) {
            GlStateManager.disableDepth();
            PlateFonts.draw(display.font, text, 0x20FFFFFF);
            GlStateManager.enableDepth();
        }
        PlateFonts.draw(display.font, text, sneak ? 0x20FFFFFF : 0xFFFFFFFF);
    }

    private static void billboard(double x, double y, double z, float scale, Runnable draw) {
        Minecraft mc = Minecraft.getMinecraft();
        RenderManager r = mc.getRenderManager();
        GlStateManager.pushMatrix();
        try {
            GlStateManager.translate(x, y, z);
            GlStateManager.rotate(-r.playerViewY, 0, 1, 0);
            GlStateManager.rotate(
                    (mc.gameSettings.thirdPersonView == 2 ? -1 : 1) * r.playerViewX, 1, 0, 0);
            GlStateManager.scale(-.025f * scale, -.025f * scale, .025f * scale);
            GlStateManager.disableLighting();
            GlStateManager.depthMask(false);
            GlStateManager.enableBlend();
            GlStateManager.tryBlendFuncSeparate(
                    GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);
            draw.run();
        } finally {
            GlStateManager.enableDepth();
            GlStateManager.depthMask(true);
            GlStateManager.enableLighting();
            GlStateManager.disableBlend();
            GlStateManager.color(1, 1, 1, 1);
            GlStateManager.popMatrix();
        }
    }
}
