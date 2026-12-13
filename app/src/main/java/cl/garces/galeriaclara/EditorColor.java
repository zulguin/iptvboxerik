package cl.garces.galeriaclara;

/** Shared color transform for the Canvas and the Media3 GPU pipeline. */
final class EditorColor {
    static final String[] FILTERS = {"Original", "Blanco y negro", "Cálido", "Frío", "Sepia", "Vívido", "Mate", "Cine"};
    private EditorColor() {}
    static float[] matrix(int filter, int brightness, int contrast, int sat, int temp) {
        float[] base = switch (filter) {
            case 1 -> saturation(0);
            case 2 -> rgb(1.08f, 1.01f, .84f, 8, 2, 0);
            case 3 -> rgb(.87f, 1.02f, 1.13f, 0, 2, 7);
            case 4 -> new float[] {.393f,.769f,.189f,0,0, .349f,.686f,.168f,0,0, .272f,.534f,.131f,0,0, 0,0,0,1,0};
            case 5 -> multiply(rgb(1.09f,1.09f,1.09f,-9,-9,-9), saturation(1.35f));
            case 6 -> multiply(rgb(.83f,.86f,.91f,21,20,17), saturation(.69f));
            case 7 -> multiply(rgb(1.13f,1.04f,.95f,-13,4,12), saturation(.79f));
            default -> rgb(1,1,1,0,0,0);
        };
        float str = Math.max(0, 1f + range(sat) / 100f);
        float c = 1f + range(contrast) / 145f;
        float b = range(brightness) * 1.05f + 127.5f * (1f - c);
        float t = range(temp) / 100f;
        float[] tweak = rgb(c * (1f + .23f*t), c, c * (1f - .28f*t), b + 9f*t, b, b - 9f*t);
        return multiply(tweak, multiply(saturation(str), base));
    }

    static float[] forGl(float[] m) {
        // RgbMatrix is column-major and normalized to [0,1]; RGBA alpha is unchanged.
        return new float[] {m[0],m[5],m[10],0, m[1],m[6],m[11],0, m[2],m[7],m[12],0,
                m[4]/255f,m[9]/255f,m[14]/255f,1};
    }

    private static float range(int x) { return Math.max(-100, Math.min(100, x)); }
    private static float[] rgb(float r,float g,float b,float ro,float go,float bo) {
        return new float[]{r,0,0,0,ro, 0,g,0,0,go, 0,0,b,0,bo, 0,0,0,1,0};
    }
    private static float[] saturation(float f) {
        float r=.213f*(1-f), g=.715f*(1-f), b=.072f*(1-f);
        return new float[]{r+f,g,b,0,0, r,g+f,b,0,0, r,g,b+f,0,0, 0,0,0,1,0};
    }
    private static float[] multiply(float[] a, float[] b) {
        float[] result = new float[20];
        for (int i=0;i<4;i++) {
            for (int j=0;j<5;j++) {
                float v=j==4 ? a[5*i+4] : 0;
                for (int k=0;k<4;k++) v += a[5*i+k]*b[5*k+j];
                result[5*i+j]=v;
            }
        }
        return result;
    }
}
