package cl.garces.galeriaclara;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.ImageDecoder;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.VideoView;

import androidx.media3.common.Effect;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.effect.RgbFilter;
import androidx.media3.effect.ScaleAndRotateTransformation;
import androidx.media3.transformer.Composition;
import androidx.media3.transformer.EditedMediaItem;
import androidx.media3.transformer.EditedMediaItemSequence;
import androidx.media3.transformer.Effects;
import androidx.media3.transformer.ExportException;
import androidx.media3.transformer.ExportResult;
import androidx.media3.transformer.ProgressHolder;
import androidx.media3.transformer.Transformer;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Local edits export into a new MediaStore entry; this class never writes the input URI. */
@SuppressLint("UnsafeOptInUsageError")
public final class EditorActivity extends Activity {
    private static final int BACKGROUND = 0xff111829;
    private static final int CARD = 0xff222d41;
    private static final int MINT = 0xff75e5d3;
    private static final int SUBTLE = 0xffb6c6d9;
    private static final int FULL_EDGE = 4096;
    private static final long FULL_PIXELS = 12_000_000L;
    private static final int PREVIEW_EDGE = 1150;
    private static final String[] PHOTO_FILTERS = {"Original", "Blanco y negro", "Cálido", "Frío", "Sepia"};
    private static final String[] CROPS = {"Original", "Cuadrado 1:1", "Vertical 4:5", "Panorámico 16:9"};

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private Uri input;
    private boolean editingVideo, busy, publishing;
    private int filter, crop, rotation, imageRevision, trimStart, trimEnd, duration;
    private boolean videoPrepared, videoUnreadable;
    private LinearLayout column;
    private TextView status, trimText;
    private Button save, effectButton, cropButton, rotateButton, play, cancel;
    private ProgressBar progress;
    private ImageView still;
    private VideoView video;
    private FrameLayout viewport;
    private Bitmap previewSource;
    private File pendingVideo;
    private Transformer transformer;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(BACKGROUND);
        getWindow().setNavigationBarColor(BACKGROUND);
        String raw = getIntent().getStringExtra("uri");
        input = raw == null ? null : Uri.parse(raw);
        editingVideo = getIntent().getBooleanExtra("video", false);
        if (input == null || !"content".equals(input.getScheme())) {
            new AlertDialog.Builder(this).setMessage("No se pudo abrir este archivo de la galería.")
                    .setPositiveButton("Cerrar", (d, w) -> finish()).setOnCancelListener(d -> finish()).show();
            return;
        }
        if (state != null) {
            filter = state.getInt("filter"); rotation = state.getInt("rotation");
            crop = state.getInt("crop"); trimStart = state.getInt("start"); trimEnd = state.getInt("end");
        }
        buildUi();
        if (editingVideo) loadVideo(); else loadImage();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        out.putInt("filter", filter); out.putInt("rotation", rotation);
        out.putInt("crop", crop); out.putInt("start", trimStart); out.putInt("end", trimEnd);
        super.onSaveInstanceState(out);
    }

    private void buildUi() {
        ScrollView scroller = new ScrollView(this);
        scroller.setBackgroundColor(BACKGROUND);
        scroller.setFillViewport(true);
        column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(18), dp(12), dp(18), dp(20));
        scroller.addView(column);
        scroller.setOnApplyWindowInsetsListener((view, insets) -> {
            android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        setContentView(scroller);
        View decor = getWindow().getDecorView();
        if (decor != null && android.os.Build.VERSION.SDK_INT >= 35
                && getApplicationInfo().targetSdkVersion >= 35) scroller.requestApplyInsets();
        else scroller.setOnApplyWindowInsetsListener(null);
        TextView back = text("‹  Volver", 16, MINT);
        back.setGravity(Gravity.CENTER_VERTICAL);
        back.setMinHeight(dp(48));
        back.setContentDescription("Volver a la galería");
        back.setOnClickListener(v -> onBackPressed());
        column.addView(back);
        TextView title = text(editingVideo ? "Editar video" : "Editar foto", 27, Color.WHITE);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        column.addView(title);
        TextView note = text("La edición se guarda como una copia. Tu original no cambia.", 14, SUBTLE);
        note.setPadding(0, dp(5), 0, dp(10));
        column.addView(note);

        viewport = new FrameLayout(this);
        viewport.setBackground(bg(0xff090f1a, 14));
        viewport.setClipToOutline(true);
        int available = getResources().getDisplayMetrics().heightPixels;
        int h = Math.min(dp(320), Math.max(dp(155), (int)(available * .35f)));
        column.addView(viewport, new LinearLayout.LayoutParams(-1, h));
        if (!editingVideo) {
            still = new ImageView(this);
            still.setScaleType(ImageView.ScaleType.FIT_CENTER);
            still.setContentDescription("Vista previa de la edición");
            viewport.addView(still, new FrameLayout.LayoutParams(-1, -1));
        }

        LinearLayout edit = new LinearLayout(this);
        edit.setOrientation(LinearLayout.VERTICAL);
        edit.setPadding(0, dp(12), 0, dp(6));
        column.addView(edit);
        if (editingVideo) {
            trimText = text("Leyendo duración…", 14, SUBTLE);
            edit.addView(trimText);
            LinearLayout labels = new LinearLayout(this);
            labels.setOrientation(LinearLayout.VERTICAL);
            edit.addView(labels);
            SeekBar start = trimSlider(labels, "Inicio");
            SeekBar end = trimSlider(labels, "Final");
            if (trimEnd <= 0) end.setProgress(1000);
            else { start.setProgress(trimStart); end.setProgress(trimEnd); }
            start.setOnSeekBarChangeListener(trimChange(true));
            end.setOnSeekBarChangeListener(trimChange(false));
            play = button("Reproducir recorte", false);
            play.setEnabled(false);
            play.setOnClickListener(v -> {
                if (video == null || !videoPrepared) return;
                if (video.isPlaying()) {
                    video.pause();
                    play.setText("Reproducir recorte");
                } else {
                    video.seekTo(startMs());
                    video.start();
                    play.setText("Pausar");
                    main.removeCallbacks(previewLimit);
                    main.postDelayed(previewLimit, 100);
                }
            });
            edit.addView(play);
            TextView tip = text("La vista previa reproduce el tramo original. Los efectos se ven en la copia exportada.", 12, SUBTLE);
            tip.setPadding(0, dp(6), 0, 0);
            edit.addView(tip);
        }
        LinearLayout operations = new LinearLayout(this);
        operations.setOrientation(LinearLayout.VERTICAL);
        edit.addView(operations);
        effectButton = button(effectLabel(), false);
        effectButton.setOnClickListener(v -> chooseEffect());
        operations.addView(effectButton);
        rotateButton = button(rotationLabel(), false);
        rotateButton.setOnClickListener(v -> {
            rotation = (rotation + 90) % 360;
            rotateButton.setText(rotationLabel());
            if (!editingVideo) renderPreview();
        });
        operations.addView(rotateButton);
        if (!editingVideo) {
            cropButton = button("Recorte: " + CROPS[crop], false);
            cropButton.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("Recorte centrado")
                    .setSingleChoiceItems(CROPS, crop, (dialog, which) -> {
                        crop = which; cropButton.setText("Recorte: " + CROPS[crop]); dialog.dismiss(); renderPreview();
                    }).setNegativeButton("Cerrar", null).show());
            operations.addView(cropButton);
            TextView hint = text("Las copias PNG son fijas (no conservan animación ni metadatos) y de hasta 4096 px por lado.", 12, SUBTLE);
            hint.setPadding(0, dp(6), 0, 0);
            operations.addView(hint);
        }
        save = button(editingVideo ? "Guardar copia MP4" : "Guardar copia PNG", true);
        save.setEnabled(false);
        save.setOnClickListener(v -> { if (editingVideo) exportVideo(); else exportPhoto(); });
        column.addView(save);
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setVisibility(View.GONE);
        column.addView(progress);
        cancel = button("Cancelar exportación", false);
        cancel.setVisibility(View.GONE);
        cancel.setOnClickListener(v -> cancelVideo());
        column.addView(cancel);
        status = text("", 14, SUBTLE);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setPadding(0, dp(9), 0, dp(8));
        column.addView(status);
        if (editingVideo && trimEnd <= 0) trimEnd = 1000;
    }

    private SeekBar trimSlider(LinearLayout parent, String label) {
        parent.addView(text(label, 13, SUBTLE));
        SeekBar bar = new SeekBar(this);
        bar.setMax(1000);
        bar.setMinHeight(dp(36));
        bar.setContentDescription(label + " del recorte");
        parent.addView(bar);
        return bar;
    }

    private SeekBar.OnSeekBarChangeListener trimChange(boolean start) {
        return new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int v, boolean user) {
                if (!user) return;
                int minimum = 1;
                if (duration > 80) minimum = Math.max(1, (int) Math.ceil(80_000d / duration));
                if (start) {
                    trimStart = Math.max(0, Math.min(v, trimEnd - minimum));
                    if (v != trimStart) bar.setProgress(trimStart);
                } else {
                    trimEnd = Math.min(1000, Math.max(v, trimStart + minimum));
                    if (v != trimEnd) bar.setProgress(trimEnd);
                }
                describeTrim();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {
                if (video != null && videoPrepared && video.isPlaying()) {
                    video.pause(); play.setText("Reproducir recorte");
                }
            }
            @Override public void onStopTrackingTouch(SeekBar bar) {
                if (video != null && videoPrepared) video.seekTo(start ? startMs() : Math.max(startMs(), endMs() - 1));
            }
        };
    }

    private int startMs() { return EditorMath.timeFromProgress(duration, trimStart); }
    private int endMs() { return EditorMath.timeFromProgress(duration, trimEnd); }
    private void describeTrim() {
        if (duration > 0) trimText.setText(time(startMs()) + "   →   " + time(endMs())
                + "  ·  " + time(endMs() - startMs()));
        else trimText.setText("No se pudo leer la duración de este video.");
    }
    private static String time(int ms) {
        return String.format(Locale.US, "%d:%02d.%01d", ms / 60000, (ms / 1000) % 60, (ms % 1000) / 100);
    }

    private final Runnable previewLimit = new Runnable() {
        @Override public void run() {
            if (video == null || !videoPrepared || !video.isPlaying()) return;
            if (video.getCurrentPosition() >= endMs()) {
                video.pause(); play.setText("Reproducir recorte");
            } else main.postDelayed(this, 100);
        }
    };

    private void loadVideo() {
        message("Abriendo video…");
        video = new VideoView(this);
        video.setContentDescription("Vista previa del tramo del video");
        FrameLayout.LayoutParams vp = new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER);
        viewport.addView(video, vp);
        video.setOnPreparedListener(player -> {
            videoPrepared = true;
            if (player.getDuration() > 0 && duration <= 0) duration = player.getDuration();
            play.setEnabled(!busy && duration > 0);
            describeTrim();
            video.seekTo(startMs());
            if (duration > 0 && !busy) { save.setEnabled(true); message(""); }
        });
        video.setOnCompletionListener(player -> play.setText("Reproducir recorte"));
        video.setOnErrorListener((player, what, extra) -> {
            videoPrepared = false; videoUnreadable = true; play.setEnabled(false);
            if (duration > 0) message("El teléfono no puede previsualizar este códec. Puedes intentar exportar una copia.");
            else message("El teléfono no puede previsualizar este video.");
            return true;
        });
        try { video.setVideoURI(input); }
        catch (RuntimeException e) { videoUnreadable = true; message("No se pudo abrir la vista previa."); }
        io.execute(() -> {
            int found = 0;
            try (MediaMetadataRetriever r = new MediaMetadataRetriever()) {
                r.setDataSource(getApplicationContext(), input);
                long ms = Long.parseLong(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
                if (ms > 0 && ms <= Integer.MAX_VALUE) found = (int) ms;
            } catch (Exception ignored) { }
            int total = found;
            post(() -> {
                if (total > 0) duration = total;
                describeTrim();
                if (duration > 0 && !busy) {
                    save.setEnabled(true);
                    if (videoPrepared) play.setEnabled(true);
                    message(videoUnreadable ? "Vista previa no compatible; la exportación depende del códec." : "");
                } else if (duration <= 0 && videoUnreadable)
                    message("No se pudo leer el video. El archivo original no cambió.");
            });
        });
    }

    private void loadImage() {
        message("Abriendo foto…");
        io.execute(() -> {
            try {
                Bitmap decoded = decode(PREVIEW_EDGE, FULL_PIXELS);
                post(() -> {
                    previewSource = decoded;
                    save.setEnabled(!busy);
                    message("");
                    renderPreview();
                });
            } catch (Exception | OutOfMemoryError ex) {
                post(() -> message("No se pudo leer este formato de foto en el teléfono. El original no cambió."));
            }
        });
    }

    private Bitmap decode(int edge, long pixels) throws IOException {
        ImageDecoder.Source source = ImageDecoder.createSource(getContentResolver(), input);
        return ImageDecoder.decodeBitmap(source, (dec, info, ignored) -> {
            int width = info.getSize().getWidth(), height = info.getSize().getHeight();
            double ratio = EditorMath.downscale(width, height, edge, pixels);
            dec.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            if (ratio < 1.0) dec.setTargetSize(Math.max(1, (int)(width * ratio)), Math.max(1, (int)(height * ratio)));
        });
    }

    private void renderPreview() {
        if (previewSource == null || isFinishing()) return;
        int rev = ++imageRevision, f = filter, rot = rotation, c = crop;
        Bitmap src = previewSource;
        io.execute(() -> {
            try {
                Bitmap out = applyPhoto(src, f, rot, c);
                post(() -> {
                    if (rev != imageRevision) { if (out != src) out.recycle(); return; }
                    still.setImageBitmap(out);
                });
            } catch (RuntimeException | OutOfMemoryError e) { post(() -> message("No se pudo dibujar este efecto.")); }
        });
    }

    static Bitmap applyPhoto(Bitmap input, int effect, int rotation, int crop) {
        int iw = input.getWidth(), ih = input.getHeight();
        int[] size = EditorMath.outputDimensions(iw, ih, rotation, crop);
        int w = size[0], h = size[1];
        if (effect == 0 && rotation == 0 && w == iw && h == ih) return input;
        Bitmap output = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Matrix m = new Matrix();
        m.postTranslate(-iw / 2f, -ih / 2f);
        m.postRotate(rotation);
        m.postTranslate(w / 2f, h / 2f);
        Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        ColorMatrix cm = new ColorMatrix();
        switch (effect) {
            case 1: cm.setSaturation(0); break;
            case 2: cm.set(new float[]{1.08f,0,0,0,8, 0,1.01f,0,0,2, 0,0,.84f,0,0, 0,0,0,1,0}); break;
            case 3: cm.set(new float[]{.87f,0,0,0,0, 0,1.02f,0,0,2, 0,0,1.13f,0,7, 0,0,0,1,0}); break;
            case 4: cm.set(new float[]{.393f,.769f,.189f,0,0, .349f,.686f,.168f,0,0, .272f,.534f,.131f,0,0, 0,0,0,1,0}); break;
            default: break;
        }
        if (effect != 0) brush.setColorFilter(new ColorMatrixColorFilter(cm));
        new Canvas(output).drawBitmap(input, m, brush);
        return output;
    }

    private void chooseEffect() {
        String[] choices = editingVideo ? new String[]{"Original", "Blanco y negro"} : PHOTO_FILTERS;
        new AlertDialog.Builder(this).setTitle("Efecto")
                .setSingleChoiceItems(choices, filter, (d, i) -> {
                    filter = i; effectButton.setText(effectLabel()); d.dismiss();
                    if (!editingVideo) renderPreview();
                }).setNegativeButton("Cerrar", null).show();
    }
    private String effectLabel() { return "Efecto: " + PHOTO_FILTERS[filter]; }
    private String rotationLabel() { return "Girar 90°  ·  " + rotation + "°"; }

    private void exportPhoto() {
        if (busy || previewSource == null) return;
        setBusy(true, false);
        message("Guardando copia PNG…");
        int f = filter, r = rotation, c = crop;
        io.execute(() -> {
            Bitmap original = null, out = null;
            try {
                original = decode(FULL_EDGE, FULL_PIXELS);
                out = applyPhoto(original, f, r, c);
                Bitmap pixels = out;
                publish(false, stream -> {
                    if (!pixels.compress(Bitmap.CompressFormat.PNG, 100, stream)) throw new IOException("No PNG");
                });
                post(() -> success("Copia PNG guardada en Galería APK."));
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                post(() -> failed("No se pudo guardar la foto. Revisa el espacio libre. El original no cambió."));
            } finally {
                if (out != null && out != original) out.recycle();
                if (original != null) original.recycle();
            }
        });
    }

    private void exportVideo() {
        if (busy || duration <= 0) return;
        int from = startMs(), to = endMs();
        if (from >= to) { message("Selecciona un tramo con inicio anterior al final."); return; }
        if (video != null && videoPrepared) { video.pause(); play.setText("Reproducir recorte"); }
        setBusy(true, true);
        message("Preparando una copia MP4…");
        pendingVideo = new File(getCacheDir(), "clara-editor-" + UUID.randomUUID() + ".mp4");
        File output = pendingVideo;
        MediaItem.Builder source = new MediaItem.Builder().setUri(input);
        if (from != 0 || to < duration) {
            MediaItem.ClippingConfiguration.Builder clipping = new MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(from);
            if (to < duration) clipping.setEndPositionMs(to);
            source.setClippingConfiguration(clipping.build());
        }
        ArrayList<Effect> effects = new ArrayList<>();
        if (filter == 1) effects.add(RgbFilter.createGrayscaleFilter());
        if (rotation != 0) effects.add(new ScaleAndRotateTransformation.Builder().setRotationDegrees(-rotation).build());
        EditedMediaItem edited = new EditedMediaItem.Builder(source.build())
                .setEffects(new Effects(Collections.emptyList(), effects)).build();
        try {
            transformer = new Transformer.Builder(this).setVideoMimeType(MimeTypes.VIDEO_H264)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .addListener(new Transformer.Listener() {
                        @Override public void onCompleted(Composition composition, ExportResult result) {
                            if (pendingVideo != output) return;
                            transformer = null;
                            pendingVideo = null;
                            publishing = true;
                            main.removeCallbacks(trackProgress);
                            cancel.setVisibility(View.GONE);
                            message("Guardando la copia MP4…");
                            io.execute(() -> {
                                try {
                                    if (output.length() <= 0) throw new IOException("Empty video");
                                    publish(true, stream -> {
                                        try (FileInputStream in = new FileInputStream(output)) {
                                            byte[] buffer = new byte[128 * 1024];
                                            for (int n; (n = in.read(buffer)) != -1;) stream.write(buffer, 0, n);
                                        }
                                    });
                                    post(() -> success("Copia MP4 guardada en Galería APK."));
                                } catch (IOException | RuntimeException e) {
                                    post(() -> failed("No se pudo guardar el MP4. Revisa el espacio. El original no cambió."));
                                } finally { remove(output); }
                            });
                        }
                        @Override public void onError(Composition composition, ExportResult result, ExportException error) {
                            if (pendingVideo != output) return;
                            transformer = null;
                            pendingVideo = null;
                            remove(output);
                            failed("Este códec, efecto o tamaño no se pudo exportar en el dispositivo. El original no cambió.");
                        }
                    }).build();
            // Prefer SDR output to avoid storing unsupported H.264/HDR combinations.
            Composition composition = new Composition.Builder(new EditedMediaItemSequence.Builder(edited).build())
                    .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
                    .build();
            transformer.start(composition, output.getAbsolutePath());
            main.postDelayed(trackProgress, 300);
        } catch (RuntimeException e) {
            if (transformer != null) transformer.cancel();
            transformer = null;
            pendingVideo = null;
            remove(output);
            failed("No se pudo iniciar la exportación de este video. El original no cambió.");
        }
    }

    private final Runnable trackProgress = new Runnable() {
        @Override public void run() {
            if (transformer == null) return;
            ProgressHolder holder = new ProgressHolder();
            boolean available = transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE;
            progress.setIndeterminate(!available);
            if (available) {
                progress.setProgress(holder.progress);
                message("Exportando MP4… " + holder.progress + " %");
            }
            main.postDelayed(this, 320);
        }
    };

    private interface Writer { void write(OutputStream stream) throws IOException; }
    private Uri publish(boolean isVideo, Writer writer) throws IOException {
        ContentResolver resolver = getApplicationContext().getContentResolver();
        String folder = isVideo ? Environment.DIRECTORY_MOVIES : Environment.DIRECTORY_PICTURES;
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, "Galeria-" + System.currentTimeMillis() + "-"
                + UUID.randomUUID().toString().substring(0, 8) + (isVideo ? ".mp4" : ".png"));
        v.put(MediaStore.MediaColumns.MIME_TYPE, isVideo ? "video/mp4" : "image/png");
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, folder + "/Galería APK");
        v.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri dst = resolver.insert(isVideo
                ? MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                : MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v);
        if (dst == null) throw new IOException("No destination");
        boolean committed = false;
        try {
            try (OutputStream stream = resolver.openOutputStream(dst, "w")) {
                if (stream == null) throw new IOException("No stream");
                writer.write(stream);
                stream.flush();
            }
            ContentValues ready = new ContentValues();
            ready.put(MediaStore.MediaColumns.IS_PENDING, 0);
            if (resolver.update(dst, ready, null, null) != 1) throw new IOException("Publish failed");
            committed = true;
            return dst;
        } finally {
            if (!committed) try { resolver.delete(dst, null, null); } catch (RuntimeException ignored) { }
        }
    }

    private void setBusy(boolean inProgress, boolean canCancel) {
        busy = inProgress;
        if (!inProgress) publishing = false;
        for (Button control : new Button[]{effectButton, rotateButton, cropButton, play})
            if (control != null) control.setEnabled(!busy && (control != play || videoPrepared));
        save.setEnabled(!busy && (editingVideo ? duration > 0 : previewSource != null));
        progress.setVisibility(busy ? View.VISIBLE : View.GONE);
        progress.setIndeterminate(busy);
        cancel.setVisibility(busy && canCancel ? View.VISIBLE : View.GONE);
    }

    private void success(String msg) {
        setBusy(false, false); message(msg);
        setResult(RESULT_OK);
    }
    private void failed(String msg) {
        main.removeCallbacks(trackProgress);
        setBusy(false, false); message(msg);
    }
    private void cancelVideo() {
        if (transformer == null || publishing) return;
        transformer.cancel();
        transformer = null;
        remove(pendingVideo);
        pendingVideo = null;
        failed("Exportación cancelada. El original no cambió.");
    }
    @Override public void onBackPressed() {
        if (!busy) { super.onBackPressed(); return; }
        if (transformer != null) {
            new AlertDialog.Builder(this).setMessage("¿Cancelar la exportación de la copia?")
                    .setNegativeButton("Seguir exportando", null)
                    .setPositiveButton("Cancelar", (d, w) -> { cancelVideo(); finish(); }).show();
        } else message("Espera a que se termine de guardar la copia.");
    }

    @Override protected void onStop() {
        if (video != null && videoPrepared && video.isPlaying()) {
            video.pause(); play.setText("Reproducir recorte");
        }
        super.onStop();
    }

    @Override protected void onDestroy() {
        main.removeCallbacksAndMessages(null);
        if (transformer != null) transformer.cancel();
        transformer = null;
        remove(pendingVideo);
        pendingVideo = null;
        if (video != null) video.stopPlayback();
        io.shutdown();
        super.onDestroy();
    }
    private static void remove(File f) { if (f != null && f.isFile()) f.delete(); }
    private void post(Runnable action) { main.post(() -> { if (!isDestroyed() && !isFinishing()) action.run(); }); }
    private void message(String msg) { if (status != null) status.setText(msg); }
    private int dp(float x) { return (int)(x * getResources().getDisplayMetrics().density + .5f); }
    private TextView text(String wording, float size, int color) {
        TextView v = new TextView(this); v.setText(wording); v.setTextSize(size); v.setTextColor(color); return v;
    }
    private GradientDrawable bg(int color, int corner) {
        GradientDrawable b = new GradientDrawable(); b.setColor(color); b.setCornerRadius(dp(corner)); return b;
    }
    private Button button(String label, boolean accent) {
        Button b = new Button(this);
        b.setText(label); b.setAllCaps(false);
        b.setMinHeight(dp(48)); b.setTextColor(accent ? BACKGROUND : MINT);
        b.setBackground(bg(accent ? MINT : CARD, 10));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.setMargins(0, dp(5), 0, dp(3));
        b.setLayoutParams(p);
        return b;
    }
}
