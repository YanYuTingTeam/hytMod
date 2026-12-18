package cn.yanyuting.clientmod.player.animation;

import com.netease.mc.pcmod.libs.util.Compat;

import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.model.*;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraftforge.fml.relauncher.ReflectionHelper;

import java.lang.reflect.Field;
import java.util.Map;
import java.util.WeakHashMap;

import javax.vecmath.Matrix3f;
import javax.vecmath.Vector3f;

final class Joints {
    private static final Field ITEM_USE = Compat.isNewApi() ? null :
            ReflectionHelper.findField(EntityPlayer.class, new String[]{"itemInUseCount", "field_71072_f"});
    private static final Map<Entity, SneakPose> POSES = new WeakHashMap<>();
    final JointPart left, right, leftLeg, rightLeg;
    private final float armY;
    private final Matrix3f torso = new Matrix3f(), rotation = new Matrix3f(), axis = new Matrix3f();
    private final Vector3f point = new Vector3f();

    Joints(ModelBiped m, float inflation, boolean player) {
        m.bipedRightArm = right = new JointPart(m, m.bipedRightArm, 40, 16, inflation);
        m.bipedLeftArm =
                left =
                        new JointPart(
                                m, m.bipedLeftArm, player ? 32 : 40, player ? 48 : 16, inflation);
        m.bipedRightLeg = rightLeg = new JointPart(m, m.bipedRightLeg, 0, 16, inflation);
        m.bipedLeftLeg =
                leftLeg =
                        new JointPart(
                                m, m.bipedLeftLeg, player ? 16 : 0, player ? 48 : 16, inflation);
        armY = left.rotationPointY;
    }

    void reset(ModelBiped m) {
        left.bend = right.bend = leftLeg.bend = rightLeg.bend = 0;
        left.rotationPointY = right.rotationPointY = armY;
        m.bipedBody.setRotationPoint(0, 0, 0);
        m.bipedHead.setRotationPoint(0, 0, 0);
        m.bipedHead.rotateAngleZ = 0;
    }

    void apply(ModelBiped m, Entity entity, float swing, float amount, float tick, float scale) {
        if (!JointPlayer.enabled
                || !(entity instanceof AbstractClientPlayer)
                || (JointPlayer.disableMoreBends && !m.isSneak)
                || m.isChild
                || m.isRiding
                || tick == 0
                || scale <= 0) return;
        AbstractClientPlayer p = (AbstractClientPlayer) entity;
        if ((Compat.isNewApi() && p.isElytraFlying())
                || p.isPlayerSleeping() || p.isInWater() || p.isOnLadder()) {
            POSES.remove(p);
            return;
        }
        if (JointPlayer.disableMoreBends) {
            applyClassic(m, scale);
            return;
        }
        if (!p.onGround) {
            POSES.remove(p);
            return;
        }
        SneakPose pose = POSES.get(p);
        if (pose == null) {
            if (!m.isSneak) return;
            POSES.put(p, pose = new SneakPose());
        }
        pose.update(tick, swing, amount, m.isSneak);
        if (pose.weight == 0) {
            POSES.remove(p);
            return;
        }
        applyBends(m, pose, scale, usingItem(p));
    }

    private static boolean usingItem(AbstractClientPlayer p) {
        if (ITEM_USE == null) return p.isHandActive();
        try {
            return ITEM_USE.getInt(p) > 0;
        } catch (IllegalAccessException ignored) {
            return false;
        }
    }

    // HYTGerm's default uses the biped angles, but the head and arms are children of the body.
    // Forge translates the model, wear, held item and head layers by 0.2 separately when sneaking.
    void applyClassic(ModelBiped m, float scale) {
        float shift = .2f / scale;
        m.bipedBody.rotationPointY -= shift;
        leftLeg.rotationPointY -= shift;
        rightLeg.rotationPointY -= shift;
        rotationOf(m.bipedBody, torso);
        attach(m.bipedBody, m.bipedHead);
        attach(m.bipedBody, left);
        attach(m.bipedBody, right);
        ModelBase.copyModelAngles(m.bipedHead, m.bipedHeadwear);
    }

