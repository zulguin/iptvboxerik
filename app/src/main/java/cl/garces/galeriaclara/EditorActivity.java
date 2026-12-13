package cl.garces.galeriaclara;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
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
import android.view.TextureView;

import androidx.media3.common.Effect;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.effect.Presentation;
import androidx.media3.effect.RgbMatrix;
import androidx.media3.exoplayer.ExoPlayer;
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
    private static final String[] CROPS = {"Original", "Cuadrado 1:1", "Vertical 4:5", "Panorámico 16:9", "Historia 9:16", "Clásico 4:3"};

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private Uri input;
    private boolean editingVideo, busy, publishing;
    private int filter, crop, rotation, imageRevision, trimStart, trimEnd, duration;
    private int brightness, contrast, saturation, warmth;
    private boolean mirror, muted, videoPrepared, videoUnreadable, videoEffectsUnavailable;
    private boolean showingOriginal;
    private final ArrayList<SeekBar> editBars = new ArrayList<>();
    private final ArrayList<TextView> editLabels = new ArrayList<>();
    private static final String[] ADJUSTMENTS = {"Brillo", "Contraste", "Saturación", "Temperatura"};
    private LinearLayout column;
    private TextView status, trimText;
    private Button save, effectButton, cropButton, rotateButton, play, cancel, mirrorButton, muteButton, compareButton, resetButton;
    private ProgressBar progress;
    private ImageView still;
    private ExoPlayer video;
    private TextureView movieWindow;
    private float videoAspect;
    private SeekBar videoStart, videoEnd;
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
            brightness = state.getInt("brightness"); contrast = state.getInt("contrast");
            saturation = state.getInt("saturation"); warmth = state.getInt("warmth");
            mirror = state.getBoolean("mirror"); muted = state.getBoolean("muted");
        }
        buildUi();
        if (editingVideo) loadVideo(); else loadImage();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        out.putInt("filter", filter); out.putInt("rotation", rotation);
        out.putInt("crop", crop); out.putInt("start", trimStart); out.putInt("end", trimEnd);
        out.putInt("brightness", brightness); out.putInt("contrast", contrast);
        out.putInt("saturation", saturation); out.putInt("warmth", warmth);
        out.putBoolean("mirror", mirror); out.putBoolean("muted", muted);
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
            SeekBar start = videoStart = trimSlider(labels, "Inicio");
            SeekBar end = videoEnd = trimSlider(labels, "Final");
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
                    video.play();
                    play.setText("Pausar");
                    main.removeCallbacks(previewLimit);
                    main.postDelayed(previewLimit, 100);
                }
            });
            edit.addView(play);
            TextView tip = text("La vista previa usa los mismos ajustes que la copia. Si el teléfono no los admite en vivo, aparecerá un aviso.", 12, SUBTLE);
            tip.setPadding(0, dp(6), 0, 0);
            edit.addView(tip);
        }
        LinearLayout operations = new LinearLayout(this);
        operations.setOrientation(LinearLayout.VERTICAL);
        edit.addView(operations);
        LinearLayout categories = new LinearLayout(this);
        operations.addView(categories);
        LinearLayout tools = toolPanel();
        LinearLayout light = toolPanel();
        operations.addView(tools);
        operations.addView(light);
        light.setVisibility(View.GONE);
        Button looks = choice("Encuadre y filtros");
        Button adjust = choice("Luz y color");
        looks.setSelected(true);
        categories.addView(looks);
        categories.addView(adjust);
        looks.setOnClickListener(v -> {
            looks.setSelected(true); adjust.setSelected(false);
            tools.setVisibility(View.VISIBLE); light.setVisibility(View.GONE);
            looks.setBackground(bg(CARD, 8)); adjust.setBackground(bg(BACKGROUND, 8));
        });
        adjust.setOnClickListener(v -> {
            looks.setSelected(false); adjust.setSelected(true);
            tools.setVisibility(View.GONE); light.setVisibility(View.VISIBLE);
            adjust.setBackground(bg(CARD, 8)); looks.setBackground(bg(BACKGROUND, 8));
        });
        looks.setBackground(bg(CARD, 8));
        adjust.setBackground(bg(BACKGROUND, 8));

        effectButton = button(effectLabel(), false);
        effectButton.setOnClickListener(v -> chooseEffect());
        tools.addView(effectButton);
        rotateButton = button(rotationLabel(), false);
        rotateButton.setOnClickListener(v -> {
            rotation = (rotation + 90) % 360;
            updateGeometryLabels();
            edited();
        });
        tools.addView(rotateButton);
        cropButton = button("Encuadre: " + CROPS[crop], false);
        cropButton.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("Encuadre centrado")
                .setSingleChoiceItems(CROPS, crop, (dialog, which) -> {
                    crop = which; updateGeometryLabels(); dialog.dismiss(); edited();
                }).setNegativeButton("Cerrar", null).show());
        tools.addView(cropButton);
        mirrorButton = button(mirrorLabel(), false);
        mirrorButton.setOnClickListener(v -> { mirror = !mirror; updateGeometryLabels(); edited(); });
        tools.addView(mirrorButton);
        if (editingVideo) {
            muteButton = button(muteLabel(), false);
            muteButton.setOnClickListener(v -> { muted = !muted; updateGeometryLabels(); edited(); });
            tools.addView(muteButton);
        }
        for (int i=0;i<ADJUSTMENTS.length;i++) addAdjustment(light, i);
        LinearLayout changes = new LinearLayout(this);
        operations.addView(changes);
        compareButton = choice("Ver original");
        compareButton.setOnClickListener(v -> {
            showingOriginal = !showingOriginal;
            compareButton.setText(showingOriginal ? "Ver edición" : "Ver original");
            editedPreview();
        });
        changes.addView(compareButton);
        resetButton = choice("Restablecer");
        resetButton.setOnClickListener(v -> resetEdits());
        changes.addView(resetButton);
        if (!editingVideo) {
            TextView hint = text("La copia PNG no conserva animación ni metadatos; hasta 4096 px por lado.", 12, SUBTLE);
            hint.setPadding(0, dp(6), 0, 0);
            edit.addView(hint);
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
        movieWindow = new TextureView(this);
        movieWindow.setContentDescription("Vista previa del tramo del video");
        viewport.addView(movieWindow, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        viewport.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
            if (r-l != or-ol || b-t != ob-ot) fitMovie();
        });
        try {
            video = new ExoPlayer.Builder(this).build();
            video.setVideoTextureView(movieWindow);
            video.addListener(new Player.Listener() {
                @Override public void onPlaybackStateChanged(int state) {
                    if (video == null) return;
                    if (state == Player.STATE_READY) {
                        long len = video.getDuration();
                        if (len > 0 && len <= Integer.MAX_VALUE && duration <= 0) duration = (int) len;
                        boolean wasReady = videoPrepared;
                        videoPrepared = true;
                        describeTrim();
                        if (!wasReady) video.seekTo(startMs());
                        if (!busy && duration > 0) {
                            save.setEnabled(true);
                            play.setEnabled(true);
                            if (!wasReady) message(videoWarning());
                        }
                    } else if (state == Player.STATE_ENDED) play.setText("Reproducir recorte");
                }
                @Override public void onVideoSizeChanged(VideoSize size) {
                    if (size.width > 0 && size.height > 0) {
                        videoAspect = size.width * size.pixelWidthHeightRatio / size.height;
                        fitMovie();
                    }
                }
                @Override public void onPlayerError(PlaybackException error) {
                    videoPrepared = false;
                    play.setEnabled(false);
                    if (!videoEffectsUnavailable && !videoEffects().isEmpty()) {
                        // Some devices can play the source but cannot render the live GPU pipeline.
                        videoEffectsUnavailable = true;
                        try {
                            video.setVideoEffects(Collections.emptyList());
                            video.setMediaItem(MediaItem.fromUri(input));
                            video.prepare();
                            message(videoWarning());
                            return;
                        } catch (RuntimeException ignored) { /* Show original export fallback below. */ }
                    }
                    videoUnreadable = true;
                    message(videoWarning());
                }
            });
            video.setVideoEffects(videoEffects());
            video.setVolume(muted ? 0f : 1f);
            video.setMediaItem(MediaItem.fromUri(input));
            video.prepare();
        } catch (RuntimeException e) { videoUnreadable = true; message(videoWarning()); }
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
                    message(videoWarning());
                } else if (duration <= 0 && videoUnreadable)
                    message("No se pudo leer el video. El archivo original no cambió.");
            });
        });
    }

    private String videoWarning() {
        if (videoUnreadable) return "No se puede reproducir la vista previa. La exportación depende del códec.";
        if (videoEffectsUnavailable) return "Sin efectos en vivo en este dispositivo. Se intentarán aplicar al guardar.";
        return "";
    }

    private void fitMovie() {
        if (movieWindow == null || videoAspect <= 0 || !Float.isFinite(videoAspect)) return;
        int w = viewport.getWidth(), h = viewport.getHeight();
        if (w <= 0 || h <= 0) return;
        int newW = Math.max(1, Math.min(w, Math.round(h * videoAspect)));
        int newH = Math.max(1, Math.min(h, Math.round(w / videoAspect)));
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) movieWindow.getLayoutParams();
        if (params.width != newW || params.height != newH) {
            params.width = newW; params.height = newH; params.gravity = Gravity.CENTER;
            movieWindow.setLayoutParams(params);
        }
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
                    renderPreview(options());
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

    private Options options() {
        return new Options(filter, rotation, crop, brightness, contrast, saturation, warmth, mirror);
    }
    private record Options(int filter, int rotation, int crop, int brightness, int contrast,
                           int saturation, int warmth, boolean mirror) {
        boolean hasColor() { return filter != 0 || brightness != 0 || contrast != 0 || saturation != 0 || warmth != 0; }
    }
    private static final Options ORIGINAL = new Options(0,0,0,0,0,0,0,false);

    private void edited() {
        showingOriginal = false;
        compareButton.setText("Ver original");
        editedPreview();
    }
    private void editedPreview() {
        main.removeCallbacks(updatePreview);
        main.postDelayed(updatePreview, editingVideo ? 115 : 45);
    }

    private final Runnable updatePreview = () -> {
        if (isFinishing() || busy) return;
        Options preview = showingOriginal ? ORIGINAL : options();
        if (!editingVideo) { renderPreview(preview); return; }
        if (video == null || videoUnreadable) return;
        try {
            video.setVolume(showingOriginal || !muted ? 1f : 0f);
            if (!videoEffectsUnavailable) {
                video.setVideoEffects(effectsFor(preview));
                if (videoPrepared && !video.isPlaying()) video.seekTo(video.getCurrentPosition());
            }
        } catch (RuntimeException e) {
            videoEffectsUnavailable = true;
            try { video.setVideoEffects(Collections.emptyList()); } catch (RuntimeException ignored) {}
            message(videoWarning());
        }
    };

    private void renderPreview(Options edit) {
        if (previewSource == null || isFinishing()) return;
        int rev = ++imageRevision;
        Bitmap src = previewSource;
        io.execute(() -> {
            try {
                Bitmap out = applyPhoto(src, edit);
                post(() -> {
                    if (rev != imageRevision) { if (out != src) out.recycle(); return; }
                    still.setImageBitmap(out);
                });
            } catch (RuntimeException | OutOfMemoryError e) { post(() -> message("No se pudo dibujar este efecto.")); }
        });
    }

    private static Bitmap applyPhoto(Bitmap input, Options edit) {
        int iw = input.getWidth(), ih = input.getHeight();
        int[] size = EditorMath.outputDimensions(iw, ih, edit.rotation(), edit.crop());
        int w = size[0], h = size[1];
        if (!edit.hasColor() && !edit.mirror() && edit.rotation() == 0 && w == iw && h == ih) return input;
        Bitmap output = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Matrix m = new Matrix();
        m.postTranslate(-iw / 2f, -ih / 2f);
        m.postRotate(edit.rotation());
        if (edit.mirror()) m.postScale(-1, 1);
        m.postTranslate(w / 2f, h / 2f);
        Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        if (edit.hasColor()) brush.setColorFilter(new ColorMatrixColorFilter(
                EditorColor.matrix(edit.filter(), edit.brightness(), edit.contrast(), edit.saturation(), edit.warmth())));
        new Canvas(output).drawBitmap(input, m, brush);
        return output;
    }

    private ArrayList<Effect> videoEffects() { return effectsFor(options()); }
    private ArrayList<Effect> effectsFor(Options edit) {
        ArrayList<Effect> effects = new ArrayList<>();
        if (edit.hasColor()) {
            float[] map = EditorColor.forGl(EditorColor.matrix(edit.filter(), edit.brightness(),
                    edit.contrast(), edit.saturation(), edit.warmth()));
            effects.add((RgbMatrix) (timeUs, hdr) -> map);
        }
        if (edit.rotation() != 0)
            effects.add(new ScaleAndRotateTransformation.Builder().setRotationDegrees(-edit.rotation()).build());
        if (edit.mirror())
            effects.add(new ScaleAndRotateTransformation.Builder().setScale(-1f, 1f).build());
        if (edit.crop() != 0) effects.add(Presentation.createForAspectRatio(
                (float) EditorMath.aspect(edit.crop()), Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP));
        return effects;
    }

    private void addAdjustment(LinearLayout to, int field) {
        TextView label = text("", 13, SUBTLE);
        to.addView(label);
        editLabels.add(label);
        SeekBar bar = new SeekBar(this);
        bar.setMax(200);
        bar.setMinHeight(dp(42));
        bar.setProgress(100 + value(field));
        bar.setContentDescription(ADJUSTMENTS[field]);
        editBars.add(bar);
        updateAdjustment(field);
        to.addView(bar);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar view, int step, boolean user) {
                if (!user) return;
                int n = step-100;
                switch (field) { case 0 -> brightness=n; case 1 -> contrast=n; case 2 -> saturation=n; case 3 -> warmth=n; }
                updateAdjustment(field);
                edited();
            }
            @Override public void onStartTrackingTouch(SeekBar view) {}
            @Override public void onStopTrackingTouch(SeekBar view) {}
        });
    }
    private int value(int field) {
        return switch (field) { case 0 -> brightness; case 1 -> contrast; case 2 -> saturation; default -> warmth; };
    }
    private void updateAdjustment(int field) {
        int n = value(field);
        editLabels.get(field).setText(ADJUSTMENTS[field] + "   " + (n > 0 ? "+" : "") + n);
    }
    private void resetEdits() {
        filter = rotation = crop = brightness = contrast = saturation = warmth = 0;
        mirror = muted = false;
        if (editingVideo) {
            trimStart = 0; trimEnd = 1000;
            videoStart.setProgress(0); videoEnd.setProgress(1000); describeTrim();
            if (videoPrepared && video != null) video.pause();
            play.setText("Reproducir recorte");
        }
        for (int i=0;i<editBars.size();i++) { editBars.get(i).setProgress(100); updateAdjustment(i); }
        updateGeometryLabels();
        edited();
    }
    private void chooseEffect() {
        new AlertDialog.Builder(this).setTitle("Filtro")
                .setSingleChoiceItems(EditorColor.FILTERS, filter, (d, i) -> {
                    filter = i; updateGeometryLabels(); d.dismiss(); edited();
                }).setNegativeButton("Cerrar", null).show();
    }
    private String effectLabel() { return "Filtro: " + EditorColor.FILTERS[filter]; }
    private String rotationLabel() { return "Girar 90°  ·  " + rotation + "°"; }
    private String mirrorLabel() { return mirror ? "Espejo horizontal: sí" : "Espejo horizontal: no"; }
    private String muteLabel() { return muted ? "Audio: silenciado" : "Audio: original"; }
    private void updateGeometryLabels() {
        effectButton.setText(effectLabel()); rotateButton.setText(rotationLabel());
        cropButton.setText("Encuadre: " + CROPS[crop]); mirrorButton.setText(mirrorLabel());
        if (muteButton != null) muteButton.setText(muteLabel());
    }
    private LinearLayout toolPanel() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        return row;
    }
    private Button choice(String text) {
        Button b = button(text, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        lp.setMargins(dp(2),dp(4),dp(2),dp(4));
        b.setLayoutParams(lp);
        return b;
    }

    private void exportPhoto() {
        if (busy || previewSource == null) return;
        setBusy(true, false);
        message("Guardando copia PNG…");
        Options edit = options();
        io.execute(() -> {
            Bitmap original = null, out = null;
            try {
                original = decode(FULL_EDGE, FULL_PIXELS);
                out = applyPhoto(original, edit);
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
        EditedMediaItem edited = new EditedMediaItem.Builder(source.build()).setRemoveAudio(muted)
                .setEffects(new Effects(Collections.emptyList(), videoEffects())).build();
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
        for (Button control : new Button[]{effectButton, rotateButton, cropButton, mirrorButton, muteButton, compareButton, resetButton, play})
            if (control != null) control.setEnabled(!busy && (control != play || videoPrepared));
        for (SeekBar bar : editBars) bar.setEnabled(!busy);
        if (videoStart != null) videoStart.setEnabled(!busy);
        if (videoEnd != null) videoEnd.setEnabled(!busy);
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
        if (video != null) {
            video.pause(); play.setText("Reproducir recorte");
        }
        main.removeCallbacks(previewLimit);
        super.onStop();
    }

    @Override protected void onDestroy() {
        main.removeCallbacksAndMessages(null);
        if (transformer != null) transformer.cancel();
        transformer = null;
        remove(pendingVideo);
        pendingVideo = null;
        if (video != null) { video.release(); video = null; }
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
