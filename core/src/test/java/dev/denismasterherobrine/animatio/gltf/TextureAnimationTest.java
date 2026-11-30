package dev.denismasterherobrine.animatio.gltf;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TextureAnimationTest {

    private static TextureAnimation parse(String json) {
        return TextureAnimation.parse(json.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void defaults() {
        TextureAnimation a = parse("{\"animation\":{}}");
        assertEquals(new TextureAnimation(-1, -1, 1, List.of(), false), a);
    }

    @Test
    void noAnimationSectionMeansStill() {
        assertNull(parse("{\"texture\":{\"blur\":true}}"));
    }

    @Test
    void malformedFilesAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> parse("{oops"));
        assertThrows(IllegalArgumentException.class, () -> parse("{\"animation\":{\"frames\":[{\"time\":2}]}}"));
    }

    @Test
    void framesMixNumbersAndObjects() {
        TextureAnimation a = parse("{\"animation\":{\"frametime\":2,\"interpolate\":true,\"frames\":[3,{\"index\":1,\"time\":5},{\"index\":0}]}}");
        assertEquals(List.of(new TextureAnimation.Frame(3, -1), new TextureAnimation.Frame(1, 5), new TextureAnimation.Frame(0, -1)), a.frames());
        assertTrue(a.interpolate());
        TextureAnimation.Timeline t = a.timeline(16, 64);
        assertArrayEquals(new int[]{3, 1, 0}, t.indices());
        assertArrayEquals(new int[]{2, 5, 2}, t.times());
        assertEquals(9, t.cycle());
    }

    @Test
    void frameSizeRules() {
        // both missing: a square of the shorter side; vertical strip
        TextureAnimation.Timeline strip = parse("{\"animation\":{}}").timeline(16, 64);
        assertEquals(16, strip.frameWidth());
        assertEquals(16, strip.frameHeight());
        assertEquals(4, strip.indices().length);
        // horizontal strip works the same way
        TextureAnimation.Timeline row = parse("{\"animation\":{}}").timeline(64, 16);
        assertEquals(4, row.columns());
        assertEquals(48, row.frameX(3));
        assertEquals(0, row.frameY(3));
        // width only: height is the image's
        TextureAnimation.Timeline w = parse("{\"animation\":{\"width\":8}}").timeline(32, 16);
        assertEquals(8, w.frameWidth());
        assertEquals(16, w.frameHeight());
        // height only: width is the image's
        TextureAnimation.Timeline h = parse("{\"animation\":{\"height\":8}}").timeline(16, 32);
        assertEquals(16, h.frameWidth());
        assertEquals(8, h.frameHeight());
        assertEquals(24, h.frameY(3));
        // a grid is numbered row by row
        TextureAnimation.Timeline grid = parse("{\"animation\":{\"width\":16,\"height\":16}}").timeline(32, 32);
        assertEquals(4, grid.indices().length);
        assertEquals(16, grid.frameX(1));
        assertEquals(0, grid.frameY(1));
        assertEquals(0, grid.frameX(2));
        assertEquals(16, grid.frameY(2));
    }

    @Test
    void sheetsThatDoNotFitAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> parse("{\"animation\":{\"width\":10}}").timeline(16, 16));
        assertThrows(IllegalArgumentException.class, () -> parse("{\"animation\":{\"frames\":[4]}}").timeline(16, 64));
        assertThrows(IllegalArgumentException.class, () -> parse("{\"animation\":{\"frames\":[-1]}}").timeline(16, 64));
    }

    @Test
    void timingWalksTheStepsAndWraps() {
        TextureAnimation.Timeline t = parse("{\"animation\":{\"frametime\":2,\"frames\":[2,{\"index\":0,\"time\":3}]}}").timeline(16, 48);
        int[] out = new int[3];
        // ticks 0,1 → frame 2; ticks 2,3,4 → frame 0; cycle 5
        assertEquals(0.0, t.at(0, out));
        assertArrayEquals(new int[]{2, 0, 0}, out);
        assertEquals(0.5, t.at(1, out));
        assertArrayEquals(new int[]{2, 0, 0}, out);
        assertEquals(0.0, t.at(2, out));
        assertArrayEquals(new int[]{0, 2, 1}, out);
        assertEquals(2.0 / 3.0, t.at(4, out), 1e-12);
        assertArrayEquals(new int[]{0, 2, 1}, out);
        t.at(5, out);
        assertArrayEquals(new int[]{2, 0, 0}, out, "wraps after one cycle");
        t.at(5L * 1_000_000_007L + 3, out);
        assertArrayEquals(new int[]{0, 2, 1}, out, "long runs stay on the cycle");
    }

    @Test
    void singleOrRepeatedFrameIsNotAnimated() {
        assertFalse(parse("{\"animation\":{}}").timeline(16, 16).animated());
        assertFalse(parse("{\"animation\":{\"frames\":[1,1]}}").timeline(16, 32).animated());
        assertTrue(parse("{\"animation\":{}}").timeline(16, 32).animated());
    }
}