    void applyBends(ModelBiped m, SneakPose pose, float scale, boolean usingItem) {
        float w = pose.weight;
        float tilt = rad(pose.waist);
        float hipY = 12 - (m.isSneak ? .2f / scale : 0);
        float hipZ = .1f * (1 - w);
        m.bipedBody.rotateAngleX = tilt;
        rotationOf(m.bipedBody, torso);
        // Waist and thighs share a root, independent of the vanilla crouch's (9, 4) leg pivot.
        point.set(0, -12, 0);
        torso.transform(point);
        m.bipedBody.setRotationPoint(point.x, hipY + point.y, hipZ + point.z);
        m.bipedHead.setRotationPoint(point.x, hipY + point.y, hipZ + point.z);
        ModelBase.copyModelAngles(m.bipedHead, m.bipedHeadwear);
        if (m.swingProgress <= 0
                && !usingItem
                && (!Compat.isNewApi() || (m.rightArmPose != ModelBiped.ArmPose.BLOCK
                        && m.leftArmPose != ModelBiped.ArmPose.BLOCK))) {
            float vanillaTilt = m.isSneak ? .4f : 0;
            left.rotateAngleX = mix(left.rotateAngleX - vanillaTilt, rad(-20 + pose.arm), w);
            right.rotateAngleX = mix(right.rotateAngleX - vanillaTilt, rad(-20 - pose.arm), w);
            left.bend = pose.leftElbow;
            right.bend = pose.rightElbow;
        } else {
            left.rotateAngleX -= tilt;
            right.rotateAngleX -= tilt;
        }
        attach(m.bipedBody, left);
        attach(m.bipedBody, right);
        leftLeg.rotateAngleX = mix(leftLeg.rotateAngleX, rad(-5 - pose.thigh), w);
        rightLeg.rotateAngleX = mix(rightLeg.rotateAngleX, rad(-5 + pose.thigh), w);
        leftLeg.rotateAngleZ = -rad(10) * w;
        rightLeg.rotateAngleZ = rad(10) * w;
        leftLeg.rotationPointZ = rightLeg.rotationPointZ = hipZ;
        leftLeg.rotationPointY = rightLeg.rotationPointY = hipY;
        leftLeg.bend = pose.leftKnee;
        rightLeg.bend = pose.rightKnee;
    }

    // Flatten the parent transform into ModelRenderer's Z-Y-X angles so Forge's existing
    // layers and postRenderArm use exactly the same transform as the visible parts.
    private void attach(ModelRenderer parent, ModelRenderer part) {
        point.set(part.rotationPointX, part.rotationPointY, part.rotationPointZ);
        torso.transform(point);
        part.setRotationPoint(
                parent.rotationPointX + point.x,
                parent.rotationPointY + point.y,
                parent.rotationPointZ + point.z);
        rotationOf(part, rotation);
        rotation.mul(torso, rotation);
        double cosY = Math.hypot(rotation.m00, rotation.m10);
        part.rotateAngleY = (float) Math.atan2(-rotation.m20, cosY);
        if (cosY < 1e-6) {
            part.rotateAngleX = (float) Math.atan2(-rotation.m12, rotation.m11);
            part.rotateAngleZ = 0;
        } else {
            part.rotateAngleX = (float) Math.atan2(rotation.m21, rotation.m22);
            part.rotateAngleZ = (float) Math.atan2(rotation.m10, rotation.m00);
        }
    }

    private void rotationOf(ModelRenderer part, Matrix3f out) {
        out.rotZ(part.rotateAngleZ);
        axis.rotY(part.rotateAngleY);
        out.mul(axis);
        axis.rotX(part.rotateAngleX);
        out.mul(axis);
    }

    private static float rad(float angle) {
        return (float) Math.toRadians(angle);
    }

    private static float mix(float from, float to, float w) {
        return from + (to - from) * w;
    }
}
