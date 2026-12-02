package dev.denismasterherobrine.animatio.blockbench;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.denismasterherobrine.animatio.anim.model.Channel;
import dev.denismasterherobrine.animatio.anim.model.Clip;
import dev.denismasterherobrine.animatio.anim.model.Skeleton;
import dev.denismasterherobrine.animatio.gltf.GltfException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Bakes a GeckoLib animation file ({@code .animation.json}, Bedrock format 1.8.0 with GeckoLib's extensions) into
 * clips for a model loaded by {@link GeoModelLoader}.
 * <ul>
 *     <li>clip length: {@code animation_length}, else the last keyframe time over all bones (GeckoLib's rule);</li>
 *     <li>loop hint: {@code true} / {@code "loop"} loop; {@code "hold_on_last_frame"}, {@code false} and anything else
 *     play once (holding the last frame is a playback option in Animatio, not a clip property);</li>
 *     <li>{@code sound_effects}, {@code particle_effects} and {@code timeline} keyframes become clip events
 *     {@code animatio:sound}, {@code animatio:particle} (at the effect's locator bone) and {@code animatio:custom}
 *     with id {@code animatio:geckolib_instruction} and the instruction text as data.</li>
 * </ul>
 */
final class GeoAnimations {
    private static final Logger LOGGER = LoggerFactory.getLogger("Animatio");
    /** Event id of GeckoLib {@code timeline} (custom instruction) keyframes. */
    static final String INSTRUCTION_EVENT = "animatio:geckolib_instruction";

    private GeoAnimations() {
    }

    static void build(String model, JsonObject root, BbmodelLoader.Nodes nodes, Skeleton skeleton, List<Clip> clips,
                      Map<String, Boolean> loops) throws GltfException {
        JsonElement animations = root.get("animations");
        if (animations == null || !animations.isJsonObject()) {
            LOGGER.warn("GeckoLib model '{}': animation file has no \"animations\" object", model);
            return;
        }
        for (Map.Entry<String, JsonElement> entry : animations.getAsJsonObject().entrySet()) {
            String clipName = entry.getKey();
            if (!entry.getValue().isJsonObject()) continue;
            if (clips.stream().anyMatch(c -> c.name().equals(clipName))) {
                LOGGER.warn("GeckoLib model '{}': duplicate animation '{}' ignored", model, clipName);
                continue;
            }
            JsonObject anim = entry.getValue().getAsJsonObject();

            List<GeoAnimator> animators = new ArrayList<>();
            List<Integer> targets = new ArrayList<>();
            JsonElement bones = anim.get("bones");
            if (bones != null && bones.isJsonObject()) {
                for (Map.Entry<String, JsonElement> b : bones.getAsJsonObject().entrySet()) {
                    if (!b.getValue().isJsonObject()) continue;
                    int node = nodes.index(GeoModelLoader.boneUuid(b.getKey()));
                    if (node < 0) {
                        LOGGER.debug("GeckoLib model '{}': animation '{}' moves missing bone '{}'", model, clipName, b.getKey());
                        continue;
                    }
                    GeoAnimator a = GeoAnimator.parse(b.getValue().getAsJsonObject(), "'" + model + "' / '" + clipName + "' / '" + b.getKey() + "'");
                    if (a.isEmpty()) continue;
                    animators.add(a);
                    targets.add(node);
                }
            }
            float length;
            if (anim.has("animation_length")) {
                length = Math.max(0f, BbmodelLoader.num(anim, "animation_length", 0f));
            } else {
                double last = 0;
                for (GeoAnimator a : animators) last = Math.max(last, a.lastKeyTime());
                length = (float) last;
            }

            List<Channel> channels = new ArrayList<>();
            for (int i = 0; i < animators.size(); i++) {
                int node = targets.get(i);
                animators.get(i).bake(node, nodes.origin(node), nodes.parentOrigin(node), nodes.rotation(node), length, channels);
            }
            try {
                clips.add(new Clip(clipName, channels.toArray(new Channel[0]), skeleton, events(model, clipName, anim)));
            } catch (IllegalArgumentException ex) {
                throw new GltfException("GeckoLib animation '" + clipName + "' of '" + model + "': " + ex.getMessage());
            }
            loops.put(clipName, loops(anim.get("loop")));
        }
    }

    /** GeckoLib's {@code LoopType.fromJson}, reduced to "does the clip loop by default". */
    static boolean loops(JsonElement loop) {
        if (loop == null || !loop.isJsonPrimitive()) return false;
        if (loop.getAsJsonPrimitive().isBoolean()) return loop.getAsBoolean();
        String mode = loop.getAsString();
        return mode.equals("loop") || mode.equals("true");
    }

    // ------------------------------------------------------------------ events

    private static List<Clip.RawEvent> events(String model, String clipName, JsonObject anim) {
        List<Clip.RawEvent> out = new ArrayList<>();
        forEachKey(anim.get("sound_effects"), (time, value) -> {
            if (!value.isJsonObject() || !value.getAsJsonObject().has("effect")) return;
            JsonObject e = event(time, "animatio:sound");
            e.addProperty("sound", BbmodelLoader.str(value.getAsJsonObject(), "effect", ""));
            out.add(new Clip.RawEvent(time, e));
        });
        forEachKey(anim.get("particle_effects"), (time, value) -> {
            if (!value.isJsonObject() || !value.getAsJsonObject().has("effect")) return;
            JsonObject p = value.getAsJsonObject();
            JsonObject e = event(time, "animatio:particle");
            JsonObject particle = new JsonObject(); // ParticleTypes.CODEC: {"type": "<particle id>"}
            particle.addProperty("type", BbmodelLoader.str(p, "effect", ""));
            e.add("particle", particle);
            String locator = BbmodelLoader.str(p, "locator", "");
            if (!locator.isEmpty()) e.addProperty("bone", locator);
            out.add(new Clip.RawEvent(time, e));
        });
        forEachKey(anim.get("timeline"), (time, value) -> {
            if (!value.isJsonPrimitive()) return;
            JsonObject e = event(time, "animatio:custom");
            e.addProperty("id", INSTRUCTION_EVENT);
            e.addProperty("data", value.getAsString());
            out.add(new Clip.RawEvent(time, e));
        });
        if (!out.isEmpty()) LOGGER.debug("GeckoLib model '{}': animation '{}' has {} events", model, clipName, out.size());
        out.sort((a, b) -> Float.compare(a.time(), b.time()));
        return out;
    }

    private interface KeyVisitor {
        void visit(float time, JsonElement value);
    }

    /** {@code {"0.5": value}} or {@code {"0.5": [value, value]}}; keys that are not a time ≥ 0 are skipped. */
    private static void forEachKey(JsonElement keyed, KeyVisitor visitor) {
        if (keyed == null || !keyed.isJsonObject()) return;
        for (Map.Entry<String, JsonElement> e : keyed.getAsJsonObject().entrySet()) {
            float time;
            try {
                time = Float.parseFloat(e.getKey().trim());
            } catch (NumberFormatException ex) {
                continue;
            }
            if (!(time >= 0f) || Float.isInfinite(time)) continue;
            if (e.getValue().isJsonArray()) {
                for (JsonElement v : e.getValue().getAsJsonArray()) visitor.visit(time, v);
            } else {
                visitor.visit(time, e.getValue());
            }
        }
    }

    private static JsonObject event(float time, String type) {
        JsonObject e = new JsonObject();
        e.addProperty("time", time);
        e.addProperty("type", type);
        return e;
    }
}
