package cl.garces.galeriaclara;

/** Pure, deterministic sizing and clip math shared by preview and export. */
final class EditorMath {
    private EditorMath() { }
    static int timeFromProgress(int durationMs, int perMille) {
        int safe = Math.min(1000, Math.max(0, perMille));
        return (int)((long)Math.max(0, durationMs) * safe / 1000L);
    }
    static double downscale(int width, int height, int edge, long pixels) {
        if (width <= 0 || height <= 0 || edge <= 0 || pixels <= 0) throw new IllegalArgumentException("size");
        return Math.min(1.0, Math.min(edge / (double)Math.max(width, height),
                Math.sqrt(pixels / (double)((long)width * height))));
    }
    static int[] outputDimensions(int sourceWidth, int sourceHeight, int rotation, int crop) {
        if (sourceWidth <= 0 || sourceHeight <= 0) throw new IllegalArgumentException("size");
        int w = sourceWidth, h = sourceHeight;
        if (rotation % 180 != 0) { w = sourceHeight; h = sourceWidth; }
        double aspect = crop == 1 ? 1.0 : crop == 2 ? .8 : crop == 3 ? 16.0/9 : 0;
        if (aspect > 0) {
            if (w / (double) h > aspect) w = Math.max(1, (int)(h * aspect));
            else h = Math.max(1, (int)(w / aspect));
        }
        return new int[]{w,h};
    }
}
