package cl.garces.galeriaclara;

import static org.junit.Assert.assertEquals;

import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;

public final class GallerySelectionTest {
    private static MediaShelf.Media photo(String mime) {
        return new MediaShelf.Media(null, "foto", mime, "prueba", false, true, 0, 0);
    }
    private static MediaShelf.Media video(String mime) {
        return new MediaShelf.Media(null, "video", mime, "prueba", true, true, 0, 0);
    }
    @Test public void usesExactMimeForSameImageFormat() {
        assertEquals("image/jpeg", MainActivity.selectionMime(Arrays.asList(photo("image/jpeg"), photo("image/jpeg"))));
    }
    @Test public void usesMediaFamilyForDifferentImageAndVideoFormats() {
        assertEquals("image/*", MainActivity.selectionMime(Arrays.asList(photo("image/jpeg"), photo("image/webp"))));
        assertEquals("video/*", MainActivity.selectionMime(Arrays.asList(video("video/mp4"), video("video/webm"))));
    }
    @Test public void supportsACombinedPhotoAndVideoSelection() {
        assertEquals("*/*", MainActivity.selectionMime(Arrays.asList(photo("image/jpeg"), video("video/mp4"))));
    }
    @Test public void matchesBroadestActualFamilyWhenMimeIsMissingOrWrong() {
        assertEquals("video/*", MainActivity.selectionMime(Arrays.asList(video(null), video("application/octet-stream"))));
        assertEquals("image/*", MainActivity.selectionMime(Collections.singletonList(photo("video/mp4"))));
        assertEquals("*/*", MainActivity.selectionMime(Collections.emptyList()));
    }
}
