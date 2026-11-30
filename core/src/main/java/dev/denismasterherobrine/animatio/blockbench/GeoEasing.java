package dev.denismasterherobrine.animatio.blockbench;

import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.function.DoubleUnaryOperator;

/**
 * GeckoLib's keyframe easings ({@code EasingType}), reproduced formula for formula so baked clips move as they do
 * under GeckoLib. Every easing maps the transition progress {@code t ∈ [0, 1)} to an interpolation factor
 * {@code e(t)}; the keyframe value is then {@code start + (end - start) · e(t)}.
 * <p>
 * Base curves {@code f(t)}:
 * <ul>
 *     <li>sine {@code 1 - cos(t·π/2)}, quad {@code t²}, cubic {@code t³}, quart {@code t⁴}, quint {@code t⁵}
 *     (GeckoLib's {@code easeInQuint} uses {@code t⁴}; kept for fidelity), expo {@code 2^(10(t-1))},
 *     circ {@code 1 - √(1 - t²)};</li>
 *     <li>back with overshoot {@code s = 1.70158·a} (a = easing argument, default 1):
 *     {@code t²((s + 1)t - s)};</li>
 *     <li>elastic with bounciness {@code b} (default 1): {@code 1 - cos³(t·π/2)·cos(t·b·π)};</li>
 *     <li>bounce with {@code k} (default 0.5): the minimum of the parabolas {@code 7.5625t²},
 *     {@code 30.25k(t - 6/11)² + 1 - k}, {@code 121k²(t - 9/11)² + 1 - k²},
 *     {@code 484k³(t - 10.5/11)² + 1 - k³};</li>
 *     <li>step with {@code n} steps (default 2, at least 2): {@code floor(t·n)/n}, capped at {@code (n-1)/n}.</li>
 * </ul>
 * Wrappers: easeIn {@code f(t)}, easeOut {@code 1 - f(1 - t)}, easeInOut {@code f(2t)/2} for {@code t < 0.5}, else
 * {@code 1 - f(2(1 - t))/2}. Unknown names fall back to linear, as in GeckoLib. {@code catmullrom} is not a factor
 * curve; {@link GeoAnimator} evaluates it as a spline.
 */
final class GeoEasing {
    private GeoEasing() {
    }

    /** True if {@code name} selects GeckoLib's Catmull-Rom spline instead of a factor curve. */
    static boolean isCatmullRom(@Nullable String name) {
        return name != null && name.toLowerCase(Locale.ROOT).equals("catmullrom");
    }

    /**
     * The factor curve {@code e(t)} of a GeckoLib easing.
     *
     * @param name GeckoLib easing id, any case ({@code "easeOutElastic"}); null or unknown is linear
     * @param arg  the first {@code easingArgs} value, or null for the easing's default
     */
    static DoubleUnaryOperator of(@Nullable String name, @Nullable Double arg) {
        String n = name == null ? "linear" : name.toLowerCase(Locale.ROOT);
        return switch (n) {
            case "step" -> step(arg);
            case "easeinsine" -> GeoEasing::sine;
            case "easeoutsine" -> out(GeoEasing::sine);
            case "easeinoutsine" -> inOut(GeoEasing::sine);
            case "easeinquad" -> t -> t * t;
            case "easeoutquad" -> out(t -> t * t);
            case "easeinoutquad" -> inOut(t -> t * t);
            case "easeincubic" -> t -> t * t * t;
            case "easeoutcubic" -> out(t -> t * t * t);
            case "easeinoutcubic" -> inOut(t -> t * t * t);
            case "easeinquart", "easeinquint" -> pow(4); // GeckoLib's easeInQuint is t^4
            case "easeoutquart" -> out(pow(4));
            case "easeinoutquart" -> inOut(pow(4));
            case "easeoutquint" -> out(pow(5));
            case "easeinoutquint" -> inOut(pow(5));
            case "easeinexpo" -> GeoEasing::expo;
            case "easeoutexpo" -> out(GeoEasing::expo);
            case "easeinoutexpo" -> inOut(GeoEasing::expo);
            case "easeincirc" -> GeoEasing::circle;
            case "easeoutcirc" -> out(GeoEasing::circle);
            case "easeinoutcirc" -> inOut(GeoEasing::circle);
            case "easeinback" -> back(arg);
            case "easeoutback" -> out(back(arg));
            case "easeinoutback" -> inOut(back(arg));
            case "easeinelastic" -> elastic(arg);
            case "easeoutelastic" -> out(elastic(arg));
            case "easeinoutelastic" -> inOut(elastic(arg));
            case "easeinbounce" -> bounce(arg);
            case "easeoutbounce" -> out(bounce(arg));
            case "easeinoutbounce" -> inOut(bounce(arg));
            default -> t -> t; // linear, none, catmullrom (handled by the caller) and unknown names
        };
    }

