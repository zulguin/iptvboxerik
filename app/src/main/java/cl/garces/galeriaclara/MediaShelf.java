package cl.garces.galeriaclara;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.util.Size;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Only media that the platform exposes under this app's current permissions. */
final class MediaShelf {
    static final class Media {
        final Uri uri;
        final String name, mime, album;
        final boolean video, managed;
        final long dateMillis, durationMillis;
        Media(Uri uri, String name, String mime, String album, boolean video, boolean managed, long dateMillis, long durationMillis) {
            this.uri=uri; this.name=name; this.mime=mime; this.album=album;
            this.video=video; this.managed=managed; this.dateMillis=dateMillis; this.durationMillis=durationMillis;
        }
    }
    static List<Media> load(ContentResolver resolver, boolean images, boolean video, boolean partial) {
        ArrayList<Media> out=new ArrayList<>();
        if (images || partial) query(resolver, MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL), false, out);
        if (video || partial) query(resolver, MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL), true, out);
        out.sort(Comparator.comparingLong((Media m)->m.dateMillis).reversed().thenComparing(m->m.uri.toString()));
        return out;
    }
    private static void query(ContentResolver resolver, Uri table, boolean video, List<Media> found) {
        String[] cols=video?new String[]{"_id","_display_name","mime_type","bucket_display_name","date_added","datetaken","duration"}
                           :new String[]{"_id","_display_name","mime_type","bucket_display_name","date_added","datetaken"};
        try (Cursor c=resolver.query(table,cols,null,null,null)) {
            if(c==null)return;
            while(c.moveToNext()) {
                String name=nonEmpty(c.getString(1),video?"Video":"Foto");
                String mime=nonEmpty(c.getString(2),video?"video/*":"image/*");
                long date=c.getLong(5);
                found.add(new Media(ContentUris.withAppendedId(table,c.getLong(0)),name,mime,nonEmpty(c.getString(3),"Sin álbum"),
                        video,true,date>0?date:c.getLong(4)*1000L,video?c.getLong(6):0));
            }
        } catch (SecurityException ignored) {
            // The user may have narrowed the allowed selection during the query.
        }
    }
    static Media document(ContentResolver resolver, Uri uri) {
        String fallback=nonEmpty(uri.getLastPathSegment(),"Archivo");
        String name=fallback;
        try(Cursor c=resolver.query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){
            if(c!=null&&c.moveToFirst())name=nonEmpty(c.getString(0),fallback);
        }catch(RuntimeException ignored){}
        String mime=resolver.getType(uri);
        String lower=name.toLowerCase(Locale.ROOT);
        boolean video=(mime!=null&&mime.startsWith("video/"))||lower.matches(".*\\.(mp4|mov|mkv|avi|m4v|webm|3gp|mpg|mpeg|mts|ts|wmv)$");
        boolean image=(mime!=null&&mime.startsWith("image/"))||lower.matches(".*\\.(jpg|jpeg|png|heic|heif|avif|webp|gif|bmp|tiff?|dng|raw|cr2|cr3|nef|arw|psd|svg|jxl|ico)$");
        if (!video&&!image) return null;
        if(mime==null || !mime.startsWith(video?"video/":"image/"))mime=video?"video/*":"image/*";
        return new Media(uri,name,mime,"Archivo seleccionado",video,false,0,0);
    }
    static Bitmap thumbnail(ContentResolver resolver, Media media, int side) throws IOException {
        try { return resolver.loadThumbnail(media.uri,new Size(side,side),null); }
        catch (IOException | RuntimeException e) {
            if(media.video)throw new IOException("Video sin miniatura",e);
            return frame(resolver,media.uri,side);
        }
    }
    static Bitmap frame(ContentResolver resolver, Uri uri, int box) throws IOException {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver,uri), (d, info, src) -> {
            d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            int w=info.getSize().getWidth(), h=info.getSize().getHeight();
            int max=Math.max(w,h);
            if(max>box){d.setTargetSize(Math.max(1,(int)((long)w*box/max)),Math.max(1,(int)((long)h*box/max)));}
        });
    }
    static Drawable drawable(ContentResolver resolver, Uri uri, int box) throws IOException {
        return ImageDecoder.decodeDrawable(ImageDecoder.createSource(resolver,uri),(d,info,src)->{
            int w=info.getSize().getWidth(),h=info.getSize().getHeight(),max=Math.max(w,h);
            if(max>box)d.setTargetSize(Math.max(1,(int)((long)w*box/max)),Math.max(1,(int)((long)h*box/max)));
        });
    }
    static Bitmap local(File file, int box) throws IOException {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(file), (d,i,s) -> {
            d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            int w=i.getSize().getWidth(),h=i.getSize().getHeight(),max=Math.max(w,h);
            if(max>box)d.setTargetSize(Math.max(1,(int)((long)w*box/max)),Math.max(1,(int)((long)h*box/max)));
        });
    }
    static String nonEmpty(String candidate,String fallback){
        return candidate==null||candidate.isEmpty()?fallback:candidate;
    }
}
