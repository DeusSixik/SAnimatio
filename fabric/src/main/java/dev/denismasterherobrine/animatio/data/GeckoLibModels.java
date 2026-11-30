package dev.denismasterherobrine.animatio.data;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.denismasterherobrine.animatio.blockbench.GeoModelLoader;
import dev.denismasterherobrine.animatio.gltf.GltfException;
import dev.denismasterherobrine.animatio.gltf.ModelData;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.Function;

/**
 * GeckoLib models used where GeckoLib keeps them, through a descriptor
 * {@code assets/<ns>/animatio/models/<path>.geckolib.json}:
 * <pre>{@code
 * {
 *   "geo":        "fluid:geo/crawler.geo.json",
 *   "animations": "fluid:animations/crawler.animation.json",
 *   "texture":    "fluid:textures/entities/crawler.png"
 * }
 * }</pre>
 * Every field is optional. Defaults, for model id {@code <ns>:<path>}: geometry {@code <ns>:geo/<path>.geo.json},
 * animations {@code <ns>:animations/<path>.animation.json} (a model may have none), and the first texture that exists
 * of {@code <ns>:textures/entity/<path>.png}, {@code textures/entities/<path>.png}, {@code textures/<path>.png}. A
 * {@code <texture>_glowmask.png} next to the texture is the emissive layer, as with GeckoLib's auto-glowing layer.
 * The files may belong to any namespace, so a resource pack or add-on can animate another mod's GeckoLib assets.
 */
public final class GeckoLibModels {
    private static final Logger LOGGER = LoggerFactory.getLogger("Animatio");
    /** Suffix of descriptor files under {@link ModelPaths#DIRECTORY}. */
    public static final String SUFFIX = ".geckolib.json";
    private static final List<String> TEXTURE_DIRS = List.of("textures/entity/", "textures/entities/", "textures/");

    private GeckoLibModels() {
    }

    /** Where the parts of one GeckoLib model live; {@code texture} is null for an untextured model. */
    public record Files(Identifier geo, Identifier animations, @Nullable Identifier texture, boolean animationsExplicit) {
    }

    /**
     * Resolve a descriptor's file locations.
     *
     * @param model  the model id ({@code <ns>:<path>})
     * @param json   the descriptor file
     * @param exists tells whether a resource exists (used to pick the default texture), or null to skip the texture
     */
    public static Files resolve(Identifier model, byte[] json, @Nullable Function<Identifier, Boolean> exists) {
        String text = new String(json, StandardCharsets.UTF_8).trim();
        JsonObject desc = text.isEmpty() ? new JsonObject() : JsonParser.parseString(text).getAsJsonObject();
        String ns = model.getNamespace(), path = model.getPath();
        Identifier geo = id(desc, "geo", Identifier.fromNamespaceAndPath(ns, "geo/" + path + GeoModelLoader.GEO_SUFFIX));
        Identifier animations = id(desc, "animations", Identifier.fromNamespaceAndPath(ns, "animations/" + path + GeoModelLoader.ANIMATION_SUFFIX));
        Identifier texture = null;
        if (desc.has("texture")) {
            texture = id(desc, "texture", null);
        } else if (exists != null) {
            for (String dir : TEXTURE_DIRS) {
                Identifier candidate = Identifier.fromNamespaceAndPath(ns, dir + path + ".png");
                if (Boolean.TRUE.equals(exists.apply(candidate))) {
                    texture = candidate;
                    break;
                }
            }
        }
        return new Files(geo, animations, texture, desc.has("animations"));
    }

    /**
     * Load the model a descriptor points at.
     *
     * @param geometry load cubes and textures (client); {@code false} loads the skeleton and clips only (server)
     * @param reader   reads a resource, or returns null if it does not exist
     */
    public static ModelData load(String id, Identifier model, byte[] descriptor, boolean geometry,
                                 Function<Identifier, byte @Nullable []> reader) throws GltfException {
        Files files;
        try {
            files = resolve(model, descriptor, geometry ? loc -> reader.apply(loc) != null : null);
        } catch (RuntimeException e) {
            throw new GltfException("Malformed GeckoLib descriptor of '" + id + "': " + e.getMessage(), e);
        }
        byte[] geo = reader.apply(files.geo());
        if (geo == null) throw new GltfException("GeckoLib model '" + id + "': geometry " + files.geo() + " not found");
        byte[] animations = reader.apply(files.animations());
        if (animations == null && files.animationsExplicit()) {
            LOGGER.warn("GeckoLib model '{}': animations {} not found; loading without clips", id, files.animations());
        }
        Identifier texture = files.texture();
        if (geometry && texture == null) {
            LOGGER.warn("GeckoLib model '{}': no texture given and none found under textures/entity, textures/entities or textures", id);
        }
        String textureName = null;
        Function<String, byte[]> resolver = null;
        if (geometry && texture != null) {
            String file = texture.getPath().substring(texture.getPath().lastIndexOf('/') + 1);
            textureName = file;
            String base = file.endsWith(".png") ? file.substring(0, file.length() - 4) : file;
            String glow = base + GeoModelLoader.GLOWMASK_SUFFIX + ".png";
            // the texture, its glowmask, and their animation metadata (.png.mcmeta) next to them
            resolver = name -> name.startsWith(file) || name.startsWith(glow) ? reader.apply(ModelPaths.relative(texture, name)) : null;
        }
        return GeoModelLoader.load(id, geo, animations, textureName, geometry, resolver);
    }

    private static Identifier id(JsonObject desc, String key, @Nullable Identifier fallback) {
        JsonElement e = desc.get(key);
        if (e == null || e.isJsonNull()) return fallback;
        Identifier parsed = Identifier.tryParse(e.getAsString());
        if (parsed == null) throw new IllegalArgumentException("\"" + key + "\" is not a resource location: " + e.getAsString());
        return parsed;
    }
}
