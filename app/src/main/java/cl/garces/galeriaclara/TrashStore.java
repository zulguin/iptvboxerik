package cl.garces.galeriaclara;

import android.app.PendingIntent;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.os.StatFs;
import android.provider.MediaStore;
import android.util.AtomicFile;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** Private, non-backed-up copies; Android approves deletion of each original. All I/O is off UI. */
public final class TrashStore {
    public static final long RETENTION_MILLIS = TimeUnit.DAYS.toMillis(7);
    private static final long MIN_FREE = 16L * 1024 * 1024;
    private static final int FIRST_REQUEST = 24000;
    private static final int LAST_REQUEST = 59999;
    private static final int MAX_BATCH = 80;
    private static final Object LOCK = new Object();
    private static final Set<Integer> ACTIVE = new HashSet<>();

    private final Context context;
    private final ContentResolver resolver;
    private final File root;

    public TrashStore(Context context) {
        this.context = context.getApplicationContext();
        resolver = this.context.getContentResolver();
        root = new File(this.context.getNoBackupFilesDir(), "clara-trash-v1");
    }

    public static final class OriginalPhotoPermissionException extends IOException {
        private static final long serialVersionUID = 1L;
        private OriginalPhotoPermissionException(Exception cause) {
            super("Android no permite leer la foto original con todos sus metadatos. La foto se conserva.", cause);
        }
    }

    public static final class DeleteRequest {
        public final PendingIntent intent;
        public final int requestCode;
        private DeleteRequest(PendingIntent intent, int requestCode) {
            this.intent = intent;
            this.requestCode = requestCode;
        }
    }

    public static final class Entry {
        public final String id;
        public final String name;
        public final String mime;
        public final long trashedAt;
        public final long expiresAt;
        public final long size;
        public final boolean video;
        public final boolean recovery;
        /** Private path for in-process thumbnails/preview only. Never share it or pass it outside the app. */
        public final File file;
        private final File batch;
        private final JSONObject json;

        private Entry(File batch, JSONObject json) throws IOException {
            this.batch = batch;
            this.json = json;
            String token = json.optString("token");
            if (!token.matches("[a-f0-9-]{36}")) throw new IOException("Identidad de item inválida");
            id = batch.getName() + "/" + token;
            file = new File(batch, token + ".data");
            name = safeName(json.optString("name"), "Archivo");
            mime = json.optString("mime", "application/octet-stream");
            video = mime.startsWith("video/");
            size = json.optLong("size", file.length());
            String state = json.optString("state", "pending");
            recovery = !"trash".equals(state);
            trashedAt = json.optLong("trashedAt", 0L);
            expiresAt = recovery ? Long.MAX_VALUE : addRetention(trashedAt);
        }
    }

    public static boolean isDeleteRequest(int requestCode) {
        return requestCode >= FIRST_REQUEST && requestCode <= LAST_REQUEST;
    }

