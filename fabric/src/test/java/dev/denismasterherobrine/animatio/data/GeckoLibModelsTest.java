package dev.denismasterherobrine.animatio.data;

import dev.denismasterherobrine.animatio.gltf.GltfException;
import dev.denismasterherobrine.animatio.gltf.ModelData;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** GeckoLib descriptors resolved against an in-memory resource set (no game bootstrap needed). */
class GeckoLibModelsTest {
    private static final String GEO = """
            {"format_version": "1.12.0", "minecraft:geometry": [{
              "description": {"texture_width": 16, "texture_height": 16},
              "bones": [{"name": "body", "pivot": [0, 0, 0], "cubes": [{"origin": [-2, 0, -2], "size": [4, 4, 4], "uv": [0, 0]}]}]}]}
            """;
    private static final String ANIMATIONS = """
            {"animations": {"walk": {"loop": true, "animation_length": 1,
              "bones": {"body": {"rotation": {"0": [0, 0, 0], "1": [0, 90, 0]}}}}}}
            """;

    private static Identifier id(String s) {
        return Identifier.parse(s);
    }

    private static byte[] bytes(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    private final Map<Identifier, byte[]> resources = new HashMap<>();

    private ModelData load(Identifier file, String descriptor, boolean geometry) throws GltfException {
        resources.put(file, bytes(descriptor));
        return ModelPaths.load(ModelPaths.modelId(file).toString(), file, bytes(descriptor), geometry, resources::get);
    }

    /** The dev showcase's gecko_bot, read from {@code src/dev/resources}: descriptor, clips, events, animated textures. */
    @Test
    void devGeckoBotLoads() throws Exception {
        java.nio.file.Path assets = java.nio.file.Path.of("src/dev/resources/assets");
        java.util.function.Function<Identifier, byte[]> reader = loc -> {
            java.nio.file.Path p = assets.resolve(loc.getNamespace()).resolve(loc.getPath());
            try {
                return java.nio.file.Files.exists(p) ? java.nio.file.Files.readAllBytes(p) : null;
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        };
        Identifier file = id("animatio_dev:animatio/models/gecko_bot.geckolib.json");
        ModelData model = ModelPaths.load("animatio_dev:gecko_bot", file, reader.apply(file), true, reader);

        assertEquals(Boolean.TRUE, model.loopHints().get("animation.gecko_bot.idle"));
        assertEquals(Boolean.TRUE, model.loopHints().get("animation.gecko_bot.walk"));
        assertEquals(Boolean.FALSE, model.loopHints().get("animation.gecko_bot.wave"));
        assertEquals(5, model.clip("animation.gecko_bot.wave").rawEvents().size(), "1 sound + 3 particles + 1 instruction");
        assertTrue(model.skeleton().find("antenna_tip") >= 0, "locator kept as a socket node");

        assertEquals(2, model.images().size(), "texture + glowmask");
        var body = model.images().get(0).animation().timeline(64, 128);
        assertEquals(2, body.indices().length);
        assertEquals(74, body.cycle());
        var glow = model.images().get(1).animation().timeline(64, 256);
        assertTrue(glow.interpolate());
        assertEquals(32, glow.cycle());
        assertTrue(model.material(0).isEmissive());
    }

    @Test
    void descriptorFilesMapToModelIds() {
        assertEquals(id("fluid:crawler"), ModelPaths.modelId(id("fluid:animatio/models/crawler.geckolib.json")));
        assertEquals(id("fluid:mobs/walker"), ModelPaths.modelId(id("fluid:animatio/models/mobs/walker.geckolib.json")));
        assertEquals(id("fluid:animatio/models/crawler.geckolib.json"), ModelPaths.geckolib(id("fluid:crawler")));
        assertEquals(id("fluid:crawler"), ModelPaths.modelId(id("fluid:animatio/models/crawler.geo.json")));
    }

    @Test
    void emptyDescriptorUsesGeckoLibsFolders() throws Exception {
        resources.put(id("fluid:geo/crawler.geo.json"), bytes(GEO));
        resources.put(id("fluid:animations/crawler.animation.json"), bytes(ANIMATIONS));
        resources.put(id("fluid:textures/entities/crawler.png"), new byte[]{1});
        resources.put(id("fluid:textures/entities/crawler_glowmask.png"), new byte[]{2});
        ModelData model = load(id("fluid:animatio/models/crawler.geckolib.json"), "{}", true);
        assertNotNull(model.clip("walk"));
        assertEquals(Boolean.TRUE, model.loopHints().get("walk"));
        assertEquals(2, model.images().size(), "texture and glowmask");
        assertEquals("crawler", model.material(0).name());
        assertEquals(1, model.material(0).emissiveImage());
    }

    @Test
    void textureSearchPrefersTexturesEntity() {
        resources.put(id("fluid:textures/entity/crawler.png"), new byte[]{1});
        resources.put(id("fluid:textures/entities/crawler.png"), new byte[]{1});
        GeckoLibModels.Files files = GeckoLibModels.resolve(id("fluid:crawler"), bytes("{}"), loc -> resources.containsKey(loc));
        assertEquals(id("fluid:textures/entity/crawler.png"), files.texture());
        assertEquals(id("fluid:geo/crawler.geo.json"), files.geo());
        assertEquals(id("fluid:animations/crawler.animation.json"), files.animations());
    }

    @Test
    void explicitPathsMayPointAtAnotherNamespace() throws Exception {
        resources.put(id("othermod:geo/entity/beast.geo.json"), bytes(GEO));
        resources.put(id("othermod:animations/entity/beast.animation.json"), bytes(ANIMATIONS));
        resources.put(id("othermod:textures/entity/beast/skin.png"), new byte[]{1});
        ModelData model = load(id("mypack:animatio/models/beast.geckolib.json"), """
                {"geo": "othermod:geo/entity/beast.geo.json",
                 "animations": "othermod:animations/entity/beast.animation.json",
                 "texture": "othermod:textures/entity/beast/skin.png"}
                """, true);
        assertNotNull(model.clip("walk"));
        assertEquals(1, model.images().size());
        assertEquals("skin", model.material(0).name());
    }

    @Test
    void serverSideNeedsNoTexture() throws Exception {
        resources.put(id("fluid:geo/slime.geo.json"), bytes(GEO));
        ModelData model = load(id("fluid:animatio/models/slime.geckolib.json"), "", false);
        assertTrue(model.clips().isEmpty(), "a model without an animation file has no clips");
        assertTrue(model.meshes().isEmpty());
        assertNull(GeckoLibModels.resolve(id("fluid:slime"), bytes(""), null).texture());
    }

    @Test
    void missingGeometryAndBadLocationsFail() {
        assertThrows(GltfException.class, () -> load(id("fluid:animatio/models/ghost.geckolib.json"), "{}", true));
        assertThrows(GltfException.class, () -> load(id("fluid:animatio/models/bad.geckolib.json"), "{\"geo\": \"Not A Location!\"}", true));
    }
}
