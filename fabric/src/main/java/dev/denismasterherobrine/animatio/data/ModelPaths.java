package dev.denismasterherobrine.animatio.data;

import dev.denismasterherobrine.animatio.blockbench.GeoModelLoader;
import net.minecraft.resources.Identifier;

/**
 * Where model files live: {@code assets/<namespace>/animatio/models/<path>.glb} (or {@code .gltf}, a Blockbench
 * project {@code .bbmodel}, GeckoLib geometry {@code .geo.json} with its {@code .animation.json} and {@code .png}, or a
 * {@code .geckolib.json} descriptor pointing at GeckoLib's own folders), with an optional {@code <path>.anim.json}
 * definition next to it.
 */
public final class ModelPaths {
    public static final String DIRECTORY = "animatio/models";

    private ModelPaths() {
    }

    public static Identifier glb(Identifier model) {
        return model.withPath(DIRECTORY + "/" + model.getPath() + ".glb");
    }

    public static Identifier gltf(Identifier model) {
        return model.withPath(DIRECTORY + "/" + model.getPath() + ".gltf");
    }

    public static Identifier bbmodel(Identifier model) {
        return model.withPath(DIRECTORY + "/" + model.getPath() + ".bbmodel");
    }

    /**
     * A GeckoLib model: {@code <path>.geo.json}, with {@code <path>.animation.json} and the texture {@code <path>.png}
     * (and optionally {@code <path>_glowmask.png}) next to it.
     */
    public static Identifier geo(Identifier model) {
        return model.withPath(DIRECTORY + "/" + model.getPath() + GeoModelLoader.GEO_SUFFIX);
    }

    /** A descriptor pointing at a GeckoLib model in GeckoLib's own folders, see {@link GeckoLibModels}. */
    public static Identifier geckolib(Identifier model) {
        return model.withPath(DIRECTORY + "/" + model.getPath() + GeckoLibModels.SUFFIX);
    }

    /**
     * Load a model file of any supported kind (glTF, GLB, Blockbench project, GeckoLib geometry or GeckoLib
     * descriptor).
     *
     * @param file   the model file's resource location
     * @param reader reads any resource by location, or returns null if it does not exist; files a model refers to are
     *               resolved relative to {@code file}
     */
    public static dev.denismasterherobrine.animatio.gltf.ModelData load(String id, Identifier file, byte[] data, boolean geometry,
                                                                       java.util.function.Function<Identifier, byte[]> reader)
            throws dev.denismasterherobrine.animatio.gltf.GltfException {
        String fileName = file.getPath();
        java.util.function.Function<String, byte[]> relative = uri -> reader.apply(relative(file, uri));
        if (fileName.endsWith(GeckoLibModels.SUFFIX)) {
            Identifier model = modelId(file);
            return GeckoLibModels.load(id, model != null ? model : file, data, geometry, reader);
        }
        if (fileName.endsWith(".bbmodel")) return dev.denismasterherobrine.animatio.blockbench.BbmodelLoader.load(id, data, geometry, relative);
        if (GeoModelLoader.isGeo(fileName)) return GeoModelLoader.load(id, fileName, data, geometry, relative);
        return dev.denismasterherobrine.animatio.gltf.GltfLoader.load(id, data, geometry, relative);
    }

    public static Identifier definition(Identifier model) {
        return model.withPath(DIRECTORY + "/" + model.getPath() + ".anim.json");
    }

    /** Model id from a resource path under {@link #DIRECTORY}, or {@code null} if it is not a model file. */
    public static Identifier modelId(Identifier file) {
        String path = file.getPath();
        if (!path.startsWith(DIRECTORY + "/")) return null;
        String rest = path.substring(DIRECTORY.length() + 1);
        if (rest.endsWith(".glb")) return file.withPath(rest.substring(0, rest.length() - 4));
        if (rest.endsWith(".gltf")) return file.withPath(rest.substring(0, rest.length() - 5));
        if (rest.endsWith(".bbmodel")) return file.withPath(rest.substring(0, rest.length() - 8));
        if (GeoModelLoader.isGeo(rest)) return file.withPath(rest.substring(0, rest.length() - GeoModelLoader.GEO_SUFFIX.length()));
        if (rest.endsWith(GeckoLibModels.SUFFIX)) return file.withPath(rest.substring(0, rest.length() - GeckoLibModels.SUFFIX.length()));
        return null;
    }

    /** Resolve a URI relative to a model file (for {@code .gltf} buffers and images). */
    public static Identifier relative(Identifier file, String uri) {
        String path = file.getPath();
        int slash = path.lastIndexOf('/');
        String dir = slash >= 0 ? path.substring(0, slash + 1) : "";
        return file.withPath(normalize(dir + uri));
    }

    private static String normalize(String path) {
        java.util.Deque<String> parts = new java.util.ArrayDeque<>();
        for (String p : path.split("/")) {
            if (p.isEmpty() || p.equals(".")) continue;
            if (p.equals("..")) {
                if (!parts.isEmpty()) parts.removeLast();
            } else {
                parts.addLast(p);
            }
        }
        return String.join("/", parts);
    }
}
