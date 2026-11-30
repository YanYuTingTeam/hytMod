package com.hytmc.mod.ess.player.animation;

import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.util.math.MathHelper;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
final class FirstPersonItemTransforms {
    private static final float PI = (float)Math.PI;

    private FirstPersonItemTransforms() {
    }

    static void hardBlock(float side, float equip, float swing) {
        holdAndSwing(side, equip, swing);
        cancelModelYaw(side);
        GlStateManager.translate(-0.14142136f * side, 0.08f, 0.14142136f);
        GlStateManager.rotate(-102.25f, 1.0f, 0.0f, 0.0f);
        GlStateManager.rotate(13.365f * side, 0.0f, 1.0f, 0.0f);
        GlStateManager.rotate(78.05f * side, 0.0f, 0.0f, 1.0f);
    }

    static void acerBlock(float side, float equip, float swing) {
        holdAndSwing(side, equip, swing);
        GlStateManager.translate(-0.20f * side, 0.08f, 0.0f);
        GlStateManager.rotate(30.0f * side, 0.0f, 1.0f, 0.0f);
        GlStateManager.rotate(-80.0f, 1.0f, 0.0f, 0.0f);
        GlStateManager.rotate(60.0f * side, 0.0f, 1.0f, 0.0f);
        GlStateManager.scale(0.83f, 0.88f, 0.85f);
        GlStateManager.translate(-0.12f * side, 0.04f, 0.0f);
        finishAcerPose(side);
    }

    static void consume(float side, float equip, float swing, float remainingTicks, int duration) {
        float remaining = remainingTicks / duration;
        if (remaining < 0.8f) {
            float bob = Math.abs(MathHelper.cos(remainingTicks / 4.0f * PI) * 0.1f);
            GlStateManager.translate(0.0f, bob, 0.0f);
        }
        float lift = 1.0f - (float)Math.pow(remaining, 27.0);
        GlStateManager.translate(0.6f * side * lift, -0.5f * lift, 0.0f);
        GlStateManager.rotate(90.0f * side * lift, 0.0f, 1.0f, 0.0f);
        GlStateManager.rotate(10.0f * lift, 1.0f, 0.0f, 0.0f);
        GlStateManager.rotate(30.0f * side * lift, 0.0f, 0.0f, 1.0f);

        holdAndSwing(side, equip, swing);
        cancelModelYaw(side);
    }

    static void drawBow(float side, float equip, float swing, float drawTicks) {
        float draw = drawTicks / 20.0f;
        float pull = Math.min(1.0f, (draw * draw + 2.0f * draw) / 3.0f);

        // Apply the classic swing before the 1.12.2 draw transform.
        holdAndSwing(side, equip, swing);
        cancelModelYaw(side);
        GlStateManager.translate(-0.2785682f * side, 0.18344387f, 0.15731531f);
        GlStateManager.rotate(-13.935f, 1.0f, 0.0f, 0.0f);
        GlStateManager.rotate(35.3f * side, 0.0f, 1.0f, 0.0f);
        GlStateManager.rotate(-9.785f * side, 0.0f, 0.0f, 1.0f);
        if (pull > 0.1f) {
            float jitter = MathHelper.sin((drawTicks - 0.1f) * 1.3f) * (pull - 0.1f) * 0.004f;
            GlStateManager.translate(0.0f, jitter, 0.0f);
        }
        GlStateManager.translate(0.0f, 0.0f, 0.04f * pull);
        GlStateManager.scale(1.0f, 1.0f, 1.0f + 0.2f * pull);
        cancelModelYaw(side);
    }

    static void acerIdleSwing(float side, float equip, float swing) {
        translateSwing(side, swing);
        GlStateManager.scale(0.85f, 0.85f, 0.85f);
        GlStateManager.translate(-0.06f * side, 0.003f, 0.05f);
        holdAndSwing(side, equip, swing);
        finishAcerPose(side);
    }

    private static void translateSwing(float side, float swing) {
        float angle = MathHelper.sqrt(swing) * PI;
        GlStateManager.translate(-0.4f * side * MathHelper.sin(angle), 0.2f * MathHelper.sin(2.0f * angle),
                -0.2f * MathHelper.sin(swing * PI));
    }

    private static void holdAndSwing(float side, float equip, float swing) {
        float swingArc = MathHelper.sin(MathHelper.sqrt(swing) * PI);
        float swingYaw = MathHelper.sin(swing * swing * PI);
        GlStateManager.translate(0.56f * side, -0.52f - 0.6f * equip, -0.72f);
        GlStateManager.rotate(side * (45.0f - 20.0f * swingYaw), 0.0f, 1.0f, 0.0f);
        GlStateManager.rotate(-20.0f * side * swingArc, 0.0f, 0.0f, 1.0f);
        GlStateManager.rotate(-80.0f * swingArc, 1.0f, 0.0f, 0.0f);
    }

    private static void finishAcerPose(float side) {
        // The residual comes from the rounded 1.12 model offset of 1.13/16 on X and Z.
        GlStateManager.translate(0.0f, 0.0f, 0.1f - (float)Math.sqrt(2.0) * 1.13f / 16.0f);
        cancelModelYaw(side);
    }

    private static void cancelModelYaw(float side) {
        // The 1.12 handheld model already includes the old scale and part of the yaw.
        GlStateManager.rotate(-45.0f * side, 0.0f, 1.0f, 0.0f);
    }
}
