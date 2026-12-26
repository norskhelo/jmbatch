package app.jmbatch.android;

import android.content.ContentResolver;
import android.graphics.*;
import android.media.ExifInterface;
import android.net.Uri;
import java.io.*;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/** The picker supplies a content grant. Never forward a URI, filename or EXIF data. */
final class OcrImage {
    private static final int MAX_BYTES=10_000_000;
    final int width,height;
    final byte[] data;
    final String type;

    OcrImage(byte[] data, String type, int width, int height) {
        this.data=data; this.type=type; this.width=width; this.height=height;
    }

    void post(HttpURLConnection connection,BooleanSupplier cancelled,String... fields)throws IOException{
        String boundary="JM-"+UUID.randomUUID();
        StringBuilder form=new StringBuilder();
        for(int i=0;i<fields.length;i+=2){
            form.append("--").append(boundary).append("\r\nContent-Disposition: form-data; name=\"")
                    .append(fields[i]).append("\"\r\n\r\n").append(fields[i+1]).append("\r\n");
        }
        byte[] head=(form+"--"+boundary+"\r\nContent-Disposition: form-data; name=\"file\"; filename=\"image."
                +type+"\"\r\nContent-Type: image/"+type+"\r\n\r\n").getBytes(StandardCharsets.US_ASCII);
        byte[] end=("\r\n--"+boundary+"--\r\n").getBytes(StandardCharsets.US_ASCII);
        connection.setRequestMethod("POST");
        connection.setDoOutput(true);
        connection.setRequestProperty("Content-Type","multipart/form-data; boundary="+boundary);
        connection.setFixedLengthStreamingMode(head.length+data.length+end.length);
        if(cancelled.getAsBoolean())throw new InterruptedIOException();
        try(OutputStream out=connection.getOutputStream()){
            out.write(head);
            for(int pos=0;pos<data.length;pos+=16384){
                if(cancelled.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                out.write(data,pos,Math.min(16384,data.length-pos));
            }
            out.write(end);
        }
    }

    private static InputStream open(ContentResolver resolver, Uri uri) throws IOException {
        if(!"content".equals(uri.getScheme())) throw new IOException();
        InputStream in=resolver.openInputStream(uri);
        if(in==null) throw new IOException();
        return in;
    }

    static Bitmap decode(ContentResolver resolver,Uri uri,long pixels) throws IOException {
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
        return read(resolver,uri,null);
    }

    // All coordinates refer to the upright image, independent of display scale and padding.
    private static Bitmap selected(Bitmap source,RectF area) throws IOException {
        if(area==null)return source;
        int w=source.getWidth(),h=source.getHeight();
        int left=Math.round(w*area.left),top=Math.round(h*area.top);
        int right=Math.round(w*area.right),bottom=Math.round(h*area.bottom);
        if(left<0||top<0||right>w||bottom>h||left>=right||top>=bottom){
            source.recycle();
            throw new IOException("Invalid image region");
        }
        if(left==0&&top==0&&right==w&&bottom==h)return source;
        Bitmap cut=Bitmap.createBitmap(source,left,top,right-left,bottom-top);
        if(cut!=source)source.recycle();
        return cut;
    }

    static OcrImage read(ContentResolver resolver,Uri uri,RectF area) throws IOException {
        // Re-encode pixels only, without embedding the original file or its metadata.
        Bitmap image=selected(decode(resolver,uri,Math.min(6000000L,Runtime.getRuntime().maxMemory()/24)),area);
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
        return preview(resolver,uri,hit,null);
    }
    static Bitmap preview(ContentResolver resolver, Uri uri, OcrNumbers.Hit hit,RectF area) throws IOException {
        Bitmap image=selected(decode(resolver,uri,Math.min(4000000L,Runtime.getRuntime().maxMemory()/24)),area);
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
