package cl.garces.galeriaclara;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.JsonReader;
import android.util.JsonToken;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.StringReader;
import java.lang.ref.WeakReference;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import javax.net.ssl.HttpsURLConnection;

/** First-party GitHub APK channel. All networking and archive validation runs off the UI thread. */
public final class UpdateController {
    private static final String AUTO = "automaticas";
    private static final String LAST = "ultima_revision";
    private static final String CACHED = "candidata";
    private static final String MIME_APK = "application/vnd.android.package-archive";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final ScheduledExecutorService DEADLINES = Executors.newSingleThreadScheduledExecutor();
    private static WeakReference<Activity> screen = new WeakReference<>(null);
    // Owned by the main thread.
    private static boolean busy;
    private static long offered, lastManual = -60_000;
    private static Release ready;

    private record Release(long code, String name, String apk, String hash) {}

    public static void onResume(Activity activity) {
        screen = new WeakReference<>(activity);
        SharedPreferences prefs = preferences(activity);
        if (!prefs.getBoolean(AUTO, true)) return;
        scheduleOffer();
        if (ready == null && prefs.contains(CACHED)) recover(activity);
        else if (UpdatePolicy.due(System.currentTimeMillis(), prefs.getLong(LAST, 0)))
            check(activity, false);
    }

    public static void showSettings(Activity activity) {
        screen = new WeakReference<>(activity);
        SharedPreferences prefs = preferences(activity);
        boolean auto = prefs.getBoolean(AUTO, true);
        var choice = new android.widget.CheckBox(activity);
        choice.setText("Revisar y descargar automáticamente en red no medida");
        choice.setPaddingRelative(24, 12, 24, 12);
        choice.setChecked(auto);
        choice.setOnCheckedChangeListener((button, checked) -> {
            prefs.edit().putBoolean(AUTO, checked).apply();
            if (checked) onResume(activity);
        });
        var dialog = new AlertDialog.Builder(activity).setTitle("Actualizaciones")
                .setView(choice).setNegativeButton("Cerrar", null);
        if (ready == null) dialog.setPositiveButton("Buscar ahora", (d, w) -> startManual(activity));
        else dialog.setNeutralButton("Buscar", (d, w) -> startManual(activity))
                .setPositiveButton("Instalar " + ready.name, (d, w) -> showOffer(activity));
        dialog.show();
    }

    private static void startManual(Activity activity) {
        Network network = activeNetwork(activity);
        if (network != null && !unmetered(activity, network)) {
            new AlertDialog.Builder(activity).setTitle("Conexión medida")
                    .setMessage("La descarga puede usar hasta 32 MB de tu plan. ¿Buscar igual?")
                    .setNegativeButton("Cancelar", null)
                    .setPositiveButton("Buscar", (d, w) -> check(activity, true)).show();
        } else check(activity, true);
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("actualizacion", Context.MODE_PRIVATE);
    }