    /**
     * Stages a verified copy for every URI, then creates (but does not launch) Android's prompt.
     * Do not send a request using any code other than the returned requestCode.
     */
    public DeleteRequest prepareDelete(List<Uri> originals) throws IOException {
        if (originals == null || originals.isEmpty() || originals.size() > MAX_BATCH) {
            throw new IOException("Elige entre 1 y " + MAX_BATCH + " archivos.");
        }
        synchronized (LOCK) {
            ensureDirectory(root);
            if (!ACTIVE.isEmpty()) throw new IOException("Ya hay una solicitud de papelera pendiente.");
            final ArrayList<Uri> ids = new ArrayList<>(new java.util.LinkedHashSet<>(originals));
            for (Uri u : ids) validateOriginalUri(u);
            final int code = nextCode();
            final String dirName = "batch-" + code + "-" + UUID.randomUUID();
            final File draft = new File(root, ".draft-" + dirName);
            final File batch = new File(root, dirName);
            ensureDirectory(draft);
            boolean committed = false;
            try {
                final JSONArray staged = new JSONArray();
                final ArrayList<Uri> concreteUris = new ArrayList<>();
                final Set<Uri> seenUris = new HashSet<>();
                for (Uri supplied : ids) {
                    final Source source = source(supplied);
                    final Uri uri = onConcreteVolume(supplied, source);
                    if (!seenUris.add(uri)) continue;
                    concreteUris.add(uri);
                    final String token = UUID.randomUUID().toString();
                    final File copied = new File(draft, token + ".data");
                    Fingerprint fingerprint;
                    try (InputStream input = openOriginal(uri, source.mime);
                         FileOutputStream output = new FileOutputStream(copied)) {
                        if (input == null) throw new IOException("No se pudo abrir el original.");
                        fingerprint = stream(input, output, root);
                        output.getFD().sync();
                    }
                    if (fingerprint.bytes <= 0 || (source.size >= 0 && source.size != fingerprint.bytes)) {
                        throw new IOException("El original cambió o quedó incompleto. No se borró.");
                    }
                    if (!fingerprint.same(localFingerprint(copied))) {
                        throw new IOException("No se pudo verificar la copia. No se borró.");
                    }
                    Source after = source(uri);
                    if (!source.sameFile(after)) throw new IOException("El original cambió. No se borró.");
                    JSONObject row = new JSONObject()
                        .put("token", token).put("uri", uri.toString()).put("state", "pending")
                        .put("name", source.name).put("mime", source.mime).put("path", source.path)
                        .put("taken", source.taken).put("size", fingerprint.bytes)
                        .put("sha256", fingerprint.hex()).put("createdAt", System.currentTimeMillis());
                    staged.put(row);
                }
                // Materialize the journal before any OS request can be delivered.
                writeManifest(draft, new JSONObject().put("version", 1).put("requestCode", code).put("items", staged));
                syncDirectory(draft);
                if (!draft.renameTo(batch)) throw new IOException("No se pudo guardar la copia en papelera.");
                syncDirectory(root);
                try {
                    PendingIntent request = MediaStore.createDeleteRequest(resolver, concreteUris);
                    if (request == null) throw new IOException("Android no pudo preparar la confirmación.");
                    ACTIVE.add(code);
                    committed = true;
                    return new DeleteRequest(request, code);
                } catch (RuntimeException e) {
                    throw new IOException("Android no permite mover estos archivos a la papelera.", e);
                }
            } catch (JSONException e) {
                throw new IOException("No se pudo registrar la copia.", e);
            } finally {
                if (!committed) {
                    // No request was returned to a caller, thus it cannot have deleted originals.
                    deleteUnlaunched(draft);
                    deleteUnlaunched(batch);
                }
            }
        }
    }

    /** The launch was interrupted before a caller could handle the result. Keep the copy for recovery. */
    public static void abandonInFlight(int requestCode) {
        synchronized (LOCK) { ACTIVE.remove(requestCode); }
    }

    /**
     * Complete only the matching Android result. For a cancellation we remove a private copy
     * solely when we independently confirm that the original still has those same bytes.
     */
    public int completeDelete(int requestCode, boolean confirmed) throws IOException {
        if (!isDeleteRequest(requestCode)) return 0;
        synchronized (LOCK) {
            try {
                final File batch = findBatch(requestCode);
                if (batch == null) return 0; // An old result cannot apply to a different batch.
                JSONObject manifest = manifest(batch);
                JSONArray items = rows(manifest);
                if (manifest.optBoolean("resultHandled")) return manifest.optInt("moved", 0);
                int moved = 0;
                long when = System.currentTimeMillis();
                List<File> canceledCopies = new ArrayList<>();
                for (int i = 0; i < items.length(); i++) {
                    JSONObject row = items.optJSONObject(i);
                    if (row == null || !"pending".equals(row.optString("state"))) continue;
                    Entry entry = new Entry(batch, row);
                    if (!entry.file.isFile()) continue;
                    // Some MediaProvider revisions report RESULT_OK even if an individual
                    // operation failed. Check that the old URI disappeared before timing a move.
                    if (confirmed && originalPresence(row) == 0) {
                        row.put("state", "trash").put("trashedAt", when);
                        moved++;
                    } else if (originalStillIdentical(row)) {
                        row.put("state", "canceled");
                        canceledCopies.add(entry.file);
                    } else {
                        row.put("state", "recovery");
                    }
                }
                manifest.put("resultHandled", true).put("moved", moved);
                writeManifest(batch, manifest);
                for (File copy : canceledCopies) if (copy.isFile()) copy.delete();
                pruneBatch(batch);
                if (moved > 0) {
                    try { TrashWorker.scheduleExpiry(context, addRetention(when)); }
                    catch (RuntimeException ignored) { /* periodic/foreground cleanup is the fallback */ }
                }
                return moved;
            } catch (JSONException e) {
                throw new IOException("No se pudo registrar la respuesta; la copia queda conservada.", e);
            } finally {
                ACTIVE.remove(requestCode);
            }
        }
    }

