package cl.garces.galeriaclara;

import org.junit.Test;
import static org.junit.Assert.*;

public final class EditorColorTest {
    @Test public void originalIsIdentityInCanvasAndGl() {
        float[] m = EditorColor.matrix(0,0,0,0,0);
        assertArrayEquals(new float[]{1,0,0,0,0, 0,1,0,0,0, 0,0,1,0,0, 0,0,0,1,0},m,.0001f);
        assertArrayEquals(new float[]{1,0,0,0, 0,1,0,0, 0,0,1,0, 0,0,0,1},EditorColor.forGl(m),.0001f);
    }
    @Test public void grayscaleRowsAgreeAndTransparentAlphaIsUnchanged() {
        float[] m = EditorColor.matrix(1,-10,20,100,0);
        for (int i=0;i<5;i++) {
            assertEquals(m[i],m[5+i],.001f);
            assertEquals(m[i],m[10+i],.001f);
        }
        assertEquals(1,m[18],0);
    }
    @Test public void glPreservesColorWithOffsetsScaledToUnitRange() {
        float[] m = EditorColor.matrix(7,23,14,-7,19);
        float[] gl = EditorColor.forGl(m);
        float[] rgb = {.15f,.26f,.79f};
        for(int i=0;i<3;i++){
            float canvas=m[i*5+4]/255f, shader=gl[12+i];
            for(int k=0;k<3;k++){canvas+=m[5*i+k]*rgb[k];shader+=gl[4*k+i]*rgb[k];}
            assertEquals(canvas,shader,.00001f);
        }
    }
    @Test public void warmerRaisesRedAndLowersBlueForNeutralGray() {
        float[] m=EditorColor.matrix(0,0,0,0,40);
        assertTrue(m[0] > 1 && m[12] < 1);
    }
    @Test public void moreCropPresetsAreDistinctAndUsePostRotationSize() {
        assertArrayEquals(new int[]{540,960},EditorMath.outputDimensions(960,540,90,4));
        assertArrayEquals(new int[]{720,540},EditorMath.outputDimensions(960,540,0,5));
    }
}