    private static void check(Activity activity, boolean manual) {
        if (busy) {
            if (manual) toast(activity, "Hay una comprobación en curso.");
            return;
        }
        Context context = activity.getApplicationContext();
        Network network = activeNetwork(context);
        if (network == null || (!manual && !unmetered(context, network))) {
            if (manual) toast(activity, "No hay conexión para buscar actualizaciones.");
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (manual && now - lastManual < 30_000) {
            toast(activity, "Espera un momento antes de volver a buscar.");
            return;
        }
        if (manual) lastManual = now;
        SharedPreferences prefs = preferences(context);
        prefs.edit().putLong(LAST, System.currentTimeMillis()).apply();
        busy = true;
        if (manual) toast(activity, "Buscando actualización…");
        IO.execute(() -> {
            Release downloaded = null;
            String status = "La galería está al día.";
            try {
                BooleanSupplier proceed = () -> manual ||
                        (prefs.getBoolean(AUTO, true) && unmetered(context, network));
                PackageInfo installed = installed(context);
                if (!UpdatePolicy.CERT.equals(signer(installed)))
                    throw new IOException("La copia instalada no es del canal oficial");
                ByteArrayOutputStream payload = new ByteArrayOutputStream();
                fetch(network, "actualizacion.json", payload, UpdatePolicy.META_MAX, null,
                        20_000, proceed);
                String metadata = payload.toString(StandardCharsets.UTF_8.name());
                Release release = parse(metadata);
                if (release.code > installed.getLongVersionCode()) {
                    download(context, network, release, proceed);
                    prefs.edit().putString(CACHED, metadata).apply();
                    downloaded = release;
                }
            } catch (Exception e) {
                status = "No se pudo comprobar o descargar una actualización oficial. Intenta más tarde.";
            }
            Release result = downloaded;
            String message = status;
            MAIN.post(() -> {
                busy = false;
                Activity current = screen.get();
                if (result != null) {
                    ready = result;
                    if (manual && visible(current)) showOffer(current);
                    else if (prefs.getBoolean(AUTO, true)) scheduleOffer();
                } else if (manual && visible(current)) toast(current, message);
            });
        });
    }

    private static void recover(Activity activity) {
        if (busy) return;
        busy = true;
        Context context = activity.getApplicationContext();
        SharedPreferences prefs = preferences(context);
        IO.execute(() -> {
            Release cached = null;
            try {
                Release release = parse(prefs.getString(CACHED, ""));
                verifyFile(context, verified(context, release), release);
                cached = release;
            } catch (Exception ignored) {
                prefs.edit().remove(CACHED).apply();
                prune(context, null);
            }
            Release result = cached;
            MAIN.post(() -> {
                busy = false;
                ready = result;
                Activity current = screen.get();
                if (visible(current)) onResume(current);
            });
        });
    }

    private static Release parse(String json) throws IOException {
        long code = -1;
        String name = null, apk = null, hash = null;
        HashSet<String> keys = new HashSet<>();
        try (JsonReader reader = new JsonReader(new StringReader(json))) {
            reader.setLenient(false);
            reader.beginObject();
            while (reader.hasNext()) {
                String field = reader.nextName();
                if (!keys.add(field)) throw new IOException("Campo duplicado");
                switch (field) {
                    case "versionCode":
                        if (reader.peek() != JsonToken.NUMBER) throw new IOException("Código inválido");
                        String token = reader.nextString();
                        if (!token.matches("[1-9][0-9]{0,9}")) throw new IOException("Código inválido");
                        code = Long.parseLong(token);
                        break;
                    case "versionName": name = readString(reader); break;
                    case "apk": apk = readString(reader); break;
                    case "sha256": hash = readString(reader); break;
                    default: throw new IOException("Campo no admitido");
                }
            }
            reader.endObject();
            if (reader.peek() != JsonToken.END_DOCUMENT ||
                    !UpdatePolicy.valid(code, name, apk, hash)) throw new IOException("Canal inválido");
        }
        return new Release(code, name, apk, hash.toLowerCase(Locale.ROOT));
    }

    private static String readString(JsonReader reader) throws IOException {
        if (reader.peek() != JsonToken.STRING) throw new IOException("Valor inválido");
        return reader.nextString();
    }

    private static ConnectivityManager connectivity(Context context) {
        return (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
    }

    private static Network activeNetwork(Context context) {
        return connectivity(context).getActiveNetwork();
    }

    private static boolean unmetered(Context context, Network network) {
        NetworkCapabilities caps = connectivity(context).getNetworkCapabilities(network);
        return network.equals(activeNetwork(context)) && caps != null &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }

    private static void fetch(Network network, String leaf, OutputStream out, int max,
                              MessageDigest hash, long timeout, BooleanSupplier proceed) throws IOException {
        if (!proceed.getAsBoolean()) throw new IOException("Conexión no habilitada");
        URL url = new URL(UpdatePolicy.BASE + leaf);
        HttpsURLConnection connection = (HttpsURLConnection) network.openConnection(url);
        connection.setInstanceFollowRedirects(false);
        connection.setUseCaches(false);
        connection.setConnectTimeout(7_000);
        connection.setReadTimeout(7_000);
        connection.setRequestProperty("Accept-Encoding", "identity");
        long deadline = SystemClock.elapsedRealtime() + timeout;
        ScheduledFuture<?> cancel = DEADLINES.schedule(connection::disconnect, timeout, TimeUnit.MILLISECONDS);
        try {
            if (connection.getResponseCode() != 200) throw new IOException("Respuesta no válida");
            long length = connection.getContentLengthLong();
            if (length == 0 || length > max || (connection.getContentEncoding() != null &&
                    !"identity".equalsIgnoreCase(connection.getContentEncoding())))
                throw new IOException("Tamaño o codificación inválida");
            try (var in = connection.getInputStream()) {
                long count = UpdatePolicy.copyBounded(in, out, max, hash,
                        () -> SystemClock.elapsedRealtime() < deadline && proceed.getAsBoolean());
                if (count == 0 || (length >= 0 && count != length))
                    throw new IOException("Descarga incompleta");
            }
        } finally {
            cancel.cancel(false);
            connection.disconnect();
        }
    }

    private static File updateDir(Context context) {
        return new File(context.getCacheDir(), "actualizacion");
    }

    private static File verified(Context context, Release release) {
        return new File(new File(updateDir(context), "verificada"), release.code + "-" + release.apk);
    }

    private static void prune(Context context, File keep) {
        File[] files = new File(updateDir(context), "verificada").listFiles();
        if (files != null) for (File f : files)
            if (!f.equals(keep) && f.isFile() && f.getName().endsWith(".apk")) f.delete();
    }

    private static void download(Context context, Network network, Release release,
                                 BooleanSupplier proceed) throws Exception {
        File target = verified(context, release);
        if (target.isFile()) {
            try {
                verifyFile(context, target, release);
                prune(context, target);
                return;
            } catch (Exception ignored) {
                if (!target.delete()) throw new IOException("No se pudo limpiar la descarga anterior");
            }
        }
        File folder = target.getParentFile();
        if ((!folder.isDirectory() && !folder.mkdirs())) throw new IOException("Caché no disponible");
        // Staging never appears under the FileProvider directory.
        File partial = new File(updateDir(context), "pendiente.apk");
        try {
            MessageDigest hash = MessageDigest.getInstance("SHA-256");
            try (FileOutputStream out = new FileOutputStream(partial)) {
                fetch(network, release.apk, out, UpdatePolicy.APK_MAX, hash, 120_000, proceed);
            }
            if (!release.hash.equals(UpdatePolicy.hex(hash.digest())) || !proceed.getAsBoolean())
                throw new IOException("Descarga no válida");
            verifyArchive(context, partial, release);
            if (!partial.renameTo(target)) throw new IOException("No se pudo preparar la actualización");
            prune(context, target);
        } finally {
            if (partial.isFile()) partial.delete();
        }
    }

    private static PackageInfo installed(Context context) throws PackageManager.NameNotFoundException {
        return context.getPackageManager().getPackageInfo(context.getPackageName(),
                PackageManager.GET_SIGNING_CERTIFICATES);
    }

    private static String signer(PackageInfo info) throws Exception {
        if (info == null || info.signingInfo == null || info.signingInfo.hasMultipleSigners()) return "";
        Signature[] signers = info.signingInfo.getApkContentsSigners();
        if (signers == null || signers.length != 1) return "";
        return UpdatePolicy.hex(MessageDigest.getInstance("SHA-256").digest(signers[0].toByteArray()));
    }

    private static void verifyArchive(Context context, File file, Release release) throws Exception {
        PackageInfo actual = installed(context);
        PackageInfo candidate = context.getPackageManager().getPackageArchiveInfo(file.getAbsolutePath(),
                PackageManager.GET_SIGNING_CERTIFICATES);
        if (candidate == null || !UpdatePolicy.PACKAGE.equals(actual.packageName) ||
                !UpdatePolicy.identityAllowed(candidate.packageName, candidate.getLongVersionCode(),
                        candidate.versionName, signer(candidate), actual.getLongVersionCode(),
                        signer(actual), release.code, release.name))
            throw new IOException("Paquete, versión o firma no admitidos");
    }

    private static void verifyFile(Context context, File file, Release release) throws Exception {
        if (!file.isFile() || file.length() <= 0 || file.length() > UpdatePolicy.APK_MAX)
            throw new IOException("Archivo no disponible");
        MessageDigest hash = MessageDigest.getInstance("SHA-256");
        try (var in = new FileInputStream(file)) {
            UpdatePolicy.copyBounded(in, null, UpdatePolicy.APK_MAX,
                    hash, () -> true);
        }
        if (!release.hash.equals(UpdatePolicy.hex(hash.digest()))) throw new IOException("SHA-256 inválido");
        verifyArchive(context, file, release);
    }

    private static void scheduleOffer() {
        MAIN.postDelayed(() -> {
            Activity activity = screen.get();
            if (visible(activity) && preferences(activity).getBoolean(AUTO, true) &&
                    ready != null && ready.code != offered) {
                offered = ready.code;
                toast(activity, "Actualización " + ready.name + " lista. Instálala en Actualizaciones.");
            }
        }, 500);
    }

    private static void showOffer(Activity activity) {
        Release release = ready;
        if (release == null || activity.isFinishing() || activity.isDestroyed()) return;
        offered = release.code;
        new AlertDialog.Builder(activity).setTitle("Actualización disponible")
                .setMessage("La versión " + release.name + " está lista. Android te pedirá confirmar la instalación.")
                .setNegativeButton("Ahora no", null)
                .setPositiveButton("Instalar", (d, w) -> prepareInstall(activity, release))
                .show();
    }

    private static void prepareInstall(Activity activity, Release release) {
        if (busy) {
            toast(activity, "Espera a que termine la comprobación.");
            return;
        }
        if (!activity.getPackageManager().canRequestPackageInstalls()) {
            new AlertDialog.Builder(activity).setTitle("Permiso de Android")
                    .setMessage("Android bloquea esta instalación. Si decides permitirla para Galería APK, vuelve a Actualizaciones y pulsa Instalar otra vez.")
                    .setNegativeButton("Cancelar", null)
                    .setPositiveButton("Abrir ajustes", (d, w) -> {
                        try {
                            activity.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:" + activity.getPackageName())));
                        } catch (RuntimeException error) {
                            toast(activity, "No se pudo abrir ese ajuste de Android.");
                        }
                    }).show();
            return;
        }
        busy = true;
        Context context = activity.getApplicationContext();
        IO.execute(() -> {
            File file = verified(context, release);
            try {
                verifyFile(context, file, release);
                MAIN.post(() -> {
                    busy = false;
                    Activity current = screen.get();
                    if (!visible(current) || activity != current) return;
                    try {
                        Uri uri = FileProvider.getUriForFile(context, context.getPackageName() +
                                ".actualizacion", file);
                        activity.startActivity(new Intent(Intent.ACTION_INSTALL_PACKAGE)
                                .setDataAndType(uri, MIME_APK)
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
                    } catch (RuntimeException error) {
                        toast(activity, "Android no pudo abrir el instalador.");
                    }
                });
            } catch (Exception e) {
                MAIN.post(() -> {
                    busy = false;
                    ready = null;
                    preferences(context).edit().remove(CACHED).apply();
                    if (visible(activity)) toast(activity, "No se pudo verificar el archivo. Búscalo otra vez.");
                });
            }
        });
    }

    private static boolean visible(Activity activity) {
        return activity != null && !activity.isFinishing() && !activity.isDestroyed() &&
                activity.hasWindowFocus();
    }

    private static void toast(Context context, String message) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show();
    }

    private UpdateController() {}
}
