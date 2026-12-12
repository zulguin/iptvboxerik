package cl.garces.galeriaclara;

import static org.junit.Assert.*;

import org.junit.Test;

public final class TrashPolicyTest {
    @Test public void sevenDaysFromConfirmedMove() {
        long when = 1_786_400_000_000L;
        assertEquals(7L * 24 * 60 * 60 * 1000, TrashStore.RETENTION_MILLIS);
        assertEquals(when + TrashStore.RETENTION_MILLIS, TrashStore.addRetention(when));
        assertEquals(Long.MAX_VALUE, TrashStore.addRetention(Long.MAX_VALUE - 1));
    }

    @Test public void restorationKeepsValidAlbumAndRejectsBadPaths() {
        assertEquals("DCIM/Camera/", TrashStore.restoreFolder("DCIM/Camera/", false));
        assertEquals("Pictures/Álbum/", TrashStore.restoreFolder("Pictures/Álbum", false));
        assertEquals("Movies/Local/", TrashStore.restoreFolder("Movies/Local/", true));
        assertEquals("Pictures/Galería APK/", TrashStore.restoreFolder("DCIM/../foo", false));
        assertEquals("Pictures/Galería APK/", TrashStore.restoreFolder("/DCIM/Camera/", false));
        assertEquals("Movies/Galería APK/", TrashStore.restoreFolder("Pictures/sub", true));
        assertEquals("Movies/Galería APK/", TrashStore.restoreFolder("Movies/.oculto", true));
    }

    @Test public void requestCodeRangeDoesNotCapturePermissionsOrEditor() {
        assertFalse(TrashStore.isDeleteRequest(200));
        assertFalse(TrashStore.isDeleteRequest(23_999));
        assertTrue(TrashStore.isDeleteRequest(24_000));
        assertTrue(TrashStore.isDeleteRequest(59_999));
        assertFalse(TrashStore.isDeleteRequest(60_000));
    }
}
