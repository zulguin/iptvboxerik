package cl.garces.galeriaclara;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.security.MessageDigest;

import static org.junit.Assert.*;

public class UpdatePolicyTest {
    private static final String HASH = "ab".repeat(32);
    private static final String APK = "Galeria-APK-0.1.4-prueba.apk";

    @Test public void releaseContractRejectsExternalPathsAndMalformedMetadata() {
        assertTrue(UpdatePolicy.valid(5, "0.1.4", APK, HASH));
        assertFalse(UpdatePolicy.valid(5, "0.1.4", "../" + APK, HASH));
        assertFalse(UpdatePolicy.valid(5, "0.1.4", "https://example.test/" + APK, HASH));
        assertFalse(UpdatePolicy.valid(5, "0.1.4", APK + "?other", HASH));
        assertFalse(UpdatePolicy.valid(5, "0.1.4", APK, HASH.substring(1)));
        assertFalse(UpdatePolicy.valid(5, "0.1.4-beta", APK, HASH));
        assertFalse(UpdatePolicy.valid(0, "0.1.4", APK, HASH));
        assertFalse(UpdatePolicy.valid(Integer.MAX_VALUE + 1L, "0.1.4", APK, HASH));
    }

    @Test public void preventsDowngradesAndRejectsWrongPackageAndSigners() {
        String app = UpdatePolicy.PACKAGE;
        String cert = UpdatePolicy.CERT;
        assertTrue(UpdatePolicy.identityAllowed(app, 5, "0.1.4", cert, 4, cert, 5, "0.1.4"));
        assertFalse(UpdatePolicy.identityAllowed(app, 4, "0.1.4", cert, 4, cert, 4, "0.1.4"));
        assertFalse(UpdatePolicy.identityAllowed(app, 3, "0.1.4", cert, 4, cert, 3, "0.1.4"));
        assertFalse(UpdatePolicy.identityAllowed("another.package", 5, "0.1.4", cert, 4, cert, 5, "0.1.4"));
        assertFalse(UpdatePolicy.identityAllowed(app, 5, "0.1.4", HASH, 4, cert, 5, "0.1.4"));
        assertFalse(UpdatePolicy.identityAllowed(app, 5, "0.1.4", cert, 4, HASH, 5, "0.1.4"));
        assertFalse(UpdatePolicy.identityAllowed(app, 5, "0.1.4", cert, 4, cert, 5, "0.1.5"));
    }

    @Test public void automaticChecksAreLimitedAndHandleClockChanges() {
        assertTrue(UpdatePolicy.due(10, 0));
        assertTrue(UpdatePolicy.due(10, 11));
        assertFalse(UpdatePolicy.due(UpdatePolicy.AUTO_INTERVAL, 1));
        assertTrue(UpdatePolicy.due(UpdatePolicy.AUTO_INTERVAL + 1, 1));
    }

    @Test public void boundedCopyHashesExactBytesAndAbortsOnOversizeOrCancel() throws Exception {
        byte[] payload = {1, 2, 3};
        var out = new ByteArrayOutputStream();
        var md = MessageDigest.getInstance("SHA-256");
        assertEquals(3, UpdatePolicy.copyBounded(new ByteArrayInputStream(payload), out, 3, md, () -> true));
        assertArrayEquals(payload, out.toByteArray());
        assertArrayEquals(MessageDigest.getInstance("SHA-256").digest(payload), md.digest());
        assertThrows(IOException.class, () ->
                UpdatePolicy.copyBounded(new ByteArrayInputStream(payload), out, 2, md, () -> true));
        assertThrows(IOException.class, () ->
                UpdatePolicy.copyBounded(new ByteArrayInputStream(payload), out, 3, md, () -> false));
    }
}
