package dev.denismasterherobrine.animatio.blockbench;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import dev.denismasterherobrine.animatio.gltf.GltfException;
import dev.denismasterherobrine.animatio.gltf.ImageData;
import dev.denismasterherobrine.animatio.gltf.MaterialData;
import dev.denismasterherobrine.animatio.api.playback.TransitionConfig;
import dev.denismasterherobrine.animatio.gltf.ModelData;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Loads GeckoLib models: Bedrock geometry ({@code .geo.json}, format 1.12+) with its GeckoLib animations
 * ({@code .animation.json}) and texture.
 * <p>
 * The geometry is converted into a Blockbench project exactly the way Blockbench's own Bedrock importer does, and then
 * baked by {@link BbmodelLoader}, so cubes, pivots, UVs and the model's orientation match what the author saw in
 * Blockbench:
 * <ul>
 *     <li>Bedrock mirrors the X axis: a bone pivot {@code (x, y, z)} becomes {@code (-x, y, z)}, a rotation
 *     {@code (rx, ry, rz)} becomes {@code (-rx, -ry, rz)}, and a cube at {@code origin} with {@code size} spans
 *     {@code from = (-(origin.x + size.x), origin.y, origin.z)} to {@code from + size};</li>
 *     <li>box UV ({@code "uv": [u, v]}) is unfolded with Blockbench's layout (sizes floored, {@code mirror} flips
 *     every face and swaps east/west); per-face UV ({@code "uv": {"north": {"uv", "uv_size"}}}) maps to the
 *     rectangle {@code [u, v, u + w, v + h]}, with the corners of {@code up} and {@code down} swapped;</li>
 *     <li>{@code inflate} and {@code mirror} fall back to the bone's value; locators become bones (sockets).</li>
 * </ul>
 * Animations follow GeckoLib's runtime semantics (see {@link GeoAnimator}), not Blockbench's preview, since the
 * in-game look is what a GeckoLib author tuned. A {@code <texture>_glowmask.png} next to the texture becomes the
 * emissive layer, like GeckoLib's {@code AutoGlowingGeoLayer}.
 * <p>
 * Not supported: {@code poly_mesh} and {@code texture_meshes} (logged), {@code material_instance}, Molang queries
 * other than {@code query.anim_time} / {@code query.life_time} (they evaluate to 0, as unknown queries do in Molang).
 */
public final class GeoModelLoader {
    private static final Logger LOGGER = LoggerFactory.getLogger("Animatio");
    /** Suffix of GeckoLib geometry files. */
    public static final String GEO_SUFFIX = ".geo.json";
    /** Suffix of GeckoLib animation files. */
    public static final String ANIMATION_SUFFIX = ".animation.json";
    /** Suffix GeckoLib's auto-glowing layer appends to the texture name. */
    public static final String GLOWMASK_SUFFIX = "_glowmask";
    /**
     * Id of the custom event a GeckoLib {@code timeline} (instruction) keyframe becomes; the event's data is the
     * instruction text. Register a handler for it with {@code AnimatioApi.registerEventHandler}.
     */
    public static final String INSTRUCTION_EVENT = GeoAnimations.INSTRUCTION_EVENT;

    private static final String[] FACES = {"north", "east", "south", "west", "up", "down"};
    /** Blockbench's tolerance when flooring cube sizes for box UV. */
    private static final float EPSILON = 0.0001f;

    private GeoModelLoader() {
    }

    /** True if {@code fileName} is a GeckoLib geometry file. */
    public static boolean isGeo(String fileName) {
        return fileName.endsWith(GEO_SUFFIX);
    }

    /**
     * Load a geometry file with the files GeckoLib keeps next to it by convention of this loader:
     * {@code <base>.animation.json} (optional) and {@code <base>.png} (optional), read through {@code resolver}.
     *
     * @param fileName name or path of the {@code .geo.json} file; its base name selects the companion files
     * @param geometry load cubes, materials and textures; {@code false} loads only the skeleton and clips (server)
     * @param resolver reads a file next to the model by relative name, or null
     */
    public static ModelData load(String name, String fileName, byte[] geo, boolean geometry,
                                 @Nullable Function<String, byte[]> resolver) throws GltfException {
        String file = fileName.substring(fileName.lastIndexOf('/') + 1);
        String base = file.endsWith(GEO_SUFFIX) ? file.substring(0, file.length() - GEO_SUFFIX.length()) : file;
        byte[] animations = resolver != null ? resolver.apply(base + ANIMATION_SUFFIX) : null;
        String texture = geometry ? base + ".png" : null;
        return load(name, geo, animations, texture, geometry, resolver);
    }