    /** easeOut: {@code 1 - f(1 - t)}. */
    private static DoubleUnaryOperator out(DoubleUnaryOperator f) {
        return t -> 1.0 - f.applyAsDouble(1.0 - t);
    }

    /** easeInOut: {@code f(2t)/2} below one half, {@code 1 - f(2(1 - t))/2} above. */
    private static DoubleUnaryOperator inOut(DoubleUnaryOperator f) {
        return t -> t < 0.5 ? f.applyAsDouble(t * 2.0) / 2.0 : 1.0 - f.applyAsDouble((1.0 - t) * 2.0) / 2.0;
    }

    private static DoubleUnaryOperator pow(double exponent) {
        return t -> Math.pow(t, exponent);
    }

    private static double sine(double t) {
        return 1.0 - Math.cos(t * Math.PI / 2.0);
    }

    private static double expo(double t) {
        return Math.pow(2.0, 10.0 * (t - 1.0));
    }

    private static double circle(double t) {
        return 1.0 - Math.sqrt(1.0 - t * t);
    }

    /** Back: {@code t²((s + 1)t - s)} with {@code s = 1.70158·a}. */
    private static DoubleUnaryOperator back(@Nullable Double a) {
        double s = a == null ? 1.70158 : a * 1.70158;
        return t -> t * t * ((s + 1.0) * t - s);
    }

    /** Elastic: {@code 1 - cos³(t·π/2)·cos(t·b·π)}. */
    private static DoubleUnaryOperator elastic(@Nullable Double b) {
        double bounciness = b == null ? 1.0 : b;
        return t -> 1.0 - Math.pow(Math.cos(t * Math.PI / 2.0), 3.0) * Math.cos(t * bounciness * Math.PI);
    }

    /** Bounce: the lowest of four parabolas, GeckoLib's constants (float-rounded centres included). */
    private static DoubleUnaryOperator bounce(@Nullable Double k) {
        double b = k == null ? 0.5 : k;
        double c2 = 0.54545456f, c3 = 0.8181818f, c4 = 0.95454544f;
        return t -> Math.min(
                Math.min(7.5625 * t * t, 30.25 * b * (t - c2) * (t - c2) + 1.0 - b),
                Math.min(121.0 * b * b * (t - c3) * (t - c3) + 1.0 - b * b, 484.0 * b * b * b * (t - c4) * (t - c4) + 1.0 - b * b * b));
    }

    /** Step: {@code floor(t·n)/n} for {@code t ∈ [0, (n-1)/n]}, then {@code (n-1)/n}; 0 below 0. */
    private static DoubleUnaryOperator step(@Nullable Double n) {
        int steps = Math.max(2, (int) (n == null ? 2.0 : n));
        double length = 1.0 / steps;
        double last = (steps - 1) * length;
        return t -> {
            if (t < 0.0) return 0.0;
            if (t > last) return last;
            // GeckoLib's binary search never lands on the last border itself
            return Math.min(Math.floor(t / length), steps - 2) * length;
        };
    }

    /**
     * GeckoLib's Catmull-Rom point between {@code p1} and {@code p2} with neighbours {@code p0}, {@code p3}:
     * {@code ½(2p1 + (p2 - p0)t + (2p0 - 5p1 + 4p2 - p3)t² + (3p1 - p0 - 3p2 + p3)t³)}.
     */
    static double catmullRom(double t, double p0, double p1, double p2, double p3) {
        return 0.5 * (2.0 * p1 + (p2 - p0) * t + (2.0 * p0 - 5.0 * p1 + 4.0 * p2 - p3) * t * t
                + (3.0 * p1 - p0 - 3.0 * p2 + p3) * t * t * t);
    }
}
