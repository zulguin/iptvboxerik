package cl.garces.galeriaclara;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.Intent;
import android.content.IntentSender;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.MediaController;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Set;
import java.util.concurrent.RejectedExecutionException;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Galería de solo dispositivo. Todas las acciones destructivas requieren confirmación. */
public final class MainActivity extends Activity {
    private static final int NIGHT=0xFF111829,SURFACE=0xFF1B273B, BORDER=0xFF2C4059;
    private static final int TEXT=0xFFF4F7FC, MUTED=0xFFB4C5D9, MINT=0xFF75E5D3;
    private static final int PERMISSIONS=20,DOCUMENT=21,PHOTO_ORIGINAL=23;
    private static final int MAX_SELECTION=80;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final ExecutorService pictures=Executors.newFixedThreadPool(3);
    private final LruCache<String,Bitmap> thumbs=new LruCache<String,Bitmap>(12*1024*1024){
        @Override protected int sizeOf(String k,Bitmap b){return b.getAllocationByteCount();}
    };
    private LinearLayout root, filters, statePanel, selectionBar;
    private TextView selectionCount;
    private Button selectionShare, selectionTrash, selectMode;
    private boolean selectionMode;
    private final LinkedHashMap<Uri,MediaShelf.Media> selected=new LinkedHashMap<>();
    private Set<String> restoredSelection;
    private FrameLayout area;
    private TextView caption;
    private Button tabGallery, tabTrash;
    private GridView grid;
    private ScrollView trashScroll;
    private ShelfAdapter adapter;
    private boolean trashPage, busy;
    private int filter, generation;
    private volatile int undispatchedTrash;
    private TrashStore trashStore;
    private List<MediaShelf.Media> deferredMove;
    private Dialog deferredPreview;
    private final Runnable refreshLater=this::refresh;
    private final ContentObserver observer=new ContentObserver(handler){
        @Override public void onChange(boolean selfChange){
            handler.removeCallbacks(refreshLater);handler.postDelayed(refreshLater,180);
        }
    };
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        trashStore=new TrashStore(this);
        TrashWorker.schedule(getApplicationContext());
        trashPage=state!=null&&state.getBoolean("trashPage");
        filter=state==null?0:state.getInt("filter");
        if(state!=null){
            ArrayList<String> saved=state.getStringArrayList("selectedUris");
            if(saved!=null)restoredSelection=new HashSet<>(saved);
            selectionMode=!trashPage&&state.getBoolean("selectionMode");
        }
        Window w=getWindow();
        w.setStatusBarColor(NIGHT);w.setNavigationBarColor(NIGHT);
        w.setDecorFitsSystemWindows(false);
        root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(NIGHT);
        root.setOnApplyWindowInsetsListener((view,insets)->{
            android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            view.setPadding(bars.left,bars.top,bars.right,bars.bottom);return insets;
        });
        setContentView(root);
        LinearLayout head=vertical();head.setPadding(dp(20),dp(17),dp(20),dp(10));
        LinearLayout titleLine=new LinearLayout(this);titleLine.setGravity(Gravity.CENTER_VERTICAL);
        TextView title=text("Galería APK",29,TEXT,true);title.setLetterSpacing(-.035f);
        titleLine.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        Button files=button("Abrir archivo",false);files.setOnClickListener(v->pickDocument());
        titleLine.addView(files,lp(-2,43));head.addView(titleLine);
        caption=text("",13,MUTED,false);caption.setPadding(0,dp(5),0,0);head.addView(caption);
        LinearLayout shortcuts=new LinearLayout(this);shortcuts.setPadding(0,dp(5),0,0);
        selectMode=button("Seleccionar",false);selectMode.setVisibility(View.GONE);
        selectMode.setOnClickListener(v->{selectionMode=true;renderSelection(true);});
        Button updates=button("Actualizaciones",false);
        updates.setOnClickListener(v->UpdateController.showSettings(this));
        LinearLayout.LayoutParams shortcutParams=new LinearLayout.LayoutParams(-2,dp(42));
        shortcutParams.setMargins(0,0,dp(6),0);
        shortcuts.addView(updates,shortcutParams);
        shortcuts.addView(selectMode,new LinearLayout.LayoutParams(shortcutParams));
        head.addView(shortcuts);root.addView(head);
        filters=new LinearLayout(this);filters.setPadding(dp(16),0,dp(16),dp(7));root.addView(filters);
        selectionBar=vertical();selectionBar.setPadding(dp(16),0,dp(16),dp(6));selectionBar.setVisibility(View.GONE);
        LinearLayout selectionTop=new LinearLayout(this);selectionTop.setGravity(Gravity.CENTER_VERTICAL);
        selectionCount=text("",15,MINT,true);selectionCount.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        selectionTop.addView(selectionCount,new LinearLayout.LayoutParams(0,-2,1));
        Button cancelSelection=button("Salir",false);cancelSelection.setContentDescription("Salir del modo selección");
        cancelSelection.setOnClickListener(v->exitSelection());selectionTop.addView(cancelSelection,lp(-2,43));
        selectionBar.addView(selectionTop);
        LinearLayout selectionActions=new LinearLayout(this);
        selectionShare=button("Compartir",true);selectionShare.setOnClickListener(v->shareSelection());
        selectionTrash=button("A papelera",false);
        selectionTrash.setOnClickListener(v->confirmMove(new ArrayList<>(selected.values()),null));
        LinearLayout.LayoutParams actionParams=new LinearLayout.LayoutParams(0,dp(45),1);
        actionParams.setMargins(dp(3),dp(3),dp(3),0);
        selectionActions.addView(selectionShare,actionParams);
        selectionActions.addView(selectionTrash,new LinearLayout.LayoutParams(actionParams));
        selectionBar.addView(selectionActions);root.addView(selectionBar);
        area=new FrameLayout(this);root.addView(area,new LinearLayout.LayoutParams(-1,0,1));
        grid=new GridView(this);grid.setNumColumns(3);grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setHorizontalSpacing(dp(6));grid.setVerticalSpacing(dp(6));grid.setClipToPadding(false);
        grid.setPadding(dp(14),dp(4),dp(14),dp(12));grid.setSelector(new ColorDrawable(0x3275E5D3));
        adapter=new ShelfAdapter();grid.setAdapter(adapter);
        grid.setOnItemClickListener((p,v,pos,id)->{
            if(pos>=adapter.items.size()||busy)return;
            MediaShelf.Media m=adapter.items.get(pos);
            if(selectionMode)toggleSelection(m);else preview(m);
        });
        grid.setOnItemLongClickListener((p,v,pos,id)->{
            if(pos>=adapter.items.size()||busy)return false;
            selectionMode=true;toggleSelection(adapter.items.get(pos));return true;
        });
        area.addView(grid,new FrameLayout.LayoutParams(-1,-1));
        trashScroll=new ScrollView(this);trashScroll.setFillViewport(false);trashScroll.setClipToPadding(false);trashScroll.setPadding(dp(14),dp(3),dp(14),dp(12));
        area.addView(trashScroll,new FrameLayout.LayoutParams(-1,-1));
        statePanel=vertical();statePanel.setGravity(Gravity.CENTER);statePanel.setPadding(dp(26),dp(14),dp(26),dp(14));
        area.addView(statePanel,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout footer=new LinearLayout(this);footer.setPadding(dp(14),dp(7),dp(14),dp(9));footer.setBackgroundColor(SURFACE);
        tabGallery=button("Galería",true);tabTrash=button("Papelera",false);
        LinearLayout.LayoutParams tabs=new LinearLayout.LayoutParams(0,dp(48),1);tabs.setMargins(dp(3),0,dp(3),0);
        footer.addView(tabGallery,tabs);footer.addView(tabTrash,new LinearLayout.LayoutParams(tabs));root.addView(footer);
        String versionName=null;
        try { versionName=getPackageManager().getPackageInfo(getPackageName(),0).versionName; }
        catch(PackageManager.NameNotFoundException ignored){}
        String attribution="Creado por Doty y Erik Garcés";
        if(versionName!=null&&!versionName.isEmpty())attribution+="  ·  v"+versionName;
        TextView credit=text(attribution,12,MUTED,false);
        credit.setGravity(Gravity.CENTER);credit.setPadding(dp(12),0,dp(12),dp(8));
        credit.setBackgroundColor(SURFACE);
        root.addView(credit,lp(-1,-2));
        tabGallery.setOnClickListener(v->{trashPage=false;refresh();});tabTrash.setOnClickListener(v->{exitSelection();trashPage=true;refresh();});
    }
    @Override protected void onStart(){
        super.onStart();
        try {
            getContentResolver().registerContentObserver(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL),true,observer);
            getContentResolver().registerContentObserver(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL),true,observer);
        } catch(SecurityException ignored){}
    }
    @Override protected void onResume(){
        super.onResume();refresh();
        UpdateController.onResume(this);
    }
    @Override protected void onStop(){
        handler.removeCallbacks(refreshLater);
        try{getContentResolver().unregisterContentObserver(observer);}catch(RuntimeException ignored){}
        super.onStop();
    }
    @Override protected void onSaveInstanceState(Bundle out){
        out.putBoolean("trashPage",trashPage);out.putInt("filter",filter);
        out.putBoolean("selectionMode",selectionMode);
        ArrayList<String> saved=new ArrayList<>();
        for(Uri uri:selected.keySet())saved.add(uri.toString());
        if(restoredSelection!=null)saved.addAll(restoredSelection);
        out.putStringArrayList("selectedUris",saved);
        super.onSaveInstanceState(out);
    }
    @Override protected void onDestroy(){
        ++generation;handler.removeCallbacksAndMessages(null);
        int unlaunched=undispatchedTrash;undispatchedTrash=0;
        if(unlaunched!=0)TrashStore.abandonInFlight(unlaunched);
        io.shutdown();pictures.shutdownNow();thumbs.evictAll();super.onDestroy();
    }
    @Override public void onBackPressed(){
        if(selectionMode){exitSelection();return;}
        if(trashPage){trashPage=false;refresh();}else super.onBackPressed();
    }
    int dp(float v){return Math.round(v*getResources().getDisplayMetrics().density);}
    LinearLayout vertical(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    LinearLayout.LayoutParams lp(int w,int h){return new LinearLayout.LayoutParams(w>0?dp(w):w,h>0?dp(h):h);}
    TextView text(String label,float size,int color,boolean bold){
        TextView t=new TextView(this);t.setText(label);t.setTextSize(size);t.setTextColor(color);
        t.setTypeface(Typeface.create("sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));
        return t;
    }
    GradientDrawable shape(int color,int border,int corner){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(corner));
        if(border!=0)d.setStroke(dp(1),border);return d;
    }
    Button button(String label,boolean primary){
        Button b=new Button(this);b.setText(label);b.setAllCaps(false);b.setTextSize(13);
        b.setMinWidth(0);b.setMinimumWidth(0);b.setMinHeight(dp(42));b.setPadding(dp(10),0,dp(10),0);
        style(b,primary);return b;
    }
    private void style(Button b,boolean on){
        b.setSelected(on);
        b.setBackground(shape(on?MINT:SURFACE,on?0:BORDER,13));b.setTextColor(on?NIGHT:TEXT);
    }
    private boolean granted(String permission){return checkSelfPermission(permission)==PackageManager.PERMISSION_GRANTED;}
    private boolean imagesAllowed(){return granted(Build.VERSION.SDK_INT>=33?Manifest.permission.READ_MEDIA_IMAGES:Manifest.permission.READ_EXTERNAL_STORAGE);}
    private boolean videosAllowed(){return granted(Build.VERSION.SDK_INT>=33?Manifest.permission.READ_MEDIA_VIDEO:Manifest.permission.READ_EXTERNAL_STORAGE);}
    private boolean partialAllowed(){return Build.VERSION.SDK_INT>=34&&granted("android.permission.READ_MEDIA_VISUAL_USER_SELECTED");}
    private void askPermission(){
        if(Build.VERSION.SDK_INT>=34)requestPermissions(new String[]{Manifest.permission.READ_MEDIA_IMAGES,Manifest.permission.READ_MEDIA_VIDEO,"android.permission.READ_MEDIA_VISUAL_USER_SELECTED"},PERMISSIONS);
        else if(Build.VERSION.SDK_INT>=33)requestPermissions(new String[]{Manifest.permission.READ_MEDIA_IMAGES,Manifest.permission.READ_MEDIA_VIDEO},PERMISSIONS);
        else requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE},PERMISSIONS);
    }
    @Override public void onRequestPermissionsResult(int request,String[] perms,int[] values){
        super.onRequestPermissionsResult(request,perms,values);
        if(request==PERMISSIONS)refresh();
        else if(request==PHOTO_ORIGINAL){
            List<MediaShelf.Media> retry=deferredMove;Dialog previous=deferredPreview;
            deferredMove=null;deferredPreview=null;
            if(retry!=null&&granted(Manifest.permission.ACCESS_MEDIA_LOCATION))stageMove(retry,previous);
            else toast(granted(Manifest.permission.ACCESS_MEDIA_LOCATION)?"Vuelve a elegir los archivos.":"No se movió ningún archivo.");
        }
    }
    private void pickDocument(){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"image/*","video/*"});
        try{startActivityForResult(i,DOCUMENT);}catch(ActivityNotFoundException e){toast("No hay selector de archivos disponible.");}
    }
    private void refresh(){
        if(isDestroyed()||isFinishing())return;
        int ticket=++generation;style(tabGallery,!trashPage);style(tabTrash,trashPage);
        filters.removeAllViews();filters.setVisibility(trashPage?View.GONE:View.VISIBLE);
        if(trashPage){renderSelection(false);renderTrash(ticket);return;}
        trashScroll.setVisibility(View.GONE);
        final boolean photos=imagesAllowed(),videos=videosAllowed(),partial=partialAllowed();
        for(int index=0;index<3;index++){
            int choice=index;Button b=button(new String[]{"Todo","Fotos","Videos"}[index],filter==index);
            LinearLayout.LayoutParams f=new LinearLayout.LayoutParams(0,dp(42),1);f.setMargins(dp(3),0,dp(3),0);
            filters.addView(b,f);b.setOnClickListener(v->{filter=choice;grid.smoothScrollToPosition(0);refresh();});
        }
        if(partial||(!photos&&videos)||(photos&&!videos)){
            Button scope=button("Acceso",false);scope.setOnClickListener(v->askPermission());filters.addView(scope,lp(69,42));
        }
        if(!photos&&!videos&&!partial){
            exitSelection();adapter.submit(Collections.emptyList());renderSelection(false);
            caption.setText("Tus archivos se quedan en el celular.");
            showState("Da acceso a tus fotos y videos","Tú eliges qué archivos puede ver la galería.", "Elegir acceso",this::askPermission);
            return;
        }
        caption.setText((!photos||!videos)?"Mostrando solo los archivos permitidos":"Fotos y videos del dispositivo");
        io.execute(()->{
            try{
                List<MediaShelf.Media> all=MediaShelf.load(getContentResolver(),photos,videos,partial);
                handler.post(()->{
                    if(!current(ticket))return;
                    Set<Uri> accessible=new HashSet<>();
                    for(MediaShelf.Media m:all){
                        accessible.add(m.uri);
                        if(selected.containsKey(m.uri)||(restoredSelection!=null && restoredSelection.contains(m.uri.toString()) && selected.size()<MAX_SELECTION))selected.put(m.uri,m);
                    }
                    restoredSelection=null;selected.keySet().retainAll(accessible);
                    List<MediaShelf.Media> filtered=new ArrayList<>();
                    for(MediaShelf.Media m:all)if(filter==0||(filter==1&&!m.video)||(filter==2&&m.video))filtered.add(m);
                    adapter.submit(filtered);renderSelection(false);
                    if(filtered.isEmpty())showState("No hay archivos para mostrar", "Prueba otro filtro o abre un archivo directamente.",null,null);
                    else{statePanel.setVisibility(View.GONE);grid.setVisibility(View.VISIBLE);}
                });
            }catch(RuntimeException e){handler.post(()->{if(current(ticket))showState("No se pudo leer la galería","Intenta de nuevo o revisa los permisos.", "Reintentar",this::refresh);});}
        });
    }
    private boolean current(int ticket){return ticket==generation&&!isFinishing()&&!isDestroyed();}
    private void showState(String title,String hint,String action,Runnable callback){
        grid.setVisibility(View.GONE);trashScroll.setVisibility(View.GONE);statePanel.setVisibility(View.VISIBLE);statePanel.removeAllViews();
        TextView strong=text(title,22,TEXT,true),line=text(hint,15,MUTED,false);
        strong.setGravity(Gravity.CENTER);line.setGravity(Gravity.CENTER);line.setPadding(0,dp(9),0,dp(17));
        statePanel.addView(strong);statePanel.addView(line);
        if(action!=null){Button b=button(action,true);b.setOnClickListener(v->callback.run());statePanel.addView(b,lp(-2,47));}
    }
    private final class ShelfAdapter extends BaseAdapter {
        List<MediaShelf.Media> items=Collections.emptyList();
        void submit(List<MediaShelf.Media> list){items=list;notifyDataSetChanged();}
        @Override public int getCount(){return items.size();}
        @Override public Object getItem(int pos){return items.get(pos);}
        @Override public long getItemId(int pos){return pos;}
        @Override public View getView(int pos,View recycled,ViewGroup parent){
            Cell tile=recycled instanceof Cell?(Cell)recycled:new Cell();
            MediaShelf.Media m=items.get(pos);tile.title.setText(m.name);
            tile.kind.setText(m.video?"▶  "+duration(m.durationMillis):"Foto");
            tile.setContentDescription((m.video?"Video: ":"Foto: ")+m.name);
            tile.setActivated(selected.containsKey(m.uri));
            tile.setStateDescription(selectionMode?(tile.isActivated()?"Seleccionado":"Sin seleccionar"):null);
            tile.check.setVisibility(tile.isActivated()?View.VISIBLE:View.GONE);
            tile.mark.setVisibility(tile.isActivated()?View.VISIBLE:View.GONE);
            tile.image.setImageDrawable(null);
            String k=m.uri+"#"+m.dateMillis;tile.image.setTag(k);
            Bitmap bitmap=thumbs.get(k);
            if(bitmap!=null)tile.image.setImageBitmap(bitmap);
            else pictures.execute(()->{
                try{
                    Bitmap loaded=MediaShelf.thumbnail(getContentResolver(),m,dp(120));
                    thumbs.put(k,loaded);handler.post(()->{if(!isDestroyed()&&k.equals(tile.image.getTag()))tile.image.setImageBitmap(loaded);});
                }catch(Exception ignored){}
            });
            return tile;
        }
    }
    private String duration(long ms){
        long s=Math.max(0,ms/1000);return s>=3600?String.format(Locale.ROOT,"%d:%02d:%02d",s/3600,s/60%60,s%60):String.format(Locale.ROOT,"%d:%02d",s/60,s%60);
    }
    private final class Cell extends FrameLayout {
        final ImageView image;final TextView title,kind,check;final View mark;
        Cell(){
            super(MainActivity.this);setClipToOutline(true);setBackground(shape(SURFACE,0,9));
            int side=Math.max(dp(86),(getResources().getDisplayMetrics().widthPixels-dp(40))/3);
            setLayoutParams(new android.widget.AbsListView.LayoutParams(-1,Math.min(dp(194),side)));
            image=new ImageView(MainActivity.this);image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            addView(image,new FrameLayout.LayoutParams(-1,-1));
            LinearLayout name=vertical();name.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{Color.TRANSPARENT,0xDC0D1424,0xEF0D1424}));
            name.setPadding(dp(6),dp(10),dp(6),dp(5));
            kind=text("",10,MINT,true);title=text("",11,TEXT,true);title.setSingleLine(true);title.setEllipsize(TextUtils.TruncateAt.END);
            name.addView(kind);name.addView(title);addView(name,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
            mark=new View(MainActivity.this);mark.setBackground(shape(0x2875E5D3,MINT,9));
            mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);addView(mark,new FrameLayout.LayoutParams(-1,-1));
            check=text("✓",15,NIGHT,true);check.setGravity(Gravity.CENTER);check.setBackground(shape(MINT,0,15));
            check.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            FrameLayout.LayoutParams corner=new FrameLayout.LayoutParams(dp(27),dp(27),Gravity.TOP|Gravity.END);
            corner.setMargins(0,dp(5),dp(5),0);addView(check,corner);
        }
    }
    private void preview(MediaShelf.Media m){
        Dialog dialog=new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout display=vertical();display.setBackgroundColor(NIGHT);display.setPadding(dp(12),dp(12),dp(12),dp(8));
        LinearLayout header=new LinearLayout(this);header.setGravity(Gravity.CENTER_VERTICAL);
        Button close=button("Volver",false);close.setOnClickListener(v->dialog.dismiss());header.addView(close,lp(-2,44));
        TextView name=text(m.name,16,TEXT,true);name.setPadding(dp(11),0,0,0);name.setMaxLines(2);name.setEllipsize(TextUtils.TruncateAt.END);
        header.addView(name,new LinearLayout.LayoutParams(0,-2,1));display.addView(header);
        FrameLayout media=new FrameLayout(this);media.setBackgroundColor(0xFF080C16);
        display.addView(media,new LinearLayout.LayoutParams(-1,0,1));
        TextView error=text("",15,MUTED,false);error.setGravity(Gravity.CENTER);error.setPadding(dp(12),0,dp(12),0);error.setVisibility(View.GONE);
        ProgressBar progress=new ProgressBar(this);media.addView(progress,new FrameLayout.LayoutParams(dp(38),dp(38),Gravity.CENTER));
        final VideoView video;
        final Animatable[] animation={null};
        if(m.video){
            video=new VideoView(this);media.addView(video,0,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
            MediaController player=new MediaController(this);player.setAnchorView(video);video.setMediaController(player);
            video.setOnPreparedListener(mp->{progress.setVisibility(View.GONE);video.start();});
            video.setOnErrorListener((mp,what,extra)->{
                progress.setVisibility(View.GONE);error.setText("Este video no se pudo reproducir aquí. Puedes probar con otra app.");error.setVisibility(View.VISIBLE);return true;
            });
        }else{
            video=null;ImageView img=new ImageView(this);img.setScaleType(ImageView.ScaleType.FIT_CENTER);img.setContentDescription(m.name);
            media.addView(img,0,new FrameLayout.LayoutParams(-1,-1));
            pictures.execute(()->{
                try{
                    Drawable drawable=MediaShelf.drawable(getContentResolver(),m.uri,2048);
                    handler.post(()->{
                        if(!dialog.isShowing())return;
                        progress.setVisibility(View.GONE);img.setImageDrawable(drawable);
                        if(drawable instanceof Animatable){animation[0]=(Animatable)drawable;animation[0].start();}
                    });
                }catch(Exception e){handler.post(()->{if(dialog.isShowing()){progress.setVisibility(View.GONE);error.setText("Este formato no se pudo abrir aquí. Puedes probar con otra app.");error.setVisibility(View.VISIBLE);}});}
            });
        }
        media.addView(error,new FrameLayout.LayoutParams(-1,-2,Gravity.CENTER));
        String details=(m.video?"Video":"Foto")+"  ·  "+m.album+(m.dateMillis>0?"  ·  "+DateFormat.getDateInstance(DateFormat.MEDIUM).format(new Date(m.dateMillis)):"");
        TextView hint=text(details,12,MUTED,false);hint.setGravity(Gravity.CENTER_HORIZONTAL);hint.setPadding(0,dp(7),0,dp(7));display.addView(hint);
        LinearLayout actions=new LinearLayout(this);
        addAction(actions,"Editar",true,()->{
            if(video!=null)video.pause();
            Intent i=new Intent().setClassName(getPackageName(),"cl.garces.galeriaclara.EditorActivity");
            i.setData(m.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            i.putExtra("uri",m.uri.toString());i.putExtra("video",m.video);
            try{startActivity(i);dialog.dismiss();}catch(ActivityNotFoundException e){toast("El editor no está disponible.");}
        });
        addAction(actions,"Abrir con…",false,()->external(m));
        addAction(actions,"Compartir",false,()->share(m));
        if(m.managed){
            LinearLayout destructive=new LinearLayout(this);
            addAction(destructive,"Mover a la papelera",false,()->confirmMove(m,dialog));
            display.addView(actions);display.addView(destructive);
        }else display.addView(actions);
        dialog.setContentView(display);
        dialog.setOnDismissListener(d->{if(video!=null)video.stopPlayback();if(animation[0]!=null)animation[0].stop();});
        dialog.show();
        Window w=dialog.getWindow();
        if(w!=null){w.setBackgroundDrawable(new ColorDrawable(NIGHT));w.setStatusBarColor(NIGHT);w.setNavigationBarColor(NIGHT);w.setLayout(-1,-1);w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);}
        if(video!=null)video.setVideoURI(m.uri);
    }
    private void addAction(LinearLayout bar,String label,boolean primary,Runnable action){
        Button b=button(label,primary);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(49),1);p.setMargins(dp(3),0,dp(3),0);
        b.setOnClickListener(v->action.run());bar.addView(b,p);
    }
    private void external(MediaShelf.Media m){
        Intent i=new Intent(Intent.ACTION_VIEW).setDataAndType(m.uri,m.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try{startActivity(Intent.createChooser(i,"Abrir con otra aplicación"));}catch(ActivityNotFoundException e){toast("No hay otra app instalada que abra este archivo.");}
    }
    private void toast(String t){if(!isDestroyed())Toast.makeText(this,t,Toast.LENGTH_LONG).show();}
    private void share(MediaShelf.Media m){
        Intent i=new Intent(Intent.ACTION_SEND).setType(m.mime);
        i.putExtra(Intent.EXTRA_STREAM,m.uri);
        i.setClipData(ClipData.newRawUri(m.name,m.uri));
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try{startActivity(Intent.createChooser(i,"Compartir archivo"));}catch(ActivityNotFoundException e){toast("No hay apps disponibles para compartir.");}
    }
    private void toggleSelection(MediaShelf.Media media){
        if(busy)return;
        if(selected.containsKey(media.uri))selected.remove(media.uri);
        else if(selected.size()>=MAX_SELECTION){toast("Selecciona hasta "+MAX_SELECTION+" archivos por vez.");return;}
        else selected.put(media.uri,media);
        renderSelection(true);
    }
    private void exitSelection(){
        boolean changed=selectionMode||!selected.isEmpty();
        selectionMode=false;selected.clear();restoredSelection=null;renderSelection(changed);
    }
    private void renderSelection(boolean redraw){
        if(selectionBar==null)return;
        boolean active=selectionMode&&!trashPage;
        selectionBar.setVisibility(active?View.VISIBLE:View.GONE);
        selectMode.setVisibility(!active&&!trashPage&&adapter.getCount()>0?View.VISIBLE:View.GONE);
        int n=selected.size();
        selectionCount.setText(n==1?"1 archivo seleccionado":n+" archivos seleccionados");
        selectionShare.setEnabled(n>0&&!busy);selectionTrash.setEnabled(n>0&&!busy);
        selectionShare.setAlpha(selectionShare.isEnabled()?1f:.52f);
        selectionTrash.setAlpha(selectionTrash.isEnabled()?1f:.52f);
        if(redraw)adapter.notifyDataSetChanged();
    }
    private void shareSelection(){
        if(busy||selected.isEmpty())return;
        ArrayList<Uri> streams=new ArrayList<>();
        List<MediaShelf.Media> snapshot=new ArrayList<>(selected.values());
        String mime=selectionMime(snapshot);
        ClipData clips=null;
        for(MediaShelf.Media media:snapshot){
            if(!ContentResolver.SCHEME_CONTENT.equals(media.uri.getScheme()))continue;
            streams.add(media.uri);
            ClipData.Item item=new ClipData.Item(media.uri);
            if(clips==null)clips=new ClipData("Archivos seleccionados",new String[]{mime},item);
            else clips.addItem(item);
        }
        if(streams.isEmpty()||clips==null)return;
        Intent i=new Intent(Intent.ACTION_SEND_MULTIPLE).setType(mime);
        i.putParcelableArrayListExtra(Intent.EXTRA_STREAM,streams);
        i.setClipData(clips);i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        Intent chooser=Intent.createChooser(i,"Compartir "+streams.size()+(streams.size()==1?" archivo":" archivos"));
        chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);chooser.setClipData(clips);
        try{startActivity(chooser);}catch(ActivityNotFoundException e){toast("No hay apps disponibles para esta selección.");}
    }
    static String selectionMime(List<MediaShelf.Media> items){
        if(items.isEmpty())return "*/*";
        String first=items.get(0).mime;
        boolean same=true,images=true,videos=true;
        for(MediaShelf.Media m:items){
            same &= first!=null && first.equals(m.mime);
            images &= !m.video;videos &= m.video;
        }
        if(same&&(images&&first.startsWith("image/")||videos&&first.startsWith("video/")))return first;
        return images?"image/*":videos?"video/*":"*/*";
    }
    private void confirmMove(MediaShelf.Media m,Dialog preview){
        confirmMove(Collections.singletonList(m),preview);
    }
    private void confirmMove(List<MediaShelf.Media> items,Dialog preview){
        if(busy||items.isEmpty())return;
        List<MediaShelf.Media> snapshot=new ArrayList<>(items);
        if(snapshot.size()>MAX_SELECTION)return;
        for(MediaShelf.Media m:snapshot)if(!m.managed)return;
        new AlertDialog.Builder(this).setTitle(snapshot.size()==1?"¿Mover a la papelera?":"¿Mover "+snapshot.size()+" archivos a la papelera?")
            .setMessage("La app guardará copias privadas verificadas. Android pedirá confirmar antes de retirar los originales. Puedes recuperarlos durante 7 días. Al desinstalar la app se pierde su papelera.")
            .setNegativeButton("Cancelar",null).setPositiveButton("Continuar",(d,which)->stageMove(snapshot,preview)).show();
    }
    private void stageMove(List<MediaShelf.Media> items,Dialog previous){
        if(busy||isDestroyed()||isFinishing())return;
        busy=true;renderSelection(false);
        toast(items.size()==1?"Preparando una copia segura…":"Preparando copias seguras…");
        List<Uri> originals=new ArrayList<>();
        for(MediaShelf.Media item:items)originals.add(item.uri);
        io.execute(()->{
            try {
                TrashStore.DeleteRequest request=trashStore.prepareDelete(originals);
                undispatchedTrash=request.requestCode;
                handler.post(()->{
                    undispatchedTrash=0;
                    if(isDestroyed()||isFinishing()){completeAfterLaunchFailure(request.requestCode);return;}
                    if(previous!=null)previous.dismiss();
                    try{
                        startIntentSenderForResult(request.intent.getIntentSender(),request.requestCode,null,0,0,0);
                    }catch(IntentSender.SendIntentException|RuntimeException e){
                        completeAfterLaunchFailure(request.requestCode);toast("No se pudo abrir la confirmación de Android.");
                    }
                });
            }catch(TrashStore.OriginalPhotoPermissionException e){
                handler.post(()->{
                    if(isDestroyed()||isFinishing())return;
                    busy=false;renderSelection(false);
                    if(granted(Manifest.permission.ACCESS_MEDIA_LOCATION)){
                        toast("Android no entregó una foto original completa. No se movió ningún archivo.");return;
                    }
                    new AlertDialog.Builder(this).setTitle("Conservar la foto original")
                        .setMessage("Para moverla sin perder sus metadatos, Android pide permiso de ubicación de archivos multimedia. La app no solicita la ubicación del teléfono ni envía tus datos. Si no lo concedes, la foto queda intacta.")
                        .setNegativeButton("Cancelar",null).setPositiveButton("Dar permiso",(d,i)->{
                            deferredMove=new ArrayList<>(items);deferredPreview=previous;
                            requestPermissions(new String[]{Manifest.permission.ACCESS_MEDIA_LOCATION},PHOTO_ORIGINAL);
                        }).show();
                });
            }catch(Exception e){handler.post(()->{busy=false;renderSelection(false);toast("No se pudieron preparar las copias. No se movió ningún archivo.");});}
        });
    }
    private void completeAfterLaunchFailure(int request){
        if(io.isShutdown()){TrashStore.abandonInFlight(request);return;}
        try{
            io.execute(()->{
                try{trashStore.completeDelete(request,false);}catch(Exception ignored){}
                handler.post(()->{busy=false;refresh();});
            });
        }catch(RejectedExecutionException e){TrashStore.abandonInFlight(request);}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==DOCUMENT&&result==RESULT_OK&&data!=null&&data.getData()!=null) {
            Uri uri=data.getData();
            io.execute(()->{
                MediaShelf.Media m=MediaShelf.document(getContentResolver(),uri);
                handler.post(()->{if(isDestroyed()||isFinishing())return;if(m==null)toast("Selecciona una foto o un video.");else preview(m);});
            });
            return;
        }
        if(TrashStore.isDeleteRequest(request)){
            busy=true;renderSelection(false);
            io.execute(()->{
                String message;int count=0;
                try{
                    count=trashStore.completeDelete(request,result==RESULT_OK);
                    message=count>0?(count==1?"1 archivo en la papelera.":count+" archivos en la papelera."):
                            result==RESULT_OK?"No se confirmó el movimiento. Revisa Galería o las copias de recuperación.":
                            "No se movió ningún archivo.";
                }catch(Exception e){message="No se pudo finalizar. Revisa las copias de recuperación en Papelera.";}
                String shown=message;boolean moved=count>0;
                handler.post(()->{busy=false;if(moved)exitSelection();toast(shown);refresh();});
            });
        }
    }
    private void renderTrash(int ticket){
        caption.setText("Las copias normales caducan a los 7 días.");
        grid.setVisibility(View.GONE);statePanel.setVisibility(View.GONE);trashScroll.setVisibility(View.VISIBLE);
        trashScroll.removeAllViews();
        TextView loading=text("Revisando la papelera…",15,MUTED,false);loading.setPadding(dp(7),dp(10),0,0);trashScroll.addView(loading);
        io.execute(()->{
            try{
                trashStore.cleanupExpired();List<TrashStore.Entry> rows=trashStore.list();
                handler.post(()->{if(current(ticket))paintTrash(rows);});
            }catch(Exception e){handler.post(()->{if(current(ticket))showState("No se pudo abrir la papelera","Tus archivos no se modificaron.", "Reintentar",this::refresh);});}
        });
    }
    private void paintTrash(List<TrashStore.Entry> entries){
        if(entries.isEmpty()){
            showState("La papelera está vacía","Los archivos que muevas aquí se podrán restaurar por 7 días.",null,null);return;
        }
        trashScroll.removeAllViews();LinearLayout table=vertical();trashScroll.addView(table);
        LinearLayout header=new LinearLayout(this);header.setGravity(Gravity.CENTER_VERTICAL);header.setPadding(0,dp(3),0,dp(8));
        int recoveries=0;for(TrashStore.Entry entry:entries)if(entry.recovery)recoveries++;
        int trashCount=entries.size()-recoveries;
        TextView total=text(entries.size()==1?"1 archivo":entries.size()+" archivos",19,TEXT,true);
        header.addView(total,new LinearLayout.LayoutParams(0,-2,1));
        if(trashCount>0){
            Button empty=button("Vaciar papelera",false);header.addView(empty,lp(-2,45));
            empty.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("¿Vaciar la papelera?")
                .setMessage("Se eliminarán permanentemente "+(trashCount==1?"1 archivo":trashCount+" archivos")+". Las copias de recuperación pendientes se conservan. No se puede deshacer.")
                .setNegativeButton("Cancelar",null).setPositiveButton("Vaciar",(d,w)->trashOperation(()->trashStore.empty(),"Papelera vaciada.")).show());
        }
        table.addView(header);
        for(TrashStore.Entry entry:entries){
            LinearLayout card=vertical();card.setPadding(dp(10),dp(10),dp(10),dp(7));card.setBackground(shape(SURFACE,BORDER,12));
            LinearLayout.LayoutParams row=new LinearLayout.LayoutParams(-1,-2);row.bottomMargin=dp(7);
            table.addView(card,row);
            LinearLayout meta=new LinearLayout(this);meta.setGravity(Gravity.CENTER_VERTICAL);
            if(!entry.video&&entry.file!=null&&entry.file.isFile()){
                ImageView pic=new ImageView(this);pic.setScaleType(ImageView.ScaleType.CENTER_CROP);pic.setBackground(shape(NIGHT,0,5));pic.setClipToOutline(true);
                LinearLayout.LayoutParams thumb=lp(54,54);thumb.rightMargin=dp(9);meta.addView(pic,thumb);
                pictures.execute(()->{
                    try{Bitmap b=MediaShelf.local(entry.file,dp(65));handler.post(()->{if(pic.isAttachedToWindow())pic.setImageBitmap(b);});}
                    catch(Exception ignored){}
                });
            }
            LinearLayout info=vertical();
            TextView name=text(entry.name,16,TEXT,true);name.setMaxLines(2);name.setEllipsize(TextUtils.TruncateAt.END);info.addView(name);
            String type=entry.video?"Video":"Foto";
            String when=entry.recovery?"Copia protegida: revisa si el original sigue en la galería.":"Caduca: "+DateFormat.getDateInstance(DateFormat.MEDIUM).format(new Date(entry.expiresAt));
            info.addView(text(type+"  ·  "+when,12,entry.recovery?MINT:MUTED,false));meta.addView(info,new LinearLayout.LayoutParams(0,-2,1));card.addView(meta);
            LinearLayout actions=new LinearLayout(this);actions.setPadding(0,dp(6),0,0);card.addView(actions);
            addAction(actions,"Restaurar",true,()->{
                if(entry.recovery)new AlertDialog.Builder(this).setTitle("¿Restaurar copia protegida?")
                    .setMessage("Si el archivo original todavía está en la galería, restaurar guardará otra copia.")
                    .setNegativeButton("Cancelar",null).setPositiveButton("Restaurar",(d,w)->trashOperation(()->trashStore.restore(entry),"Archivo restaurado.")).show();
                else trashOperation(()->trashStore.restore(entry),"Archivo restaurado.");
            });
            if(!entry.recovery)addAction(actions,"Eliminar",false,()->new AlertDialog.Builder(this).setTitle("¿Eliminar definitivamente?")
                .setMessage("Después no podrás restaurar este archivo.").setNegativeButton("Cancelar",null)
                .setPositiveButton("Eliminar",(d,w)->trashOperation(()->trashStore.purge(entry),"Archivo eliminado.")).show());
        }
    }
    interface TrashOperation{void perform()throws Exception;}
    private void trashOperation(TrashOperation op,String success){
        if(busy)return;
        busy=true;renderSelection(false);io.execute(()->{
            String message;
            try{op.perform();message=success;}catch(Exception e){message="No se pudo completar el cambio. Revisa la papelera.";}
            String shown=message;handler.post(()->{busy=false;toast(shown);refresh();});
        });
    }
}
