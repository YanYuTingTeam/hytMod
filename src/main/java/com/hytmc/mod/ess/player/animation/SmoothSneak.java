package com.hytmc.mod.ess.player.animation;

import com.hytmc.mod.ess.option.AnimationConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.math.MathHelper;
import net.minecraftforge.client.event.EntityViewRenderEvent;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public final class SmoothSneak {
    private final Minecraft mc;
    private EntityPlayer cameraPlayer;
    private float previousHeight;
    private float height;

    SmoothSneak(Minecraft mc) {
        this.mc = mc;
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        EntityPlayer player = mc.player;
        if (!usesSneakCamera(player)) {
            cameraPlayer = null;
            return;
        }
        float target = player.getEyeHeight();
        if (cameraPlayer != player) {
            cameraPlayer = player;
            previousHeight = target;
            height = target;
            return;
        }
        previousHeight = height;
        // Match Acer's quick crouch and its half-distance recovery each tick.
        height = target < height ? target : height + (target - height) * 0.5f;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onCameraSetup(EntityViewRenderEvent.CameraSetup event) {
        if (event.getEntity() != cameraPlayer || !usesSneakCamera(cameraPlayer)) {
            return;
        }
        float partialTicks = MathHelper.clamp((float)event.getRenderPartialTicks(), 0.0f, 1.0f);
        float offset = cameraPlayer.getEyeHeight() - (previousHeight + (height - previousHeight) * partialTicks);
        if (offset == 0.0f) {
            return;
        }

        // CameraSetup runs before camera rotations. Rotate the world-up offset into camera space.
        double pitch = Math.toRadians(event.getPitch());
        double roll = Math.toRadians(event.getRoll());
        double vertical = Math.cos(pitch) * offset;
        GlStateManager.translate(-Math.sin(roll) * vertical, Math.cos(roll) * vertical, Math.sin(pitch) * offset);
    }

    private boolean usesSneakCamera(EntityPlayer player) {
        return AnimationConfig.smoothSneak && player != null && player == mc.getRenderViewEntity()
                && mc.gameSettings.thirdPersonView == 0 && player.isEntityAlive() && !player.isSpectator()
                && !player.isPlayerSleeping() && !player.isElytraFlying() && !player.isRiding();
    }
}
