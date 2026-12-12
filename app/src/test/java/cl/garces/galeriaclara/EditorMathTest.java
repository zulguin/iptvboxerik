package cl.garces.galeriaclara;

import org.junit.Test;
import static org.junit.Assert.*;

public final class EditorMathTest {
    @Test public void trimsHandleLongVideosWithoutOverflow() {
        assertEquals(0, EditorMath.timeFromProgress(18_000, -3));
        assertEquals(2_750, EditorMath.timeFromProgress(11_000, 250));
        assertEquals(16_500, EditorMath.timeFromProgress(22_000, 750));
        assertEquals(Integer.MAX_VALUE, EditorMath.timeFromProgress(Integer.MAX_VALUE, 1001));
    }
    @Test public void centerCropIsInOutputOrientation() {
        assertArrayEquals(new int[]{400, 800}, EditorMath.outputDimensions(800,400,90,0));
        assertArrayEquals(new int[]{400, 400}, EditorMath.outputDimensions(800,400,90,1));
        assertArrayEquals(new int[]{400, 500}, EditorMath.outputDimensions(800,400,90,2));
        assertArrayEquals(new int[]{400, 225}, EditorMath.outputDimensions(800,400,90,3));
    }
    @Test public void decodeLimitsBothAxesAndTotalPixelCount() {
        assertEquals(1, EditorMath.downscale(1080,1080,4096,12_000_000L), 0);
        assertEquals(.5, EditorMath.downscale(8192,1024,4096,12_000_000L), 0);
        assertEquals(.5, EditorMath.downscale(6000,6000,4000,9_000_000L), 1e-12);
    }
}