    /** Recovery records do not expire because the app cannot know whether their originals survived. */
    public List<Entry> list() throws IOException {
        synchronized (LOCK) {
            cleanupExpiredLocked(System.currentTimeMillis());
            ArrayList<Entry> result = new ArrayList<>();
            for (File batch : batches()) {
                JSONObject manifest = manifest(batch);
                if (ACTIVE.contains(manifest.optInt("requestCode", -1))) continue;
                JSONArray items = rows(manifest);
                for (int i = 0; i < items.length(); i++) {
                    JSONObject row = items.optJSONObject(i);
                    if (row == null || finalState(row)) continue;
                    Entry entry = new Entry(batch, row);
                    if (entry.file.isFile()) result.add(entry);
                }
            }
            result.sort(Comparator.comparingLong((Entry e) -> e.trashedAt > 0
                ? e.trashedAt : e.json.optLong("createdAt")).reversed().thenComparing(e -> e.name));
            return Collections.unmodifiableList(result);
        }
    }

    /** Restore via a new MediaStore row, preserving original bytes and clearing IS_PENDING only after verification. */
    public Uri restore(Entry selected) throws IOException {
        synchronized (LOCK) {
            cleanupExpiredLocked(System.currentTimeMillis());
            Entry entry = reread(selected);
            if (!entry.file.isFile()) throw new IOException("El archivo ya no está en la papelera.");
            if (!isMediaType(entry.mime)) throw new IOException("Tipo de archivo no válido.");
            Fingerprint old = localFingerprint(entry.file);
            if (!matchesJournal(old, entry.json)) throw new IOException("No se pudo verificar el archivo. No se eliminó.");
            final boolean video = entry.video;
            Uri collection = video ? MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                : MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
            ContentValues target = new ContentValues();
            target.put(MediaStore.MediaColumns.DISPLAY_NAME, entry.name);
            target.put(MediaStore.MediaColumns.MIME_TYPE, entry.mime);
            target.put(MediaStore.MediaColumns.RELATIVE_PATH, restoreFolder(entry.json.optString("path"), video));
            target.put(MediaStore.MediaColumns.IS_PENDING, 1);
            long taken = entry.json.optLong("taken");
            if (taken > 0) target.put(MediaStore.MediaColumns.DATE_TAKEN, taken);
            Uri restored = null;
            boolean published = false;
            try {
                restored = resolver.insert(collection, target);
                if (restored == null) throw new IOException("No se pudo crear el archivo restaurado.");
                Fingerprint written;
                try (InputStream input = new FileInputStream(entry.file);
                     OutputStream output = resolver.openOutputStream(restored, "w")) {
                    if (output == null) throw new IOException("No se pudo escribir el archivo restaurado.");
                    written = stream(input, output, null);
                    output.flush();
                }
                if (!old.same(written)) throw new IOException("La copia restaurada quedó incompleta.");
                try (InputStream verify = resolver.openInputStream(restored)) {
                    if (verify == null || !old.same(stream(verify, null, null))) {
                        throw new IOException("Android no confirmó los mismos bytes tras restaurar.");
                    }
                }
                ContentValues visible = new ContentValues();
                visible.put(MediaStore.MediaColumns.IS_PENDING, 0);
                if (resolver.update(restored, visible, null, null) != 1) {
                    throw new IOException("Android no pudo publicar el archivo restaurado.");
                }
                published = true;
            } catch (RuntimeException e) {
                throw new IOException("No se pudo restaurar el original. La copia sigue en la papelera.", e);
            } finally {
                if (!published && restored != null) {
                    try { resolver.delete(restored, null, null); } catch (RuntimeException ignored) {
                        // IS_PENDING stays hidden and Android eventually expires pending inserts.
                    }
                }
            }
            // A published copy is safe. Never report a successful publish as a failed restore
            // just because private metadata cleanup was interrupted.
            try { retire(entry, "restored"); } catch (IOException ignored) { /* duplicate kept conservatively */ }
            return restored;
        }
    }

