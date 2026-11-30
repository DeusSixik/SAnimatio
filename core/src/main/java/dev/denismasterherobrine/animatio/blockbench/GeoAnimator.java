package dev.denismasterherobrine.animatio.blockbench;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import dev.denismasterherobrine.animatio.anim.model.Channel;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.DoubleUnaryOperator;

/**
 * The keyframes of one bone in a GeckoLib animation, evaluated with GeckoLib's runtime rules and baked into
 * {@link Channel}s.
 * <p>
 * GeckoLib turns a channel's keyframes, in file order, into transitions: keyframe {@code i} at time {@code tᵢ}
 * becomes a transition of length {@code tᵢ - tᵢ₋₁} (the first starts at 0) from the previous keyframe's value to its
 * own, shaped by its own {@code easing}. Before the first keyframe the value is the first keyframe's; after the last
 * it holds the last. For time {@code t} inside transition {@code i} with progress {@code p = (t - tᵢ₋₁) / lengthᵢ}:
 * <pre>
 *   value = start + (end - start) · e(p)                         (e = the easing curve, see {@link GeoEasing})
 *   value = catmullRom(p, end(i-1) or start, start, end, end(i+1) or end)   (easing "catmullrom")
 * </pre>
 * Bedrock forms: a bare number or array is one keyframe at 0; {@code {"vector": [...], "easing", "easingArgs"}}
 * likewise; {@code {"pre": [...], "post": [...], "lerp_mode"}} adds the {@code pre} value at {@code t - 0.001} and the
 * {@code post} value at {@code t} with {@code lerp_mode} as its easing.
 * <p>
 * Values may be Molang; they are evaluated per sample with {@code query.anim_time} = sample time. Rotation is in
 * degrees, position in pixels; both use Bedrock's mirrored X, which is undone when baking ({@code rotation (-x, -y, z)},
 * {@code position (-x, y, z)}), exactly as Blockbench imports them.
 */
final class GeoAnimator {
    private static final Logger LOGGER = LoggerFactory.getLogger("Animatio");
    static final int ROTATION = 0, POSITION = 1, SCALE = 2;
    private static final String[] CHANNELS = {"rotation", "position", "scale"};
    /** GeckoLib places a {@code pre} value this long before its keyframe. */
    private static final double PRE_OFFSET = 0.001;

    /** One transition: into keyframe values {@code end} from {@code start}, over {@code length} seconds. */
    static final class Transition {
        final double length;
        final String[] start, end;
        final DoubleUnaryOperator easing;
        final boolean catmullRom;
        /** Catmull-Rom neighbours: the previous transition's end and the next transition's end. */
        String[] before, after;

        Transition(double length, String[] start, String[] end, DoubleUnaryOperator easing, boolean catmullRom) {
            this.length = length;
            this.start = start;
            this.end = end;
            this.easing = easing;
            this.catmullRom = catmullRom;
            this.before = start;
            this.after = end;
        }
    }

    /** A keyframe as read from the file. */
    private record Key(double time, String[] vector, @Nullable String easing, @Nullable Double arg) {
    }

    private final List<List<Transition>> channels = new ArrayList<>(3);
    private final double[] lastTime = new double[3];

    private GeoAnimator() {
        for (int c = 0; c < 3; c++) channels.add(List.of());
    }

    /**
     * Parse a bone entry of a GeckoLib animation ({@code "bones": {"name": {...}}}).
     *
     * @param context names the model, clip and bone in warnings
     */
    static GeoAnimator parse(JsonObject bone, String context) {
        GeoAnimator a = new GeoAnimator();
        for (int c = 0; c < 3; c++) {
            List<Key> keys = keys(bone.get(CHANNELS[c]), c == SCALE ? "1" : "0", context + " " + CHANNELS[c]);
            a.channels.set(c, transitions(keys));
            a.lastTime[c] = keys.isEmpty() ? 0 : keys.getLast().time;
        }
        return a;
    }

    boolean isEmpty() {
        return channels.get(0).isEmpty() && channels.get(1).isEmpty() && channels.get(2).isEmpty();
    }

    /** Time of the last keyframe over all channels, in seconds (GeckoLib's implicit animation length). */
    double lastKeyTime() {
        return Math.max(lastTime[0], Math.max(lastTime[1], lastTime[2]));
    }

    // ------------------------------------------------------------------ parsing