    /**
     * Load a GeckoLib model from its parts.
     *
     * @param geo        the {@code .geo.json} file
     * @param animations the {@code .animation.json} file, or null for a model without clips
     * @param texture    file name of the texture, resolved through {@code resolver}; null for an untextured model
     * @param geometry   load cubes, materials and textures; {@code false} loads only the skeleton and clips
     * @param resolver   reads the texture (and its glowmask) by name, or null
     */
    public static ModelData load(String name, byte[] geo, byte @Nullable [] animations, @Nullable String texture, boolean geometry,
                                 @Nullable Function<String, byte[]> resolver) throws GltfException {
        JsonObject project;
        try {
            JsonObject root = JsonParser.parseString(new String(geo, StandardCharsets.UTF_8)).getAsJsonObject();
            project = toProject(name, root, geometry ? texture : null);
        } catch (RuntimeException e) {
            throw new GltfException("Malformed GeckoLib geometry '" + name + "': " + e, e);
        }
        BbmodelLoader.ClipSource clips = null;
        if (animations != null) {
            JsonObject anims;
            try {
                anims = JsonParser.parseString(new String(animations, StandardCharsets.UTF_8)).getAsJsonObject();
            } catch (RuntimeException e) {
                throw new GltfException("Malformed GeckoLib animations of '" + name + "': " + e, e);
            }
            clips = (nodes, skeleton, out, loops) -> GeoAnimations.build(name, anims, nodes, skeleton, out, loops);
        }
        ModelData model = BbmodelLoader.load(name, project, geometry, resolver, clips);
        if (geometry && texture != null && resolver != null) model = withGlowmask(model, texture, resolver);
        // GeckoLib's controllers move to a new animation's first frame over 4 ticks and only then play it
        return new ModelData(model.name(), model.skeleton(), model.clips(), model.meshes(), model.materials(), model.images(),
                model.paletteNodes(), model.paletteInverseBind(), model.jointBounds(), model.cameras(), model.lights(),
                model.loopHints(), TransitionConfig.GECKOLIB);
    }

    // ------------------------------------------------------------------ geometry → Blockbench project

    /**
     * Convert Bedrock geometry into a project in the {@code .bbmodel} layout {@link BbmodelLoader} reads.
     *
     * @param texture texture file name for every face, or null (faces stay untextured)
     */
    static JsonObject toProject(String name, JsonObject root, @Nullable String texture) {
        JsonObject geometry = firstGeometry(name, root);
        JsonObject description = geometry.has("description") ? geometry.getAsJsonObject("description") : new JsonObject();
        float textureWidth = BbmodelLoader.num(description, "texture_width", 16f);
        float textureHeight = BbmodelLoader.num(description, "texture_height", 16f);

        JsonObject project = new JsonObject();
        JsonObject meta = new JsonObject();
        meta.addProperty("format_version", "4.10");
        meta.addProperty("model_format", "bedrock");
        project.add("meta", meta);
        JsonObject resolution = new JsonObject();
        resolution.addProperty("width", textureWidth);
        resolution.addProperty("height", textureHeight);
        project.add("resolution", resolution);
        JsonArray textures = new JsonArray();
        if (texture != null) {
            JsonObject tex = new JsonObject();
            tex.addProperty("name", texture);
            tex.addProperty("uuid", "texture");
            tex.addProperty("uv_width", textureWidth);
            tex.addProperty("uv_height", textureHeight);
            textures.add(tex);
        }
        project.add("textures", textures);

        // bones by name, children in file order; a bone whose parent is missing hangs off the model root
        Map<String, JsonObject> bones = new LinkedHashMap<>();
        for (JsonElement e : array(geometry, "bones")) {
            if (!e.isJsonObject()) continue;
            JsonObject bone = e.getAsJsonObject();
            String boneName = BbmodelLoader.str(bone, "name", "bone_" + bones.size());
            if (bones.putIfAbsent(boneName, bone) != null) {
                LOGGER.warn("GeckoLib model '{}': duplicate bone '{}' ignored", name, boneName);
            }
        }
        Map<String, List<String>> children = new LinkedHashMap<>();
        List<String> roots = new ArrayList<>();
        for (Map.Entry<String, JsonObject> e : bones.entrySet()) {
            String parent = BbmodelLoader.str(e.getValue(), "parent", "");
            if (!parent.isEmpty() && bones.containsKey(parent) && !parent.equals(e.getKey())) {
                children.computeIfAbsent(parent, k -> new ArrayList<>()).add(e.getKey());
            } else {
                if (!parent.isEmpty()) LOGGER.warn("GeckoLib model '{}': bone '{}' has unknown parent '{}'", name, e.getKey(), parent);
                roots.add(e.getKey());
            }
        }

        JsonArray elements = new JsonArray();
        JsonArray outliner = new JsonArray();
        for (String boneName : roots) outliner.add(group(name, boneName, bones, children, elements, new java.util.HashSet<>()));
        project.add("elements", elements);
        project.add("outliner", outliner);
        project.add("animations", new JsonArray());
        return project;
    }