    /** Permanent deletion of a confirmed private trash record only; caller must show confirmation. */
    public void purge(Entry selected) throws IOException {
        synchronized (LOCK) {
            Entry entry = reread(selected);
            if (entry.recovery) throw new IOException("Restaura primero esta copia de recuperación.");
            retire(entry, "purged");
        }
    }

    /** Caller shows destructive confirmation. Pending/uncertain copies are never emptied. */
    public void empty() throws IOException {
        synchronized (LOCK) {
            purgeMatching(Long.MAX_VALUE);
        }
    }

    public void cleanupExpired() throws IOException {
        synchronized (LOCK) {
            cleanupExpiredLocked(System.currentTimeMillis());
        }
    }

    private void cleanupExpiredLocked(long now) throws IOException {
        purgeMatching(now);
        // Only a draft directory left before committing a request is certainly disposable.
        File[] drafts = root.listFiles((dir, name) -> name.startsWith(".draft-batch-"));
        if (drafts != null) for (File draft : drafts) deleteUnlaunched(draft);
    }

    private void purgeMatching(long now) throws IOException {
        for (File batch : batches()) {
            JSONObject manifest = manifest(batch);
            if (ACTIVE.contains(manifest.optInt("requestCode", -1))) continue;
            JSONArray items = rows(manifest);
            ArrayList<File> deletable = new ArrayList<>();
            boolean changed = false;
            for (int i = 0; i < items.length(); i++) {
                JSONObject row = items.optJSONObject(i);
                if (row == null) continue;
                Entry entry = new Entry(batch, row);
                if (!entry.recovery && entry.trashedAt > 0 && entry.expiresAt <= now) {
                    if (entry.file.isFile() && !entry.file.delete()) continue;
                    try { row.put("state", "purged"); }
                    catch (JSONException e) { throw new IOException(e); }
                    changed = true;
                } else if (discardedState(row)) {
                    deletable.add(entry.file);
                }
            }
            if (changed) writeManifest(batch, manifest);
            for (File f : deletable) if (f.isFile()) f.delete();
            pruneBatch(batch);
        }
    }

    private static boolean discardedState(JSONObject row) {
        final String s = row.optString("state");
        return "purged".equals(s) || "restored".equals(s) || "canceled".equals(s);
    }

    private static boolean finalState(JSONObject row) { return discardedState(row); }

    private void retire(Entry item, String state) throws IOException {
        JSONObject manifest = manifest(item.batch);
        JSONArray items = rows(manifest);
        String token = item.json.optString("token");
        for (int i = 0; i < items.length(); i++) {
            JSONObject row = items.optJSONObject(i);
            if (row == null || !token.equals(row.optString("token"))) continue;
            try { row.put("state", state); } catch (JSONException e) { throw new IOException(e); }
            writeManifest(item.batch, manifest);
            if (item.file.isFile() && !item.file.delete()) throw new IOException("No se pudo retirar la copia local.");
            pruneBatch(item.batch);
            return;
        }
    }

    private Entry reread(Entry selected) throws IOException {
        if (selected == null || selected.batch == null || !root.equals(selected.batch.getParentFile())) {
            throw new IOException("Archivo inválido.");
        }
        JSONObject m = manifest(selected.batch);
        if (ACTIVE.contains(m.optInt("requestCode", -1))) throw new IOException("Android aún está confirmando el cambio.");
        JSONArray items = rows(m);
        for (int i = 0; i < items.length(); i++) {
            JSONObject row = items.optJSONObject(i);
            if (row == null || finalState(row)) continue;
            Entry current = new Entry(selected.batch, row);
            if (current.id.equals(selected.id)) return current;
        }
        throw new IOException("El archivo ya no está en la papelera.");
    }