    private static List<Key> keys(@Nullable JsonElement element, String fallback, String context) {
        List<Key> out = new ArrayList<>();
        if (element == null || element.isJsonNull()) return out;
        if (element.isJsonPrimitive() || element.isJsonArray()) {
            out.add(new Key(0, vector(element, fallback), null, null));
            return out;
        }
        JsonObject obj = element.getAsJsonObject();
        if (obj.has("vector")) {
            out.add(key(0, obj, fallback));
            return out;
        }
        for (Map.Entry<String, JsonElement> e : obj.entrySet()) {
            double time = timestamp(e.getKey());
            if (time == 0 && !out.isEmpty()) {
                LOGGER.warn("GeckoLib animation {}: keyframe '{}' reads as a second start keyframe; skipped", context, e.getKey());
                continue;
            }
            JsonElement v = e.getValue();
            if (v.isJsonObject() && !v.getAsJsonObject().has("vector")) {
                JsonObject kf = v.getAsJsonObject();
                if (!kf.has("pre") && !kf.has("post")) {
                    LOGGER.warn("GeckoLib animation {}: keyframe '{}' has no value; skipped", context, e.getKey());
                    continue;
                }
                if (kf.has("pre")) out.add(new Key(time == 0 ? 0 : time - PRE_OFFSET, vector(bedrockValue(kf.get("pre")), fallback), null, null));
                if (kf.has("post")) {
                    String lerp = kf.has("lerp_mode") ? BbmodelLoader.str(kf, "lerp_mode", null) : null;
                    out.add(new Key(time, vector(bedrockValue(kf.get("post")), fallback), lerp, null));
                }
            } else if (v.isJsonObject()) {
                out.add(key(time, v.getAsJsonObject(), fallback));
            } else {
                out.add(new Key(time, vector(v, fallback), null, null));
            }
        }
        return out;
    }

    private static Key key(double time, JsonObject kf, String fallback) {
        String easing = kf.has("easing") ? BbmodelLoader.str(kf, "easing", null) : null;
        Double arg = null;
        JsonElement args = kf.get("easingArgs");
        if (args != null && args.isJsonArray() && !args.getAsJsonArray().isEmpty() && args.getAsJsonArray().get(0).isJsonPrimitive()) {
            arg = args.getAsJsonArray().get(0).getAsDouble();
        }
        return new Key(time, vector(kf.get("vector"), fallback), easing, arg);
    }

    /** The value of a {@code pre} / {@code post} entry: an array, or an object holding {@code vector}, {@code pre} or {@code post}. */
    private static JsonElement bedrockValue(JsonElement e) {
        if (e.isJsonObject()) {
            JsonObject o = e.getAsJsonObject();
            if (o.has("vector")) return o.get("vector");
            return o.has("pre") ? o.get("pre") : o.get("post");
        }
        return e;
    }

    /** Three axis expressions from a number, a string or an array of 1 to 3 entries (one entry is uniform). */
    private static String[] vector(@Nullable JsonElement e, String fallback) {
        if (e == null || e.isJsonNull()) return new String[]{fallback, fallback, fallback};
        if (e.isJsonPrimitive()) {
            String s = text(e.getAsJsonPrimitive(), fallback);
            return new String[]{s, s, s};
        }
        JsonArray a = e.getAsJsonArray();
        if (a.size() == 1 && a.get(0).isJsonPrimitive()) {
            String s = text(a.get(0).getAsJsonPrimitive(), fallback);
            return new String[]{s, s, s};
        }
        String[] out = {fallback, fallback, fallback};
        for (int i = 0; i < Math.min(3, a.size()); i++) {
            if (a.get(i).isJsonPrimitive()) out[i] = text(a.get(i).getAsJsonPrimitive(), fallback);
        }
        return out;
    }

    private static String text(JsonPrimitive p, String fallback) {
        String s = p.getAsString().trim();
        return s.isEmpty() ? fallback : s;
    }

