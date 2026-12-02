package dev.denismasterherobrine.animatio.blockbench;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.denismasterherobrine.animatio.anim.model.Clip;
import dev.denismasterherobrine.animatio.anim.model.Pose;
import dev.denismasterherobrine.animatio.anim.model.Skeleton;
import dev.denismasterherobrine.animatio.gltf.ModelData;
import org.joml.Quaternionf;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class GeoModelLoaderTest {
    private static final float EPS = 1e-5f;

    /**
     * A GeckoLib block model exported by Blockbench, next to the Java block model Blockbench converted it to: the
     * Java model's cube coordinates are the Blockbench ones shifted by 8 px, and its UVs are the Bedrock UVs over 4
     * (64 px texture, 16 UV units).
     */
    private static final String CRANK_GEO = """
            {"format_version": "1.12.0", "minecraft:geometry": [{
              "description": {"identifier": "geometry.crank", "texture_width": 64, "texture_height": 64},
              "bones": [
                {"name": "bone", "pivot": [0, 0, 0], "rotation": [0, -90, 0], "cubes": [
                  {"origin": [-7, 0, -7], "size": [14, 8, 14], "uv": {
                    "north": {"uv": [14, 0], "uv_size": [14, 8]}, "east": {"uv": [14, 8], "uv_size": [14, 8]},
                    "south": {"uv": [14, 16], "uv_size": [14, 8]}, "west": {"uv": [14, 24], "uv_size": [14, 8]},
                    "up": {"uv": [0, 0], "uv_size": [14, 14]}, "down": {"uv": [0, 28], "uv_size": [14, -14]}}},
                  {"origin": [2, 0, -6], "size": [6, 12, 6], "uv": {
                    "north": {"uv": [28, 9], "uv_size": [6, 12]}, "up": {"uv": [21, 32], "uv_size": [6, 6]},
                    "down": {"uv": [27, 39], "uv_size": [6, -6]}}}
                ]},
                {"name": "handcrank", "parent": "bone", "pivot": [0.5, 6.5, 7], "cubes": [
                  {"origin": [-5.5, 5.5, 7], "size": [7, 2, 1], "pivot": [0.5, 6.5, 7], "rotation": [0, 0, 45], "uv": [2, 44]}
                ], "locators": {"tip": [1, 2, 3]}}
              ]}]}
            """;

    private static final String CRANK_ANIMATIONS = """
            {"format_version": "1.8.0", "animations": {
              "idle": {"loop": true},
              "spin": {"animation_length": 0.96, "bones": {"handcrank": {"rotation": {
                "0.0": {"vector": [0, 0, 0]}, "0.96": {"vector": [0, 0, 360]}}}}}
            }, "geckolib_format_version": 2}
            """;

    private static ModelData crank() throws Exception {
        return GeoModelLoader.load("crank", CRANK_GEO.getBytes(StandardCharsets.UTF_8), CRANK_ANIMATIONS.getBytes(StandardCharsets.UTF_8),
                null, true, null);
    }

    private static JsonObject element(JsonObject project, String uuid) {
        for (var e : project.getAsJsonArray("elements")) {
            if (e.getAsJsonObject().get("uuid").getAsString().equals(uuid)) return e.getAsJsonObject();
        }
        throw new AssertionError("no element " + uuid);
    }

    private static float[] floats(JsonArray a) {
        float[] out = new float[a.size()];
        for (int i = 0; i < out.length; i++) out[i] = a.get(i).getAsFloat();
        return out;
    }

    private static float[] uv(JsonObject cube, String face) {
        return floats(cube.getAsJsonObject("faces").getAsJsonObject(face).getAsJsonArray("uv"));
    }

    // ------------------------------------------------------------------ geometry

    @Test
    void perFaceCubesMatchBlockbenchsJavaConversion() {
        JsonObject project = GeoModelLoader.toProject("crank", JsonParser.parseString(CRANK_GEO).getAsJsonObject(), "crank.png");
        JsonObject base = element(project, "cube:bone:0");
        // Java model: from [1, 0, 1] to [15, 8, 15] → Blockbench coordinates minus 8 px
        assertArrayEquals(new float[]{-7, 0, -7}, floats(base.getAsJsonArray("from")), EPS);
        assertArrayEquals(new float[]{7, 8, 7}, floats(base.getAsJsonArray("to")), EPS);
        // Java UVs × 4: north [3.5, 0, 7, 2], east [3.5, 2, 7, 4], up [3.5, 3.5, 0, 0], down [3.5, 3.5, 0, 7]
        assertArrayEquals(new float[]{14, 0, 28, 8}, uv(base, "north"), EPS);
        assertArrayEquals(new float[]{14, 8, 28, 16}, uv(base, "east"), EPS);
        assertArrayEquals(new float[]{14, 14, 0, 0}, uv(base, "up"), EPS);
        assertArrayEquals(new float[]{14, 14, 0, 28}, uv(base, "down"), EPS);
        assertFalse(base.get("box_uv").getAsBoolean());

        JsonObject post = element(project, "cube:bone:1");
        // Java model: from [0, 0, 2] to [6, 12, 8]; X mirrored through the box
        assertArrayEquals(new float[]{-8, 0, -6}, floats(post.getAsJsonArray("from")), EPS);
        assertArrayEquals(new float[]{-2, 12, 0}, floats(post.getAsJsonArray("to")), EPS);
        assertArrayEquals(new float[]{28, 9, 34, 21}, uv(post, "north"), EPS);
        assertArrayEquals(new float[]{27, 38, 21, 32}, uv(post, "up"), EPS);
        assertArrayEquals(new float[]{33, 33, 27, 39}, uv(post, "down"), EPS);
        assertFalse(post.getAsJsonObject("faces").has("east"), "faces the file omits are not drawn");
    }

    @Test
    void cubePivotAndRotationAreMirroredOnX() {
        JsonObject project = GeoModelLoader.toProject("crank", JsonParser.parseString(CRANK_GEO).getAsJsonObject(), null);
        JsonObject handle = element(project, "cube:handcrank:0");
        assertArrayEquals(new float[]{-0.5f, 6.5f, 7}, floats(handle.getAsJsonArray("origin")), EPS);
        assertArrayEquals(new float[]{0, 0, 45}, floats(handle.getAsJsonArray("rotation")), EPS);
        assertArrayEquals(new float[]{-1.5f, 5.5f, 7}, floats(handle.getAsJsonArray("from")), EPS);
        assertTrue(handle.get("box_uv").getAsBoolean());
    }

    @Test
    void boxUvUnfoldsLikeBlockbench() {
        // size 4 x 8 x 2 at offset (10, 20); faces: north, east, south, west, up, down
        float[][] r = GeoModelLoader.boxUv(new float[]{4, 8, 2}, new float[]{10, 20}, false);
        assertArrayEquals(new float[]{12, 22, 16, 30}, r[0], EPS);
        assertArrayEquals(new float[]{10, 22, 12, 30}, r[1], EPS);
        assertArrayEquals(new float[]{18, 22, 22, 30}, r[2], EPS);
        assertArrayEquals(new float[]{16, 22, 18, 30}, r[3], EPS);
        assertArrayEquals(new float[]{16, 22, 12, 20}, r[4], EPS);
        assertArrayEquals(new float[]{20, 20, 16, 22}, r[5], EPS);

        float[][] m = GeoModelLoader.boxUv(new float[]{4, 8, 2}, new float[]{10, 20}, true);
        assertArrayEquals(new float[]{16, 22, 12, 30}, m[0], EPS, "mirrored faces run right to left");
        assertArrayEquals(new float[]{18, 22, 16, 30}, m[1], EPS, "east takes the mirrored west rectangle");
        assertArrayEquals(new float[]{12, 22, 10, 30}, m[3], EPS, "west takes the mirrored east rectangle");

        // sizes are floored for box UV
        assertArrayEquals(r[0], GeoModelLoader.boxUv(new float[]{4.5f, 8.9f, 2.2f}, new float[]{10, 20}, false)[0], EPS);
    }

    @Test
    void bonesBecomeNodesWithMirroredPivots() throws Exception {
        String geo = """
                {"format_version": "1.12.0", "minecraft:geometry": [{"description": {"texture_width": 16, "texture_height": 16},
                  "bones": [{"name": "body", "pivot": [0, 8, 0]},
                            {"name": "arm", "parent": "body", "pivot": [4, 12, -2], "rotation": [10, 20, 30],
                             "locators": {"hand": {"offset": [6, 10, -2], "rotation": [0, 0, 0]}}}]}]}
                """;
        ModelData model = GeoModelLoader.load("arm", geo.getBytes(StandardCharsets.UTF_8), null, null, false, null);
        Skeleton sk = model.skeleton();
        int body = sk.find("body"), arm = sk.find("arm"), hand = sk.find("hand");
        assertEquals(0, sk.parent(body));
        assertEquals(body, sk.parent(arm));
        assertEquals(arm, sk.parent(hand), "locators become child bones");
        // arm pivot (-4, 12, -2) relative to body (0, 8, 0), in blocks
        assertEquals(-4f / 16f, sk.restT()[arm * 3], EPS);
        assertEquals(4f / 16f, sk.restT()[arm * 3 + 1], EPS);
        assertEquals(-2f / 16f, sk.restT()[arm * 3 + 2], EPS);
        Quaternionf expected = BbmodelLoader.euler(-10, -20, 30, new Quaternionf());
        assertEquals(expected.x, sk.restR()[arm * 4], EPS);
        assertEquals(expected.y, sk.restR()[arm * 4 + 1], EPS);
        assertEquals(expected.z, sk.restR()[arm * 4 + 2], EPS);
        assertEquals(expected.w, sk.restR()[arm * 4 + 3], EPS);
        // hand (-6, 10, -2) relative to the arm (-4, 12, -2)
        assertEquals(-2f / 16f, sk.restT()[hand * 3], EPS);
        assertEquals(-2f / 16f, sk.restT()[hand * 3 + 1], EPS);
    }

    @Test
    void crankModelLoadsWithMeshesAndSockets() throws Exception {
        ModelData model = crank();
        assertEquals(1, model.meshes().size(), "untextured faces share one mesh");
        assertTrue(model.skeleton().find("tip") > 0);
        // 6 + 3 + 6 faces of 4 corners
        assertEquals((6 + 3 + 6) * 4, model.meshes().getFirst().vertexCount());
    }

    @Test
    void glowmaskBecomesTheEmissiveTexture() throws Exception {
        Map<String, byte[]> files = Map.of("crank.png", new byte[]{1}, "crank_glowmask.png", new byte[]{2});
        ModelData model = GeoModelLoader.load("crank", "geo/crank.geo.json", CRANK_GEO.getBytes(StandardCharsets.UTF_8), true, files::get);
        assertEquals(2, model.images().size());
        assertEquals(1, model.material(0).emissiveImage());
        assertTrue(model.material(0).isEmissive());
        assertEquals("crank", model.material(0).name());
    }

    @Test
    void mcmetaNextToATextureAnimatesIt() throws Exception {
        Map<String, byte[]> files = Map.of(
                "crank.png", new byte[]{1},
                "crank.png.mcmeta", "{\"animation\":{\"frametime\":3}}".getBytes(StandardCharsets.UTF_8),
                "crank_glowmask.png", new byte[]{2},
                "crank_glowmask.png.mcmeta", "{\"animation\":{\"interpolate\":true}}".getBytes(StandardCharsets.UTF_8));
        ModelData model = GeoModelLoader.load("crank", "geo/crank.geo.json", CRANK_GEO.getBytes(StandardCharsets.UTF_8), true, files::get);
        assertNotNull(model.images().get(0).animation());
        assertEquals(3, model.images().get(0).animation().defaultFrameTime());
        assertTrue(model.images().get(1).animation().interpolate());
    }

    @Test
    void textureWithoutOrWithBrokenMcmetaIsStill() throws Exception {
        Map<String, byte[]> files = Map.of("crank.png", new byte[]{1}, "crank_glowmask.png", new byte[]{2},
                "crank_glowmask.png.mcmeta", "{not json".getBytes(StandardCharsets.UTF_8));
        ModelData model = GeoModelLoader.load("crank", "geo/crank.geo.json", CRANK_GEO.getBytes(StandardCharsets.UTF_8), true, files::get);
        assertEquals(null, model.images().get(0).animation());
        assertEquals(null, model.images().get(1).animation());
    }

    // ------------------------------------------------------------------ animations

    @Test
    void crankSpinsAboutZAndLoopHintsFollowTheFile() throws Exception {
        ModelData model = crank();
        Clip spin = model.clip("spin"), idle = model.clip("idle");
        assertNotNull(spin);
        assertNotNull(idle);
        assertEquals(0.96f, spin.duration(), EPS);
        assertEquals(Boolean.FALSE, model.loopHints().get("spin"));
        assertEquals(Boolean.TRUE, model.loopHints().get("idle"));
        Skeleton sk = model.skeleton();
        int crank = sk.find("handcrank");
        Pose pose = new Pose(sk);
        pose.setRest(sk);
        spin.sample(0.24f, pose);
        Quaternionf expected = new Quaternionf().rotationZ((float) Math.toRadians(90));
        assertEquals(expected.z, pose.r[crank * 4 + 2], 1e-4f);
        assertEquals(expected.w, pose.r[crank * 4 + 3], 1e-4f);
    }

    @Test
    void rotationAndPositionUseBedrockAxes() throws Exception {
        String geo = """
                {"format_version": "1.12.0", "minecraft:geometry": [{"bones": [{"name": "b", "pivot": [2, 4, 6]}]}]}
                """;
        String anims = """
                {"animations": {"pose": {"bones": {"b": {"rotation": [30, 20, 10], "position": [2, 3, 4]}}}}}
                """;
        ModelData model = GeoModelLoader.load("b", geo.getBytes(StandardCharsets.UTF_8), anims.getBytes(StandardCharsets.UTF_8), null, false, null);
        Skeleton sk = model.skeleton();
        int b = sk.find("b");
        Pose pose = new Pose(sk);
        pose.setRest(sk);
        model.clip("pose").sample(0f, pose);
        Quaternionf expected = BbmodelLoader.euler(-30, -20, 10, new Quaternionf());
        assertEquals(expected.x, pose.r[b * 4], 1e-4f);
        assertEquals(expected.y, pose.r[b * 4 + 1], 1e-4f);
        assertEquals(expected.z, pose.r[b * 4 + 2], 1e-4f);
        assertEquals(expected.w, pose.r[b * 4 + 3], 1e-4f);
        // pivot (-2, 4, 6) plus the offset (-2, 3, 4), in blocks
        assertEquals(-4f / 16f, pose.t[b * 3], 1e-5f);
        assertEquals(7f / 16f, pose.t[b * 3 + 1], 1e-5f);
        assertEquals(10f / 16f, pose.t[b * 3 + 2], 1e-5f);
        assertEquals(0f, model.clip("pose").duration(), EPS, "a single keyframe at 0 is a static pose");
    }

    private static GeoAnimator animator(String channels) {
        return GeoAnimator.parse(JsonParser.parseString(channels).getAsJsonObject(), "test");
    }

    @Test
    void easingAppliesToTheTransitionIntoItsKeyframe() {
        GeoAnimator a = animator("""
                {"rotation": {"0": [0, 0, 0], "1": {"vector": [0, 0, 100], "easing": "easeInQuad"},
                              "2": {"vector": [0, 0, 0], "easing": "easeOutElastic", "easingArgs": [2]}}}
                """);
        assertEquals(25.0, a.value(GeoAnimator.ROTATION, 2, 0.5), 1e-9);
        assertEquals(100.0, a.value(GeoAnimator.ROTATION, 2, 1.0), 1e-9);
        // easeOut(elastic(2)) at p = 0.3: 1 - (1 - cos³((1 - p)π/2)·cos((1 - p)·2π))
        double p = 0.3, f = 1 - Math.pow(Math.cos((1 - p) * Math.PI / 2), 3) * Math.cos((1 - p) * 2 * Math.PI);
        assertEquals(100 + (0 - 100) * (1 - f), a.value(GeoAnimator.ROTATION, 2, 1.3), 1e-9);
        assertEquals(0.0, a.value(GeoAnimator.ROTATION, 2, 5.0), 1e-9, "the last value holds");
        assertEquals(2.0, a.lastKeyTime(), 1e-9);
    }

    @Test
    void firstKeyframeHoldsBeforeItsTime() {
        GeoAnimator a = animator("""
                {"position": {"0.5": [0, 0, 10], "1.5": [0, 0, 20]}}
                """);
        assertEquals(10.0, a.value(GeoAnimator.POSITION, 2, 0.2), 1e-9);
        assertEquals(15.0, a.value(GeoAnimator.POSITION, 2, 1.0), 1e-9);
    }

    @Test
    void preAndPostMakeADiscontinuity() {
        GeoAnimator a = animator("""
                {"rotation": {"0": [0, 0, 0], "1": {"pre": [10, 0, 0], "post": [50, 0, 0]}}}
                """);
        assertEquals(10.0 * 0.5 / 0.999, a.value(GeoAnimator.ROTATION, 0, 0.5), 1e-9);
        assertEquals(50.0, a.value(GeoAnimator.ROTATION, 0, 1.0), 1e-9);
        assertEquals(50.0, a.value(GeoAnimator.ROTATION, 0, 3.0), 1e-9);
    }

    @Test
    void catmullRomUsesTheNeighbouringKeyframes() {
        GeoAnimator a = animator("""
                {"rotation": {"0": [0, 0, 0], "1": {"vector": [0, 0, 10], "easing": "catmullrom"},
                              "2": {"vector": [0, 0, 30], "easing": "catmullrom"}}}
                """);
        // transition into 2: p0 = end of transition 1 (10), p1 = 10, p2 = 30, p3 = 30 (last)
        assertEquals(GeoEasing.catmullRom(0.5, 10, 10, 30, 30), a.value(GeoAnimator.ROTATION, 2, 1.5), 1e-9);
        assertEquals(20.0, GeoEasing.catmullRom(0.5, 10, 10, 30, 30), 1e-9);
    }

    @Test
    void molangValuesFollowAnimTime() {
        GeoAnimator a = animator("""
                {"scale": {"0": ["1", "query.anim_time * 10", 1], "2": [1, 1, 1]}}
                """);
        assertEquals(1.0, a.value(GeoAnimator.SCALE, 0, 1.0), 1e-9);
        // transition 0 → 2 s from (t·10 at t) to 1, halfway
        assertEquals(10.0 + (1 - 10.0) * 0.5, a.value(GeoAnimator.SCALE, 1, 1.0), 1e-9);
    }

    @Test
    void easingCurvesMatchGeckoLib() {
        assertEquals(0.25, GeoEasing.of("easeInQuad", null).applyAsDouble(0.5), 1e-12);
        assertEquals(0.75, GeoEasing.of("EASEOUTQUAD", null).applyAsDouble(0.5), 1e-12);
        assertEquals(0.5, GeoEasing.of("easeInOutCubic", null).applyAsDouble(0.5), 1e-12);
        assertEquals(Math.pow(0.5, 4), GeoEasing.of("easeInQuint", null).applyAsDouble(0.5), 1e-12, "GeckoLib's quint-as-quart");
        assertEquals(1 - Math.pow(0.5, 5), GeoEasing.of("easeOutQuint", null).applyAsDouble(0.5), 1e-12);
        double s = 1.70158 * 2;
        assertEquals(0.25 * ((s + 1) * 0.5 - s), GeoEasing.of("easeInBack", 2.0).applyAsDouble(0.5), 1e-12);
        assertEquals(0.0, GeoEasing.of("step", null).applyAsDouble(0.25), 1e-12);
        assertEquals(0.5, GeoEasing.of("step", null).applyAsDouble(0.75), 1e-12);
        assertEquals(0.5, GeoEasing.of("step", 4.0).applyAsDouble(0.6), 1e-12);
        assertEquals(0.5, GeoEasing.of("step", 4.0).applyAsDouble(0.75), 1e-12, "GeckoLib never lands on the last border");
        assertEquals(1.0, GeoEasing.of("easeOutBounce", null).applyAsDouble(1.0), 1e-6);
        assertEquals(0.3, GeoEasing.of("noSuchEasing", null).applyAsDouble(0.3), 1e-12);
    }

    @Test
    void effectKeyframesBecomeClipEvents() throws Exception {
        String geo = """
                {"format_version": "1.12.0", "minecraft:geometry": [{"bones": [{"name": "head", "pivot": [0, 24, 0]}]}]}
                """;
        String anims = """
                {"animations": {"roar": {"animation_length": 2, "loop": "hold_on_last_frame",
                  "sound_effects": {"0.5": {"effect": "mymod:roar"}},
                  "particle_effects": {"0.25": {"effect": "minecraft:flame", "locator": "head"}},
                  "timeline": {"1.0": "v.x = 1;"},
                  "bones": {"head": {"rotation": {"0": [0, 0, 0], "1": [20, 0, 0]}}}}}}
                """;
        ModelData model = GeoModelLoader.load("roar", geo.getBytes(StandardCharsets.UTF_8), anims.getBytes(StandardCharsets.UTF_8), null, false, null);
        Clip roar = model.clip("roar");
        assertEquals(2f, roar.duration(), EPS, "animation_length beats the last keyframe");
        assertEquals(Boolean.FALSE, model.loopHints().get("roar"));
        List<Clip.RawEvent> events = roar.rawEvents();
        assertEquals(3, events.size());
        assertEquals(0.25f, events.get(0).time(), EPS);
        assertEquals("animatio:particle", events.get(0).data().get("type").getAsString());
        assertEquals("minecraft:flame", events.get(0).data().getAsJsonObject("particle").get("type").getAsString());
        assertEquals("head", events.get(0).data().get("bone").getAsString());
        assertEquals("animatio:sound", events.get(1).data().get("type").getAsString());
        assertEquals("mymod:roar", events.get(1).data().get("sound").getAsString());
        assertEquals("animatio:custom", events.get(2).data().get("type").getAsString());
        assertEquals(GeoAnimations.INSTRUCTION_EVENT, events.get(2).data().get("id").getAsString());
        assertEquals("v.x = 1;", events.get(2).data().get("data").getAsString());
    }

    // ------------------------------------------------------------------ real files (opt-in)

    /**
     * Loads every {@code geo/*.geo.json} with its {@code animations/*.animation.json} under the asset folders listed
     * in the environment variable {@code ANIMATIO_GECKOLIB_SAMPLES} (separated by the path separator). Skipped when
     * it is not set; the files are third-party and not part of the repository.
     */
    @Test
    void realGeckoLibAssetsLoad() throws IOException {
        String env = System.getenv("ANIMATIO_GECKOLIB_SAMPLES");
        assumeTrue(env != null && !env.isBlank(), "ANIMATIO_GECKOLIB_SAMPLES is not set");
        List<String> failures = new ArrayList<>();
        int models = 0, clips = 0;
        for (String dir : env.split(java.io.File.pathSeparator)) {
            Path assets = Path.of(dir.trim());
            Path geoDir = assets.resolve("geo");
            if (!Files.isDirectory(geoDir)) continue;
            try (Stream<Path> files = Files.list(geoDir)) {
                for (Path geo : files.filter(p -> p.toString().endsWith(GeoModelLoader.GEO_SUFFIX)).toList()) {
                    String base = geo.getFileName().toString().replace(GeoModelLoader.GEO_SUFFIX, "");
                    Path anim = assets.resolve("animations").resolve(base + GeoModelLoader.ANIMATION_SUFFIX);
                    try {
                        ModelData model = GeoModelLoader.load(base, Files.readAllBytes(geo), Files.exists(anim) ? Files.readAllBytes(anim) : null,
                                null, true, null);
                        assertFalse(model.meshes().isEmpty(), base + " has geometry");
                        models++;
                        clips += model.clips().size();
                    } catch (Exception | AssertionError e) {
                        failures.add(base + ": " + e);
                    }
                }
            }
        }
        assertTrue(failures.isEmpty(), "failed: " + failures);
        assumeTrue(models > 0, "no models found under " + env);
        System.out.println("GeckoLib samples: " + models + " models, " + clips + " clips");
    }
}