    // 0: vanished from an attached volume, 1: visible, -1: unavailable/permission/unknown.
    private int originalPresence(JSONObject row) {
        try {
            Uri uri = Uri.parse(row.optString("uri"));
            validateOriginalUri(uri);
            if (!MediaStore.getExternalVolumeNames(context).contains(uri.getPathSegments().get(0))) return -1;
            try (Cursor c = resolver.query(uri, new String[]{MediaStore.MediaColumns._ID}, null, null, null)) {
                if (c == null) return -1;
                return c.moveToFirst() ? 1 : 0;
            }
        } catch (Exception ignored) { return -1; }
    }

    private boolean originalStillIdentical(JSONObject row) {
        try {
            Uri uri = Uri.parse(row.optString("uri"));
            validateOriginalUri(uri);
            try (InputStream original = openOriginal(uri, row.optString("mime"))) {
                return original != null && matchesJournal(stream(original, null, null), row);
            }
        } catch (Exception ignored) {
            // Access changes, ejection of an SD card, or a crash are all uncertain, never proof.
            return false;
        }
    }

    private boolean matchesJournal(Fingerprint bytes, JSONObject row) {
        return bytes.bytes == row.optLong("size", -1) && bytes.hex().equals(row.optString("sha256"));
    }

    private static void validateOriginalUri(Uri uri) throws IOException {
        if (uri == null || !"content".equals(uri.getScheme()) || !MediaStore.AUTHORITY.equals(uri.getAuthority())
            || uri.getPathSegments().size() < 4 || !uri.getLastPathSegment().matches("[0-9]+")) {
            throw new IOException("Android necesita una referencia local de foto o video.");
        }
    }

    private InputStream openOriginal(Uri uri, String mime) throws IOException {
        if (!mime.startsWith("image/")) return resolver.openInputStream(uri);
        // Android otherwise may silently redact GPS EXIF before opening the photo. Keep the
        // shared original unless its full bytes are readable; location is never inspected.
        try {
            return resolver.openInputStream(MediaStore.setRequireOriginal(uri));
        } catch (SecurityException | UnsupportedOperationException exception) {
            throw new OriginalPhotoPermissionException(exception);
        } catch (java.io.FileNotFoundException exception) {
            // Some MediaProviders wrap EACCES in FileNotFoundException instead of propagating a
            // SecurityException. A missing original with permission is still a regular failure.
            if (context.checkSelfPermission(android.Manifest.permission.ACCESS_MEDIA_LOCATION)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                throw new OriginalPhotoPermissionException(exception);
            }
            throw exception;
        }
    }

    private Uri onConcreteVolume(Uri supplied, Source source) throws IOException {
        String volume = source.volume;
        if (volume == null || !MediaStore.getExternalVolumeNames(context).contains(volume)) {
            throw new IOException("El almacenamiento original no está disponible.");
        }
        final Uri collection = source.mime.startsWith("video/")
            ? MediaStore.Video.Media.getContentUri(volume) : MediaStore.Images.Media.getContentUri(volume);
        try { return ContentUris.withAppendedId(collection, Long.parseLong(supplied.getLastPathSegment())); }
        catch (NumberFormatException e) { throw new IOException("No se reconoció el archivo original.", e); }
    }