    /** A keyframe key: a number of seconds; anything else is 0, as in GeckoLib. */
    private static double timestamp(String key) {
        try {
            double t = Double.parseDouble(key.trim());
            return Double.isFinite(t) ? t : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** GeckoLib's {@code buildKeyframeStack} and {@code addSplineArgs}. */
    private static List<Transition> transitions(List<Key> keys) {
        List<Transition> out = new ArrayList<>(keys.size());
        Key prev = null;
        for (Key k : keys) {
            double length = k.time - (prev != null ? prev.time : 0);
            String[] start = prev == null ? k.vector : prev.vector;
            out.add(new Transition(length, start, k.vector, GeoEasing.of(k.easing, k.arg), GeoEasing.isCatmullRom(k.easing)));
            prev = k;
        }
        if (out.size() == 1) {
            // a lone keyframe ignores its easing
            Transition t = out.getFirst();
            out.set(0, new Transition(t.length, t.start, t.end, x -> x, false));
            return out;
        }
        for (int i = 0; i < out.size(); i++) {
            Transition t = out.get(i);
            if (!t.catmullRom) continue;
            t.before = i == 0 ? t.start : out.get(i - 1).end;
            t.after = i + 1 >= out.size() ? t.end : out.get(i + 1).end;
        }
        return out;
    }

    // ------------------------------------------------------------------ evaluation

    /**
     * The value of one axis at {@code time} in the file's units (degrees, pixels, factor) and Bedrock's axes, or NaN
     * if the channel has no keyframes.
     */
    double value(int channel, int axis, double time) {
        List<Transition> list = channels.get(channel);
        if (list.isEmpty()) return Double.NaN;
        double total = 0;
        for (Transition t : list) {
            if (time <= total + t.length) {
                double tick = time - total;
                double end = Molang.eval(t.end[axis], time);
                if (tick >= t.length) return end;
                double start = Molang.eval(t.start[axis], time);
                double progress = tick / t.length;
                if (t.catmullRom) {
                    return GeoEasing.catmullRom(progress, Molang.eval(t.before[axis], time), start, end, Molang.eval(t.after[axis], time));
                }
                return start + (end - start) * t.easing.applyAsDouble(progress);
            }
            total += t.length;
        }
        return Molang.eval(list.getLast().end[axis], time);
    }

    // ------------------------------------------------------------------ baking

    /**
     * Sample every keyed channel at {@link BbmodelLoader#SAMPLE_RATE} over {@code length} seconds and add the
     * translation, rotation and scale channels of {@code node}, in Blockbench's internal axes:
     * <pre>
     *   rotation    = eulerZYX(rest + (-rx, -ry, rz))                       (degrees)
     *   translation = (origin - parentOrigin + (-px, py, pz)) / 16          (pixels → blocks)
     *   scale       = (sx, sy, sz), 0 replaced by 1e-5
     * </pre>
     */
    void bake(int node, float[] origin, float[] parentOrigin, float[] restRotation, float length, List<Channel> out) {
        int count = length <= 0f ? 1 : Math.max(2, (int) Math.ceil(length * BbmodelLoader.SAMPLE_RATE) + 1);
        float[] times = new float[count];
        for (int i = 1; i < count; i++) times[i] = length * i / (count - 1);
        if (!channels.get(ROTATION).isEmpty()) {
            Quaternionf q = new Quaternionf();
            float[] values = new float[count * 4];
            for (int i = 0; i < count; i++) {
                double t = times[i];
                BbmodelLoader.euler(restRotation[0] - (float) value(ROTATION, 0, t), restRotation[1] - (float) value(ROTATION, 1, t),
                        restRotation[2] + (float) value(ROTATION, 2, t), q);
                values[i * 4] = q.x;
                values[i * 4 + 1] = q.y;
                values[i * 4 + 2] = q.z;
                values[i * 4 + 3] = q.w;
            }
            out.add(new Channel(node, Channel.ROTATION, Channel.LINEAR, times, values));
        }
        if (!channels.get(POSITION).isEmpty()) {
            float[] values = new float[count * 3];
            for (int i = 0; i < count; i++) {
                for (int c = 0; c < 3; c++) {
                    double v = value(POSITION, c, times[i]);
                    values[i * 3 + c] = (float) ((origin[c] - parentOrigin[c] + (c == 0 ? -v : v)) / 16.0);
                }
            }
            out.add(new Channel(node, Channel.TRANSLATION, Channel.LINEAR, times, values));
        }
        if (!channels.get(SCALE).isEmpty()) {
            float[] values = new float[count * 3];
            for (int i = 0; i < count; i++) {
                for (int c = 0; c < 3; c++) {
                    float v = (float) value(SCALE, c, times[i]);
                    values[i * 3 + c] = v == 0f ? 0.00001f : v;
                }
            }
            out.add(new Channel(node, Channel.SCALE, Channel.LINEAR, times, values));
        }
    }
}
