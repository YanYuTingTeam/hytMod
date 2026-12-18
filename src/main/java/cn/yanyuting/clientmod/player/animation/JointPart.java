package cn.yanyuting.clientmod.player.animation;

import net.minecraft.client.model.*;
import net.minecraft.client.renderer.GlStateManager;

/**
 * Keep the vanilla limb for standing, first person and model queries. Split its UV strip at six
 * pixels.
 */
final class JointPart extends ModelRenderer {
    private final ModelRenderer upper, lower;
    private final float pivotY, pivotZ;
    float bend;

    JointPart(ModelBase model, ModelRenderer original, int u, int v, float inflation) {
        super(model, u, v);
        ModelBox box = original.cubeList.get(0);
        cubeList.addAll(original.cubeList);
        mirror = original.mirror;
        ModelBase.copyModelAngles(original, this);
        int width = Math.round(box.posX2 - box.posX1);
        int depth = Math.round(box.posZ2 - box.posZ1);
        pivotY = box.posY1 + 6;
        // Arms start two pixels above the shoulder; their elbows hinge at the back edge.
        // Legs start at the hip and hinge at the front edge of the knee.
        pivotZ = box.posY1 < 0 ? box.posZ2 : box.posZ1;
        upper = new ModelRenderer(model, u, v);
        lower = new ModelRenderer(model, u, v + 6);
        upper.mirror = lower.mirror = mirror;
        upper.addBox(box.posX1, box.posY1, box.posZ1, width, 6, depth, inflation);
        lower.addBox(box.posX1, 0, box.posZ1 - pivotZ, width, 6, depth, inflation);
        // Auxiliary halves are not additional independently selectable body parts.
        model.boxList.remove(original);
        model.boxList.remove(upper);
        model.boxList.remove(lower);
    }

    @Override
    public void render(float scale) {
        if (isHidden || !showModel) return;
        if (bend == 0) {
            super.render(scale);
            return;
        }
        GlStateManager.pushMatrix();
        try {
            GlStateManager.translate(offsetX, offsetY, offsetZ);
            super.postRender(scale);
            upper.render(scale);
            rotateJoint(scale);
            lower.render(scale);
            if (childModels != null) {
                translateJoint(-scale);
                for (ModelRenderer child : childModels) child.render(scale);
            }
        } finally {
            GlStateManager.popMatrix();
        }
    }

    @Override
    public void postRender(float scale) {
        super.postRender(scale);
        if (bend != 0 && !isHidden && showModel) {
            rotateJoint(scale);
            translateJoint(-scale);
        }
    }

    private void rotateJoint(float scale) {
        translateJoint(scale);
        GlStateManager.rotate(bend, 1, 0, 0);
    }

    private void translateJoint(float scale) {
        GlStateManager.translate(0, pivotY * scale, pivotZ * scale);
    }
}
