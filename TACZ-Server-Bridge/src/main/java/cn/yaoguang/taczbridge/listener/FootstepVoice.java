package cn.yaoguang.taczbridge.listener;

/** Vertical color for 3P footsteps: upstairs muffled, downstairs crisp. */
public final class FootstepVoice {
    public static final double VERTICAL_GAP = 1.5;

    public record Mix(float volumeMul, float pitch) {}

    private FootstepVoice() {
    }

    public static Mix vertical(double sourceY, double listenerEyeY) {
        double dy = sourceY - listenerEyeY;
        if (dy > VERTICAL_GAP) return new Mix(0.8f, 0.75f);
        if (dy < -VERTICAL_GAP) return new Mix(1.0f, 1.15f);
        return new Mix(1.0f, 1.0f);
    }
}
