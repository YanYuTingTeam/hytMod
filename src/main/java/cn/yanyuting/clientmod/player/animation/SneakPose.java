package cn.yanyuting.clientmod.player.animation;

/** All angles here are degrees. The renderer converts to radians at the model boundary. */
public final class SneakPose {
    private float last = Float.NaN;
    float weight, waist, leftKnee, rightKnee, leftElbow, rightElbow;
    float thigh, arm;

    void update(float tick, float swing, float amount, boolean sneaking) {
        float dt = Float.isNaN(last) || tick < last ? 1f : Math.min(tick - last, 5f);
        if (dt == 0) return; // identical pose for base skin, outer layers and both armour passes
        last = tick;
        if (!sneaking) {
            if (weight == 0) return;
            float remaining = Math.max(0, weight - dt * .6f);
            float fraction = remaining / weight;
            waist *= fraction;
            leftKnee *= fraction;
            rightKnee *= fraction;
            leftElbow *= fraction;
            rightElbow *= fraction;
            weight = remaining;
            return;
        }
        weight = Math.min(1, weight + dt * .6f);
        float phase = swing * .6662f;
        float cos = (float) Math.cos(phase);
        waist = step(waist, 25 + 5 * (float) Math.cos(phase * 2), dt * .6f);
        thigh = (float) Math.toDegrees(1.54f * cos * amount);
        arm = 20 * cos;
        boolean left = (phase / Math.PI) % 2 > 1;
        leftKnee = step(leftKnee, left ? 45 : 10, dt * .3f);
        rightKnee = step(rightKnee, left ? 10 : 45, dt * .3f);
        leftElbow = step(leftElbow, left ? -10 : -45, dt * .01f);
        rightElbow = step(rightElbow, left ? -45 : -10, dt * .01f);
    }

    private static float step(float a, float b, float fraction) {
        return a + (b - a) * Math.min(1, fraction);
    }
}