    private Source source(Uri uri) throws IOException {
        final String[] columns = {
            MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.MIME_TYPE, MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.RELATIVE_PATH, MediaStore.MediaColumns.DATE_TAKEN,
            MediaStore.MediaColumns.GENERATION_MODIFIED, MediaStore.MediaColumns.DATE_MODIFIED, MediaStore.MediaColumns.VOLUME_NAME
        };
        try (Cursor c = resolver.query(uri, columns, null, null, null)) {
            if (c == null || !c.moveToFirst()) throw new IOException("No se pudo leer el original.");
            final String type = c.isNull(1) ? resolver.getType(uri) : c.getString(1);
            if (!isMediaType(type)) throw new IOException("Solo se pueden mover fotos y videos.");
            return new Source(safeName(c.getString(0), "Archivo"), type, c.isNull(2) ? -1 : c.getLong(2),
                c.isNull(3) ? "" : c.getString(3), c.isNull(4) ? 0 : c.getLong(4),
                c.isNull(5) ? 0 : c.getLong(5), c.isNull(6) ? 0 : c.getLong(6), c.getString(7));
        } catch (RuntimeException exception) {
            throw new IOException("No hay acceso al original.", exception);
        }
    }

    private static boolean isMediaType(String mime) {
        return mime != null && (mime.startsWith("image/") || mime.startsWith("video/"));
    }

    private static String safeName(String name, String fallback) {
        if (name == null) return fallback;
        String safe = name.replaceAll("[\\p{Cc}/\\\\]", "_").trim();
        if (safe.isEmpty() || ".".equals(safe) || "..".equals(safe)) return fallback;
        return safe.length() <= 180 ? safe : safe.substring(safe.length() - 180);
    }

    static long addRetention(long timestamp) {
        return timestamp > Long.MAX_VALUE - RETENTION_MILLIS ? Long.MAX_VALUE : timestamp + RETENTION_MILLIS;
    }

    static String restoreFolder(String path, boolean video) {
        final String fallback = (video ? Environment.DIRECTORY_MOVIES : Environment.DIRECTORY_PICTURES)
            + "/Galería APK/";
        if (path == null || path.isEmpty() || path.length() > 230 || path.contains("\\") || path.startsWith("/")) return fallback;
        final String[] segments = path.split("/");
        if (segments.length == 0) return fallback;
        final String first = segments[0];
        final boolean allowed = Environment.DIRECTORY_DCIM.equals(first)
            || (video ? Environment.DIRECTORY_MOVIES.equals(first) : Environment.DIRECTORY_PICTURES.equals(first));
        if (!allowed) return fallback;
        for (String p : segments) if (p.isEmpty() || p.startsWith(".") || !safeName(p, "").equals(p)) return fallback;
        return path.endsWith("/") ? path : path + "/";
    }

    private static final class Source {
        final String name, mime, path, volume;
        final long size, taken, generation, modified;
        Source(String name, String mime, long size, String path, long taken, long generation, long modified, String volume) {
            this.name=name; this.mime=mime; this.size=size; this.path=path; this.taken=taken;
            this.generation=generation; this.modified=modified; this.volume=volume;
        }
        boolean sameFile(Source b) {
            return size == b.size && generation == b.generation && modified == b.modified
                && name.equals(b.name) && mime.equals(b.mime) && path.equals(b.path) && java.util.Objects.equals(volume,b.volume);
        }
    }

    private static final class Fingerprint {
        final long bytes;
        final byte[] digest;
        Fingerprint(long bytes, byte[] digest) { this.bytes = bytes; this.digest = digest; }
        boolean same(Fingerprint b) { return bytes == b.bytes && MessageDigest.isEqual(digest, b.digest); }
        String hex() {
            StringBuilder result = new StringBuilder(digest.length * 2);
            for (byte b : digest) result.append(String.format(Locale.ROOT, "%02x", b & 0xff));
            return result.toString();
        }
    }

    private static Fingerprint stream(InputStream in, OutputStream out, File budget) throws IOException {
        final MessageDigest md;
        try { md = MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException e) { throw new IOException(e); }
        byte[] bytes = new byte[128 * 1024];
        long count = 0L, checkSpaceAt = 0L;
        int n;
        while ((n = in.read(bytes)) != -1) {
            if (budget != null && count >= checkSpaceAt) {
                if (new StatFs(budget.getPath()).getAvailableBytes() < MIN_FREE + n) {
                    throw new IOException("Falta espacio para una copia segura. No se borró el original.");
                }
                checkSpaceAt = count + 4L * 1024 * 1024;
            }
            if (Thread.currentThread().isInterrupted()) throw new IOException("Operación interrumpida.");
            if (out != null) out.write(bytes, 0, n);
            md.update(bytes, 0, n);
            count += n;
        }
        return new Fingerprint(count, md.digest());
    }