    /** Uuid under which {@link #toProject} stores a bone, for looking its node up after loading. */
    static String boneUuid(String boneName) {
        return "bone:" + boneName;
    }

    private static JsonObject firstGeometry(String name, JsonObject root) {
        JsonElement list = root.get("minecraft:geometry");
        if (list != null && list.isJsonArray() && !list.getAsJsonArray().isEmpty()) {
            if (list.getAsJsonArray().size() > 1) {
                LOGGER.warn("GeckoLib model '{}': the file holds {} geometries; using the first", name, list.getAsJsonArray().size());
            }
            return list.getAsJsonArray().get(0).getAsJsonObject();
        }
        // format 1.8.0: {"geometry.name": {"bones": [...]}}
        for (Map.Entry<String, JsonElement> e : root.entrySet()) {
            if (e.getKey().startsWith("geometry.") && e.getValue().isJsonObject()) return e.getValue().getAsJsonObject();
        }
        throw new IllegalArgumentException("no minecraft:geometry");
    }

    private static JsonObject group(String model, String boneName, Map<String, JsonObject> bones, Map<String, List<String>> children,
                                    JsonArray elements, java.util.Set<String> path) {
        JsonObject bone = bones.get(boneName);
        path.add(boneName);
        float[] pivot = BbmodelLoader.vec(bone, "pivot", new float[3]);
        float[] rotation = BbmodelLoader.vec(bone, "rotation", new float[3]);
        boolean mirror = BbmodelLoader.bool(bone, "mirror", false);
        float inflate = BbmodelLoader.num(bone, "inflate", 0f);

        JsonObject group = new JsonObject();
        group.addProperty("name", boneName);
        group.addProperty("uuid", boneUuid(boneName));
        group.add("origin", json(-pivot[0], pivot[1], pivot[2]));
        group.add("rotation", json(-rotation[0], -rotation[1], rotation[2]));
        JsonArray kids = new JsonArray();

        int index = 0;
        for (JsonElement ce : array(bone, "cubes")) {
            if (!ce.isJsonObject()) continue;
            String uuid = "cube:" + boneName + ":" + index++;
            elements.add(cube(ce.getAsJsonObject(), uuid, boneName, mirror, inflate));
            kids.add(uuid);
        }
        JsonElement locators = bone.get("locators");
        if (locators != null && locators.isJsonObject()) {
            for (Map.Entry<String, JsonElement> e : locators.getAsJsonObject().entrySet()) {
                String uuid = "locator:" + boneName + ":" + e.getKey();
                elements.add(locator(e.getKey(), e.getValue(), uuid));
                kids.add(uuid);
            }
        }
        if (bone.has("poly_mesh")) LOGGER.warn("GeckoLib model '{}': poly_mesh of bone '{}' is not supported", model, boneName);
        if (bone.has("texture_meshes")) LOGGER.warn("GeckoLib model '{}': texture_meshes of bone '{}' are not supported", model, boneName);

        for (String child : children.getOrDefault(boneName, List.of())) {
            if (path.contains(child)) {
                LOGGER.warn("GeckoLib model '{}': bone '{}' is its own ancestor; cycle cut", model, child);
                continue;
            }
            kids.add(group(model, child, bones, children, elements, path));
        }
        path.remove(boneName);
        group.add("children", kids);
        return group;
    }

