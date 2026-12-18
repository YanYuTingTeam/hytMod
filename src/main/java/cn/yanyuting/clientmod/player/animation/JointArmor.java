package cn.yanyuting.clientmod.player.animation;

import net.minecraft.client.model.ModelBiped;
import net.minecraft.entity.Entity;

public final class JointArmor extends ModelBiped {
    private final Joints joints;

    public JointArmor(float inflation) {
        super(inflation);
        joints = new Joints(this, inflation, false);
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
    }
}
