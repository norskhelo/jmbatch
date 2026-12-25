package app.jmbatch.android;

import android.content.ContentResolver;
import android.graphics.*;
import android.media.ExifInterface;
import android.net.Uri;
import java.io.*;

/** The picker supplies a content grant. Never forward a URI, filename or EXIF data. */
final class OcrImage {
    private static final int MAX_BYTES=10_000_000;
    final int width,height;
    final byte[] data;
    final String type;

    OcrImage(byte[] data, String type, int width, int height) {
        this.data=data; this.type=type; this.width=width; this.height=height;
    }

    private static InputStream open(ContentResolver resolver, Uri uri) throws IOException {
        if(!"content".equals(uri.getScheme())) throw new IOException();
        InputStream in=resolver.openInputStream(uri);
        if(in==null) throw new IOException();
        return in;
    }

    private static Bitmap decode(ContentResolver resolver,Uri uri,long pixels) throws IOException {
        BitmapFactory.Options opts=new BitmapFactory.Options();
        opts.inJustDecodeBounds=true;
        try(InputStream in=open(resolver,uri)) { BitmapFactory.decodeStream(in,null,opts); }
        if(opts.outWidth<=0 || opts.outHeight<=0) throw new IOException();
        int orientation=1;
        if("image/jpeg".equals(opts.outMimeType)) {
            try(InputStream in=open(resolver,uri)) {
                orientation=new ExifInterface(in).getAttributeInt(ExifInterface.TAG_ORIENTATION,1);
            } catch(IOException ignored) { /* A missing EXIF segment doesn't invalidate a screenshot. */ }
        }
        int sample=1;
        while((long)(opts.outWidth/sample)*(opts.outHeight/sample)>pixels
                || Math.max(opts.outWidth,opts.outHeight)/sample>16384) sample*=2;
        opts.inSampleSize=sample;
        opts.inJustDecodeBounds=false;
        Bitmap image;
        try(InputStream in=open(resolver,uri)) { image=BitmapFactory.decodeStream(in,null,opts); }
        if(image==null) throw new IOException();
        Matrix m=new Matrix();
        switch(orientation) {
            case 2: m.setScale(-1,1); break;
            case 3: m.setRotate(180); break;
            case 4: m.setScale(1,-1); break;
            case 5: m.setRotate(90); m.postScale(-1,1); break;
            case 6: m.setRotate(90); break;
            case 7: m.setRotate(270); m.postScale(-1,1); break;
            case 8: m.setRotate(270); break;
            default: return image;
        }
        Bitmap rotated=Bitmap.createBitmap(image,0,0,image.getWidth(),image.getHeight(),m,true);
        if(image!=rotated) image.recycle();
        return rotated;
    }

    static OcrImage read(ContentResolver resolver,Uri uri) throws IOException {
        // Re-encode pixels only, without embedding the original file or its metadata.
        Bitmap image=decode(resolver,uri,Math.min(6000000L,Runtime.getRuntime().maxMemory()/24));
        try {
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            boolean png=image.hasAlpha();
            if(!image.compress(png?Bitmap.CompressFormat.PNG:Bitmap.CompressFormat.JPEG,97,bytes))
                throw new IOException();
            if(bytes.size()>MAX_BYTES) {
                bytes.reset();
                png=false;
                if(!image.compress(Bitmap.CompressFormat.JPEG,88,bytes) || bytes.size()>MAX_BYTES)
                    throw new IOException();
            }
            return new OcrImage(bytes.toByteArray(),png?"png":"jpeg",image.getWidth(),image.getHeight());
        } finally { image.recycle(); }
    }

    static Bitmap preview(ContentResolver resolver, Uri uri, OcrNumbers.Hit hit) throws IOException {
        Bitmap image=decode(resolver,uri,Math.min(4000000L,Runtime.getRuntime().maxMemory()/24));
        int h=image.getHeight(),w=image.getWidth();
        int margin=Math.max(3,(int)((hit.bottom-hit.top)*h*.16));
        int start=Math.max(0,(int)(hit.top*h)-margin);
        int end=Math.min(h,(int)Math.ceil(hit.bottom*h)+margin);
        if(end<=start || end-start==h) return image;
        Bitmap strip=Bitmap.createBitmap(image,0,start,w,end-start);
        if(image!=strip) image.recycle();
        return strip;
    }
}