    /**
     * One Bedrock cube as a Blockbench cube element ({@code parseCube} of Blockbench's Bedrock codec).
     *
     * @param boneMirror  the bone's {@code mirror}, used when the cube has none
     * @param boneInflate the bone's {@code inflate}, used when the cube has none
     */
    static JsonObject cube(JsonObject c, String uuid, String boneName, boolean boneMirror, float boneInflate) {
        float[] origin = BbmodelLoader.vec(c, "origin", new float[3]);
        float[] size = BbmodelLoader.vec(c, "size", new float[3]);
        float[] pivot = BbmodelLoader.vec(c, "pivot", new float[3]);
        float[] rotation = BbmodelLoader.vec(c, "rotation", new float[3]);
        boolean mirror = c.has("mirror") ? BbmodelLoader.bool(c, "mirror", false) : boneMirror;
        float inflate = c.has("inflate") ? BbmodelLoader.num(c, "inflate", 0f) : boneInflate;

        float fromX = -(origin[0] + size[0]);
        JsonObject el = new JsonObject();
        el.addProperty("type", "cube");
        el.addProperty("name", boneName);
        el.addProperty("uuid", uuid);
        el.add("from", json(fromX, origin[1], origin[2]));
        el.add("to", json(fromX + size[0], origin[1] + size[1], origin[2] + size[2]));
        el.add("origin", json(-pivot[0], pivot[1], pivot[2]));
        el.add("rotation", json(-rotation[0], -rotation[1], rotation[2]));
        el.addProperty("inflate", inflate);

        JsonObject faces = new JsonObject();
        JsonElement uv = c.get("uv");
        if (uv != null && uv.isJsonArray()) {
            el.addProperty("box_uv", true);
            float[] offset = {uv.getAsJsonArray().size() > 0 ? uv.getAsJsonArray().get(0).getAsFloat() : 0f,
                    uv.getAsJsonArray().size() > 1 ? uv.getAsJsonArray().get(1).getAsFloat() : 0f};
            float[][] rects = boxUv(size, offset, mirror);
            for (int f = 0; f < 6; f++) faces.add(FACES[f], face(rects[f], 0));
        } else {
            el.addProperty("box_uv", false);
            JsonObject perFace = uv != null && uv.isJsonObject() ? uv.getAsJsonObject() : new JsonObject();
            for (String key : FACES) {
                JsonElement fe = perFace.get(key);
                if (fe == null || !fe.isJsonObject()) continue; // missing faces are not drawn, as in Blockbench
                JsonObject f = fe.getAsJsonObject();
                float[] at = BbmodelLoader.vec(f, "uv", new float[2]);
                float[] extent = f.has("uv_size") ? BbmodelLoader.vec(f, "uv_size", new float[2]) : autoUvSize(key, size);
                float[] rect = {at[0], at[1], at[0] + extent[0], at[1] + extent[1]};
                if (key.equals("up") || key.equals("down")) rect = new float[]{rect[2], rect[3], rect[0], rect[1]};
                faces.add(key, face(rect, (int) BbmodelLoader.num(f, "uv_rotation", 0)));
            }
        }
        el.add("faces", faces);
        return el;
    }

    /**
     * Blockbench's box-UV unfolding of a cube with size {@code (x, y, z)} at texture offset {@code (u, v)}, as UV
     * rectangles {@code [u0, v0, u1, v1]} in {@link #FACES} order. Sizes are floored ({@code floor(size + 1e-4)}).
     * <pre>
     *   east  : from (0, z)          extent ( z,  y)
     *   west  : from (z + x, z)      extent ( z,  y)
     *   up    : from (z + x, z)      extent (-x, -z)
     *   down  : from (z + 2x, 0)     extent (-x,  z)
     *   south : from (2z + x, z)     extent ( x,  y)
     *   north : from (z, z)          extent ( x,  y)
     * </pre>
     * With {@code mirror}, every rectangle flips horizontally ({@code from.u += extent.u; extent.u = -extent.u}) and
     * east and west trade places.
     */
    static float[][] boxUv(float[] size, float[] offset, boolean mirror) {
        float x = (float) Math.floor(size[0] + EPSILON), y = (float) Math.floor(size[1] + EPSILON), z = (float) Math.floor(size[2] + EPSILON);
        // from u, from v, extent u, extent v; order east, west, up, down, south, north
        float[][] f = {
                {0, z, z, y},
                {z + x, z, z, y},
                {z + x, z, -x, -z},
                {z + 2 * x, 0, -x, z},
                {2 * z + x, z, x, y},
                {z, z, x, y}};
        if (mirror) {
            for (float[] r : f) {
                r[0] += r[2];
                r[2] = -r[2];
            }
            float[] east = f[0];
            f[0] = f[1];
            f[1] = east;
        }
        // FACES order: north, east, south, west, up, down
        int[] map = {5, 0, 4, 1, 2, 3};
        float[][] out = new float[6][];
        for (int i = 0; i < 6; i++) {
            float[] r = f[map[i]];
            float u0 = r[0] + offset[0], v0 = r[1] + offset[1];
            out[i] = new float[]{u0, v0, u0 + r[2], v0 + r[3]};
        }
        return out;
    }

