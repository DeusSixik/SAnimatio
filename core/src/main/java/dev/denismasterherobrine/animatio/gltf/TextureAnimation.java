package dev.denismasterherobrine.animatio.gltf;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * The {@code animation} section of a Minecraft texture's {@code .png.mcmeta}: the image is a sheet of equally sized
 * frames shown one after another, like vanilla's animated block and item textures.
 * <pre>{@code
 * {"animation": {"frametime": 2, "interpolate": true, "width": 16, "height": 16,
 *                "frames": [0, 1, {"index": 2, "time": 10}]}}
 * }</pre>
 * Every field is optional. Frame size: {@code width} × {@code height}; with one of them missing the image's width or
 * height; with both missing a square of {@code min(image width, image height)}. Frames are numbered row by row over the
 * sheet. Without {@code frames} every frame plays in order. Times are in game ticks (1/20 s), default
 * {@code frametime} 1.
 *
 * @param width            frame width in pixels, or -1 when the file does not give it
 * @param height           frame height in pixels, or -1 when the file does not give it
 * @param defaultFrameTime ticks per frame for frames without their own {@code time} (at least 1)
 * @param frames           the playing order; empty means every frame of the sheet in order
 * @param interpolate      blend each frame into the next over its time
 */
public record TextureAnimation(int width, int height, int defaultFrameTime, List<Frame> frames, boolean interpolate) {

    /**
     * One entry of {@code frames}.
     *
     * @param index frame number on the sheet
     * @param time  ticks to show it, or -1 for the default frame time
     */
    public record Frame(int index, int time) {
    }

    public TextureAnimation {
        frames = List.copyOf(frames);
        defaultFrameTime = Math.max(1, defaultFrameTime);
    }

    /**
     * Read a {@code .mcmeta} file.
     *
     * @return the animation, or null if the file has no {@code animation} section
     * @throws IllegalArgumentException if the file is not valid JSON or the section is malformed
     */
    public static @Nullable TextureAnimation parse(byte[] mcmeta) {
        JsonObject root;
        try {
            root = JsonParser.parseString(new String(mcmeta, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("malformed .mcmeta: " + e.getMessage(), e);
        }
        JsonElement section = root.get("animation");
        if (section == null || !section.isJsonObject()) return null;
        JsonObject a = section.getAsJsonObject();
        try {
            List<Frame> frames = new ArrayList<>();
            JsonElement list = a.get("frames");
            if (list != null && list.isJsonArray()) {
                for (JsonElement e : list.getAsJsonArray()) {
                    if (e.isJsonPrimitive()) {
                        frames.add(new Frame(e.getAsInt(), -1));
                    } else if (e.isJsonObject()) {
                        JsonObject f = e.getAsJsonObject();
                        frames.add(new Frame(f.get("index").getAsInt(), f.has("time") ? Math.max(1, f.get("time").getAsInt()) : -1));
                    }
                }
            }
            return new TextureAnimation(intOr(a, "width", -1), intOr(a, "height", -1), intOr(a, "frametime", 1), frames,
                    a.has("interpolate") && a.get("interpolate").getAsBoolean());
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("malformed .mcmeta animation: " + e.getMessage(), e);
        }
    }

    private static int intOr(JsonObject o, String key, int fallback) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsInt() : fallback;
    }

    /**
     * Lay the animation out over an image of the given size.
     *
     * @throws IllegalArgumentException if the frame size does not divide the image or a frame index is off the sheet
     *                                  (vanilla rejects such textures too)
     */
    public Timeline timeline(int imageWidth, int imageHeight) {
        int fw, fh;
        if (width > 0) {
            fw = width;
            fh = height > 0 ? height : imageHeight;
        } else if (height > 0) {
            fw = imageWidth;
            fh = height;
        } else {
            fw = fh = Math.min(imageWidth, imageHeight);
        }
        if (fw <= 0 || fh <= 0 || imageWidth % fw != 0 || imageHeight % fh != 0) {
            throw new IllegalArgumentException("frame size " + fw + "x" + fh + " does not divide the " + imageWidth + "x" + imageHeight + " image");
        }
        int columns = imageWidth / fw, count = columns * (imageHeight / fh);
        int n = frames.isEmpty() ? count : frames.size();
        int[] indices = new int[n], times = new int[n];
        for (int i = 0; i < n; i++) {
            Frame f = frames.isEmpty() ? new Frame(i, -1) : frames.get(i);
            if (f.index() < 0 || f.index() >= count) {
                throw new IllegalArgumentException("frame index " + f.index() + " is outside the " + count + " frames of the image");
            }
            indices[i] = f.index();
            times[i] = f.time() > 0 ? f.time() : defaultFrameTime;
        }
        return new Timeline(fw, fh, columns, indices, times, interpolate);
    }

    /**
     * A resolved animation: where each frame sits on the sheet and how long it shows.
     *
     * @param frameWidth  frame width in pixels
     * @param frameHeight frame height in pixels
     * @param columns     frames per row of the sheet
     * @param indices     sheet frame of each step of the cycle
     * @param times       ticks of each step (at least 1)
     * @param interpolate blend each step into the next
     */
    public record Timeline(int frameWidth, int frameHeight, int columns, int[] indices, int[] times, boolean interpolate) {
        /** Ticks of one full cycle: {@code Σ times}. */
        public long cycle() {
            long sum = 0;
            for (int t : times) sum += t;
            return sum;
        }

        /** Left pixel column of sheet frame {@code index}: {@code (index mod columns) · frameWidth}. */
        public int frameX(int index) {
            return (index % columns) * frameWidth;
        }

        /** Top pixel row of sheet frame {@code index}: {@code ⌊index / columns⌋ · frameHeight}. */
        public int frameY(int index) {
            return (index / columns) * frameHeight;
        }

        /**
         * The state at {@code tick} ticks after the animation started, as vanilla's ticker reaches it: the cycle
         * position {@code p = tick mod cycle()}, the step {@code s} whose time span holds {@code p}, and the progress
         * through it. Allocation-free.
         *
         * @param out receives {@code out[0]} = sheet frame of step {@code s}, {@code out[1]} = sheet frame of step
         *            {@code (s + 1) mod n}, {@code out[2]} = step {@code s}
         * @return ticks already spent in step {@code s} divided by its time, in {@code [0, 1)}
         */
        public double at(long tick, int[] out) {
            long cycle = cycle();
            long p = Math.floorMod(tick, cycle);
            int n = times.length;
            for (int s = 0; s < n; s++) {
                if (p < times[s]) {
                    out[0] = indices[s];
                    out[1] = indices[(s + 1) % n];
                    out[2] = s;
                    return (double) p / times[s];
                }
                p -= times[s];
            }
            out[0] = out[1] = indices[0];
            out[2] = 0;
            return 0;
        }

        /** True if the texture changes over time at all. */
        public boolean animated() {
            if (indices.length < 2) return false;
            for (int i : indices) if (i != indices[0]) return true;
            return false;
        }
    }
}
