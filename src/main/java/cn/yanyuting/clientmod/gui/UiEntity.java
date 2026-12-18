package cn.yanyuting.clientmod.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.gui.inventory.GuiInventory;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.network.PacketBuffer;
import net.minecraft.world.World;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

/** GUI 专用预览. 生物不会加入世界或执行 AI, 玩家直接使用已加载的皮肤和装备. */
final class UiEntity {
    private final int id;
    private final Bounds bounds;
    private final String player;
    private final float yaw;
    private final boolean follow;
    private World world;
    private EntityLivingBase mob;
    private static boolean drawing;

    UiEntity(PacketBuffer in) {
        id = in.readUnsignedByte();
        bounds = bounds(id);
        player = id == 0 ? in.readString(64) : "";
        yaw = in.readFloat();
        follow = in.readBoolean();
        if (!(Math.abs(yaw) <= 360)) throw new IllegalArgumentException("Invalid UI entity");
    }

    // 碰撞箱并非模型边界 (例如蜘蛛腿、女巫帽、马头和恶魂触须). 单位为方块,
    // 第三个数是原点以下的高度. 只允许两个版本共有的这些原版 ID.
    private static Bounds bounds(int id) {
        switch (id) {
            case 0: case 30: case 51: case 120: return new Bounds(1.2f, 2, 0);
            case 50: return new Bounds(1, 1.7f, 0);
            case 52: return new Bounds(2.6f, .92f, 0);
            case 54: case 57: return new Bounds(1.6f, 2.05f, 0);
            case 55: case 62: return new Bounds(.75f, .60f, 0);
            case 56: return new Bounds(6.5f, 9f, 4.5f);
            case 58: return new Bounds(1.2f, 2.9f, 0);
            case 59: return new Bounds(1.85f, .65f, 0);
            case 60: return new Bounds(1.35f, .48f, 0);
            case 61: return new Bounds(1.5f, 1.85f, 0);
            case 65: return new Bounds(1.25f, 1.05f, 0);
            case 66: return new Bounds(1.32f, 2.65f, 0);
            case 67: return new Bounds(.95f, .35f, 0);
            case 68: return new Bounds(2.9f, 1.12f, .08f);
            case 90: return new Bounds(1.65f, 1.08f, 0);
            case 91: return new Bounds(1.7f, 1.5f, 0);
            case 92: return new Bounds(1.7f, 1.65f, 0);
            case 93: return new Bounds(1, 1, 0);
            case 94: return new Bounds(1.24f, 2.4f, 1.5f);
            case 95: return new Bounds(1.6f, 1.05f, 0);
            case 96: return new Bounds(1.75f, 2, 0);
            case 97: return new Bounds(1.55f, 2, 0);
            case 98: return new Bounds(1.7f, .8f, 0);
            case 99: return new Bounds(2, 2.75f, 0);
            case 100: return new Bounds(2.5f, 2.3f, 0);
            case 101: return new Bounds(1, 1.1f, 0);
            default: throw new IllegalArgumentException("Invalid UI entity");
        }
    }

    private static final class Bounds {
        final float width, height, below;

        Bounds(float width, float height, float below) {
            this.width = width;
            this.height = height;
            this.below = below;
        }
    }

    boolean sameAs(UiEntity other) {
        return other != null && id == other.id && player.equals(other.player)
                && yaw == other.yaw && follow == other.follow;
    }

    static boolean drawing() {
        return drawing;
    }

    private EntityLivingBase resolve(Minecraft mc) {
        if (id == 0) return player.isEmpty() ? mc.player : mc.world.getPlayerEntityByName(player);
        if (world != mc.world) {
            world = mc.world;
            Entity entity = EntityList.createEntityByID(id, world);
            mob = entity instanceof EntityLivingBase ? (EntityLivingBase) entity : null;
        }
        if (mob != null) mob.ticksExisted = mc.player.ticksExisted;
        return mob;
    }

    void draw(UiLayout.Part p, UiLayout.View view, int mouseX, int mouseY) {
        Minecraft mc = Minecraft.getMinecraft();
        if (drawing || mc.world == null || mc.player == null) return;
        int left = view.left + p.x, top = view.top + p.y;
        int pixel = new ScaledResolution(mc).getScaleFactor();
        if (left + p.width <= 0 || top + p.height <= 0
                || left * pixel >= mc.displayWidth || top * pixel >= mc.displayHeight) return;
        EntityLivingBase entity = resolve(mc);
        if (entity == null) return;
        int size = Math.max(1, Math.min(512, Math.round(.88f * p.scale
                * Math.min(p.height / bounds.height, p.width / bounds.width))));
        int center = p.x + p.width / 2;
        int bottom = p.y + p.height - Math.round(p.height * .05f + size * bounds.below);
        boolean track = follow && mouseX != Integer.MIN_VALUE && mouseY != Integer.MIN_VALUE;
        float dx = track ? view.left + center - mouseX : 0;
        float dy = track ? view.top + bottom - size * entity.getEyeHeight() - mouseY : 0;
        RenderManager manager = mc.getRenderManager();
        boolean shadow = manager.isRenderShadow();
        float viewY = manager.playerViewY;
        boolean lit = GL11.glIsEnabled(GL11.GL_LIGHTING), rescale = GL11.glIsEnabled(GL12.GL_RESCALE_NORMAL);
        boolean mask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK), cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        boolean blend = GL11.glIsEnabled(GL11.GL_BLEND), material = GL11.glIsEnabled(GL11.GL_COLOR_MATERIAL);
        GL11.glPushAttrib(GL11.GL_SCISSOR_BIT);
        GlStateManager.pushMatrix();
        drawing = true;
        try {
            GL11.glEnable(GL11.GL_SCISSOR_TEST);
            GL11.glScissor(left * pixel, mc.displayHeight - (top + p.height) * pixel,
                    p.width * pixel, p.height * pixel);
            GlStateManager.depthMask(true);
            GlStateManager.enableDepth();
            GL11.glClear(GL11.GL_DEPTH_BUFFER_BIT);
            GlStateManager.color(1, 1, 1, 1);
            // 原版背包绘制的旋转中心在 z=50. 预旋转只影响这个组件, 不修改玩家的世界朝向.
            GlStateManager.translate(center, bottom, 50);
            GlStateManager.rotate(yaw, 0, 1, 0);
            GlStateManager.translate(0, 0, -50);
            GuiInventory.drawEntityOnScreen(0, 0, size, dx, dy, entity);
        } finally {
            drawing = false;
            manager.setPlayerViewY(viewY);
            manager.setRenderShadow(shadow);
            GlStateManager.popMatrix();
            GL11.glPopAttrib();
            GlStateManager.disableDepth(); // UiRenderer 的 2D 绘制状态
            GlStateManager.depthMask(mask);
            if (lit) GlStateManager.enableLighting();
            if (rescale) GlStateManager.enableRescaleNormal();
            if (material) GlStateManager.enableColorMaterial();
            else GlStateManager.disableColorMaterial();
            if (cull) GlStateManager.enableCull();
            else GlStateManager.disableCull();
            if (blend) GlStateManager.enableBlend();
            else GlStateManager.disableBlend();
            GlStateManager.enableAlpha();
            GlStateManager.color(1, 1, 1, 1);
        }
    }
}
