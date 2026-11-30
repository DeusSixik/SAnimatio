package dev.denismasterherobrine.animatio.client.model;

import com.mojang.blaze3d.platform.NativeImage;
import dev.denismasterherobrine.animatio.gltf.TextureAnimation;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TickableTexture;

import java.util.function.Supplier;

/**
 * A model texture animated by its {@code .png.mcmeta}, played like vanilla's animated sprites: one frame of the sheet
 * lives on the GPU, and every client tick (20 per second) the texture manager advances it. On a frame change the
 * frame's pixels are copied in and uploaded; with {@code interpolate} every tick uploads a blend of the current frame
 * and the next,
 * <pre>
 *   pixel = d · current + (1 - d) · next      per channel, d = 1 - ticksIntoFrame / frameTime   (vanilla's formula)
 * </pre>
 * Every instance of the model shares the texture, so all of them show the same frame, as with block textures. The
 * UVs address one frame, so the renderers (CPU, GPU, shader packs) need no change.
 * <p>
 * The sheet is kept as packed ABGR ints; ticking allocates nothing. Render thread only.
 */
final class AnimatedModelTexture extends DynamicTexture implements TickableTexture {
    private final int[] sheet;
    private final int sheetWidth;
    private final TextureAnimation.Timeline timeline;
    private final int[] state = new int[3];
    private long ticks;
    private int shownFrame = -1;
    private boolean closed;

    /**
     * @param sheet the whole decoded image; its pixels are copied and the image is closed
     */
    AnimatedModelTexture(Supplier<String> label, NativeImage sheet, TextureAnimation.Timeline timeline) {
        super(label, new NativeImage(timeline.frameWidth(), timeline.frameHeight(), false));
        this.sheet = sheet.getPixelsABGR();
        this.sheetWidth = sheet.getWidth();
        this.timeline = timeline;
        sheet.close();
        show(0);
    }

    @Override
    public void tick() {
        if (closed) return;
        ticks++;
        show(ticks);
    }

    private void show(long tick) {
        double progress = timeline.at(tick, state);
        boolean blend = timeline.interpolate() && progress > 0 && state[1] != state[0];
        if (!blend && state[0] == shownFrame) return;
        NativeImage pixels = getPixels();
        if (pixels == null) return;
        int w = timeline.frameWidth(), h = timeline.frameHeight();
        int ax = timeline.frameX(state[0]), ay = timeline.frameY(state[0]);
        if (blend) {
            int bx = timeline.frameX(state[1]), by = timeline.frameY(state[1]);
            double d = 1.0 - progress;
            for (int y = 0; y < h; y++) {
                int rowA = (ay + y) * sheetWidth + ax, rowB = (by + y) * sheetWidth + bx;
                for (int x = 0; x < w; x++) pixels.setPixelABGR(x, y, mix(sheet[rowA + x], sheet[rowB + x], d));
            }
            shownFrame = -1; // the next frame change must redraw even if it lands on the same frame
        } else {
            for (int y = 0; y < h; y++) {
                int row = (ay + y) * sheetWidth + ax;
                for (int x = 0; x < w; x++) pixels.setPixelABGR(x, y, sheet[row + x]);
            }
            shownFrame = state[0];
        }
        upload();
    }

    /** Per 8-bit channel: {@code (int)(d·a + (1 - d)·b)}. */
    static int mix(int a, int b, double d) {
        int out = 0;
        for (int shift = 0; shift < 32; shift += 8) {
            int ca = (a >>> shift) & 0xFF, cb = (b >>> shift) & 0xFF;
            out |= ((int) (d * ca + (1.0 - d) * cb) & 0xFF) << shift;
        }
        return out;
    }

    @Override
    public void close() {
        closed = true;
        super.close();
    }
}