    /** UV extent of a face whose file gives no {@code uv_size}: the face's own size in pixels (Blockbench auto UV). */
    private static float[] autoUvSize(String face, float[] size) {
        return switch (face) {
            case "east", "west" -> new float[]{size[2], size[1]};
            case "up", "down" -> new float[]{size[0], size[2]};
            default -> new float[]{size[0], size[1]};
        };
    }

    private static JsonObject face(float[] rect, int rotation) {
        JsonObject face = new JsonObject();
        face.add("uv", json(rect));
        face.addProperty("texture", 0);
        if (rotation != 0) face.addProperty("rotation", rotation);
        return face;
    }

    /** A Bedrock locator: {@code "name": [x, y, z]} or {@code {"offset": [...], "rotation": [...]}}. */
    private static JsonObject locator(String locatorName, JsonElement value, String uuid) {
        float[] offset = new float[3], rotation = new float[3];
        if (value.isJsonArray()) {
            JsonObject holder = new JsonObject();
            holder.add("v", value);
            offset = BbmodelLoader.vec(holder, "v", offset);
        } else if (value.isJsonObject()) {
            offset = BbmodelLoader.vec(value.getAsJsonObject(), "offset", offset);
            rotation = BbmodelLoader.vec(value.getAsJsonObject(), "rotation", rotation);
        }
        JsonObject el = new JsonObject();
        el.addProperty("type", "locator");
        el.addProperty("name", locatorName);
        el.addProperty("uuid", uuid);
        el.add("position", json(-offset[0], offset[1], offset[2]));
        el.add("rotation", json(-rotation[0], -rotation[1], rotation[2]));
        return el;
    }

    // ------------------------------------------------------------------ glowmask

    /**
     * GeckoLib's {@code AutoGlowingGeoLayer}: {@code <texture>_glowmask.png} drawn full-bright over the model. Here it
     * becomes the emissive texture of every material.
     */
    private static ModelData withGlowmask(ModelData model, String texture, Function<String, byte[]> resolver) {
        String base = texture.endsWith(".png") ? texture.substring(0, texture.length() - 4) : texture;
        byte[] png = resolver.apply(base + GLOWMASK_SUFFIX + ".png");
        if (png == null || model.materials().isEmpty()) return model;
        List<ImageData> images = new ArrayList<>(model.images());
        int glow = images.size();
        images.add(new ImageData(base + GLOWMASK_SUFFIX, "image/png", png,
                BbmodelLoader.animation(model.name(), base + GLOWMASK_SUFFIX + ".png", resolver)));
        List<MaterialData> materials = new ArrayList<>(model.materials().size());
        for (MaterialData m : model.materials()) {
            materials.add(new MaterialData(m.name(), m.baseColorImage(), m.baseColorFactor(), glow, new float[]{1, 1, 1},
                    m.alphaMode(), m.alphaCutoff(), m.doubleSided(), m.nearestFilter(), m.unlit()));
        }
        return new ModelData(model.name(), model.skeleton(), model.clips(), model.meshes(), List.copyOf(materials), List.copyOf(images),
                model.paletteNodes(), model.paletteInverseBind(), model.jointBounds(), model.cameras(), model.lights(), model.loopHints());
    }

    // ------------------------------------------------------------------ JSON helpers

    private static JsonArray array(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonArray() ? e.getAsJsonArray() : new JsonArray();
    }

    private static JsonArray json(float... values) {
        JsonArray a = new JsonArray(values.length);
        for (float v : values) a.add(new JsonPrimitive(v == 0f ? 0f : v)); // no negative zeros in the project
        return a;
    }
}
