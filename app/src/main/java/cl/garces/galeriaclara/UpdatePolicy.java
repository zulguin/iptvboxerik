package cl.garces.galeriaclara;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/** Strict release-channel rules; no URL is accepted from remote metadata. */
final class UpdatePolicy {
    static final String PACKAGE = "cl.garces.galeriaclara";
    static final String CERT = "82c861bd5c0b678f1be7f62e53cd2a8219a33074da338224bdf6380b57400bad";
    static final String BASE = "https://raw.githubusercontent.com/zulguin/iptvboxerik/main/descargas/";
    static final int META_MAX = 4096;
    static final int APK_MAX = 32 * 1024 * 1024;
    static final long AUTO_INTERVAL = TimeUnit.HOURS.toMillis(4);

    static boolean valid(long code, String version, String apk, String hash) {
        return code > 0 && code <= Integer.MAX_VALUE &&
                version != null && version.matches("[0-9]{1,6}\\.[0-9]{1,6}\\.[0-9]{1,6}") &&
                ("Galeria-APK-" + version + "-prueba.apk").equals(apk) &&
                hash != null && hash.matches("[0-9a-fA-F]{64}");
    }

    static boolean due(long now, long last) {
        return last <= 0 || last > now || now - last >= AUTO_INTERVAL;
    }

    static boolean identityAllowed(String pkg, long code, String version, String cert,
                                   long installedCode, String installedCert, long wantCode,
                                   String wantVersion) {
        return PACKAGE.equals(pkg) && code == wantCode && code > installedCode &&
                wantVersion.equals(version) && CERT.equals(cert) && CERT.equals(installedCert);
    }

    static long copyBounded(InputStream in, OutputStream out, long max, MessageDigest hash,
                            BooleanSupplier proceed) throws IOException {
        byte[] buffer = new byte[16 * 1024];
        long total = 0;
        while (true) {
            if (!proceed.getAsBoolean()) throw new IOException("Transferencia detenida");
            int count = in.read(buffer);
            if (!proceed.getAsBoolean()) throw new IOException("Transferencia detenida");
            if (count == -1) return total;
            if (total + count > max) throw new IOException("Descarga supera el límite");
            if (out != null) out.write(buffer, 0, count);
            if (hash != null) hash.update(buffer, 0, count);
            total += count;
        }
    }

    static String hex(byte[] bytes) {
        StringBuilder out = new StringBuilder();
        for (byte b : bytes) out.append(String.format(Locale.ROOT, "%02x", b & 255));
        return out.toString();
    }

    private UpdatePolicy() {}
}