    private static Fingerprint localFingerprint(File file) throws IOException {
        try (InputStream input = new FileInputStream(file)) { return stream(input, null, null); }
    }

    private int nextCode() throws IOException {
        AtomicFile af = new AtomicFile(new File(root, "seq"));
        int n = FIRST_REQUEST - 1;
        try {
            n = Integer.parseInt(new String(af.readFully(), StandardCharsets.US_ASCII));
        } catch (java.io.FileNotFoundException ignored) {
            // A wiped data directory can contain neither old requests nor pending copies.
        } catch (NumberFormatException exception) {
            throw new IOException("No se pudo recuperar la secuencia de la papelera.", exception);
        }
        if (n < FIRST_REQUEST - 1 || n >= LAST_REQUEST) {
            throw new IOException("No se pudo generar un identificador nuevo.");
        }
        int code = n + 1;
        atomicWrite(af, String.valueOf(code).getBytes(StandardCharsets.US_ASCII));
        return code;
    }

    private File[] batches() {
        File[] matches = root.listFiles((dir, name) -> name.matches("batch-[0-9]{5}-[a-f0-9-]{36}"));
        return matches == null ? new File[0] : matches;
    }

    private File findBatch(int requestCode) throws IOException {
        File found = null;
        for (File dir : batches()) {
            if (!dir.getName().startsWith("batch-" + requestCode + "-")) continue;
            if (found != null) throw new IOException("Solicitud de papelera ambigua.");
            found = dir;
        }
        return found;
    }

    private static void ensureDirectory(File directory) throws IOException {
        if (!directory.isDirectory() && !directory.mkdirs()) {
            throw new IOException("No se pudo abrir la papelera privada.");
        }
    }

    private static void pruneBatch(File batch) {
        File[] files = batch.listFiles((dir, name) -> name.endsWith(".data"));
        if (files != null && files.length == 0) deleteUnlaunched(batch);
    }

    private static void deleteUnlaunched(File dir) {
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File f : children) if (f.isFile()) f.delete();
        dir.delete();
    }

    private static AtomicFile manifestFile(File batch) { return new AtomicFile(new File(batch, "manifest.json")); }

    private static JSONObject manifest(File batch) throws IOException {
        try {
            return new JSONObject(new String(manifestFile(batch).readFully(), StandardCharsets.UTF_8));
        } catch (JSONException e) {
            throw new IOException("No se pudo leer un registro. No se eliminó ninguna copia.", e);
        }
    }

    private static JSONArray rows(JSONObject manifest) throws IOException {
        JSONArray result = manifest.optJSONArray("items");
        if (result == null) throw new IOException("Falta el inventario de esta solicitud.");
        return result;
    }

    private static void writeManifest(File dir, JSONObject manifest) throws IOException {
        final AtomicFile target = manifestFile(dir);
        final byte[] encoded = manifest.toString().getBytes(StandardCharsets.UTF_8);
        atomicWrite(target, encoded);
        if (!MessageDigest.isEqual(encoded, target.readFully())) throw new IOException("No se pudo verificar el registro.");
    }

    private static void syncDirectory(File directory) throws IOException {
        FileDescriptor fd = null;
        try {
            if (!directory.isDirectory()) throw new IOException("La carpeta de papelera no existe.");
            fd = Os.open(directory.getPath(), OsConstants.O_RDONLY, 0);
            Os.fsync(fd);
        } catch (ErrnoException e) {
            throw new IOException("No se pudo asegurar el almacenamiento privado; no se borró el original.", e);
        } finally {
            if (fd != null) try { Os.close(fd); } catch (ErrnoException ignored) { }
        }
    }

    private static void atomicWrite(AtomicFile file, byte[] bytes) throws IOException {
        FileOutputStream out = file.startWrite();
        try {
            out.write(bytes);
            out.getFD().sync();
            file.finishWrite(out);
        } catch (IOException e) {
            file.failWrite(out);
            throw e;
        }
    }
}
