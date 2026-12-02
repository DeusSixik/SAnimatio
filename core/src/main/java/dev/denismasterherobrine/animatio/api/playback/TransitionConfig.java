package dev.denismasterherobrine.animatio.api.playback;

/**
 * How long a fade or cross-fade takes and how it is shaped.
 *
 * @param duration seconds, {@code 0} means an instant switch
 * @param easing   curve applied to the fade progress
 * @param hold     GeckoLib-style transition: while a track fades in it holds its first frame and only starts playing
 *                 once the fade is complete; a fading-out track freezes on the frame it was stopped at. Without it the
 *                 clips keep playing while their weights cross-fade.
 */
public record TransitionConfig(float duration, Easing easing, boolean hold) {
    public static final TransitionConfig NONE = new TransitionConfig(0f, Easing.LINEAR);
    public static final TransitionConfig DEFAULT = new TransitionConfig(0.2f, Easing.EASE_IN_OUT);
    /** GeckoLib's {@code AnimationController} transition of 4 ticks; the default for models loaded from GeckoLib files. */
    public static final TransitionConfig GECKOLIB = geckoLib(4);

    public TransitionConfig {
        if (!(duration >= 0f) || Float.isInfinite(duration)) {
            throw new IllegalArgumentException("Transition duration must be a finite value >= 0, got " + duration);
        }
        if (easing == null) easing = Easing.EASE_IN_OUT;
    }

    public TransitionConfig(float duration, Easing easing) {
        this(duration, easing, false);
    }

    public static TransitionConfig of(float seconds) {
        return new TransitionConfig(seconds, Easing.EASE_IN_OUT);
    }

    public static TransitionConfig of(float seconds, Easing easing) {
        return new TransitionConfig(seconds, easing);
    }

    public static TransitionConfig ofTicks(int ticks) {
        return new TransitionConfig(ticks / 20f, Easing.EASE_IN_OUT);
    }

    /**
     * GeckoLib's transition: the pose moves linearly from where it was to the new animation's first frame over
     * {@code ticks}, then the animation plays from its start at full strength.
     */
    public static TransitionConfig geckoLib(int ticks) {
        return new TransitionConfig(ticks / 20f, Easing.LINEAR, true);
    }

    /** Eased progress of a fade that has run for {@code elapsed} seconds. Instant fades return 1. */
    public float progress(float elapsed) {
        return duration <= 0f ? 1f : easing.apply(elapsed / duration);
    }
}
