package cn.yanyuting.clientmod.player.animation;

import net.minecraft.client.model.*;
import net.minecraft.entity.Entity;

public final class JointPlayer extends ModelPlayer {
    public static boolean enabled = true;
    public static boolean disableMoreBends = true;
    private final Joints joints;
    private final JointPart left, right, leftLeg, rightLeg;

    public JointPlayer(float scale, boolean slim) {
        super(scale, slim);
        joints = new Joints(this, scale, true);
        bipedLeftArmwear = left = new JointPart(this, bipedLeftArmwear, 48, 48, scale + .25f);
        bipedRightArmwear = right = new JointPart(this, bipedRightArmwear, 40, 32, scale + .25f);
        bipedLeftLegwear = leftLeg = new JointPart(this, bipedLeftLegwear, 0, 48, scale + .25f);
        bipedRightLegwear = rightLeg = new JointPart(this, bipedRightLegwear, 0, 32, scale + .25f);
    }

    @Override
    public void setRotationAngles(
            float swing,
            float amount,
            float age,
            float yaw,
            float pitch,
            float scale,
            Entity entity) {
        joints.reset(this);
        super.setRotationAngles(swing, amount, age, yaw, pitch, scale, entity);
        joints.apply(this, entity, swing, amount, age, scale);
        copy(joints.left, left);
        copy(joints.right, right);
        copy(joints.leftLeg, leftLeg);
        copy(joints.rightLeg, rightLeg);
        copyModelAngles(bipedBody, bipedBodyWear);
    }

    private static void copy(JointPart from, JointPart to) {
        copyModelAngles(from, to);
        to.bend = from.bend;
    }
}
