package app.jmbatch.android;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

/** One serial batch. Only the official DeepSeek endpoint may receive a credential. */
final class OcrClient {
    static final String UAPI="https://uapis.cn/api/v1/image/ocr";
    static final String DEEPSEEK="https://api.deepseek.com/v1/tools/ocr";
    interface KeySource { String get() throws Exception; }
    interface Opener { HttpURLConnection open(URL url) throws IOException; }
    interface Progress { void provider(String name); }

    static final class Result {
        final List<OcrNumbers.Hit> hits;
        final boolean backup;
        final String warning;
        Result(List<OcrNumbers.Hit> hits, boolean backup, String warning) {
            this.hits=hits; this.backup=backup; this.warning=warning;
        }
    }
    static final class Failure extends IOException {
        final boolean canSwitch;
        Failure(String message, boolean canSwitch) { super(message); this.canSwitch=canSwitch; }
    }
    private final KeySource key;
    private final Opener opener;
    private volatile HttpURLConnection active;
    private volatile boolean cancelled;
    private boolean quotaGone, keyRejected;

    OcrClient(KeySource key) { this(key,url -> (HttpURLConnection)url.openConnection()); }
    OcrClient(KeySource key, Opener opener) { this.key=key; this.opener=opener; }

    void cancel() {
        cancelled=true;
        HttpURLConnection current=active;
        if(current!=null) new Thread(current::disconnect,"OCR-close").start();
    }
    private void check() throws InterruptedIOException {
        if(cancelled || Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
    }

    Result recognize(OcrImage image, Progress progress) throws IOException {
        check();
        String reason;
        try {
            if(quotaGone) throw new Failure("UAPI 本月免费额度已用完",true);
            progress.provider("UAPI");
            JSONObject json=send(image,null);
            return new Result(OcrNumbers.uapi(json,image.width,image.height),false,"");
        } catch(Failure e) {
            if(!e.canSwitch) throw e;
            reason=e.getMessage();
        } catch(JSONException e) {
            reason="UAPI 返回格式异常";
        } catch(IOException e) {
            reason="无法连接 UAPI";
        }
        check();
        if(key==null || keyRejected) throw new Failure(reason,false);
        String token;
        try {
            token=key.get();
            if(!OcrKey.valid(token)) throw new IllegalArgumentException();
        } catch(Exception e) {
            keyRejected=true;
            throw new Failure(reason+"，请重新配置 DeepSeek 密钥",false);
        }
        check();
        progress.provider("DeepSeek");
        try {
            return deepSeek(send(image,token));
        } catch(Failure e) {
            throw new Failure(reason+"。"+e.getMessage(),false);
        } catch(JSONException e) {
            throw new Failure(reason+"。DeepSeek 返回格式异常",false);
        } catch(IOException e) {
            throw new Failure(reason+"。无法连接 DeepSeek",false);
        }
    }

    static Result deepSeek(JSONObject json) throws JSONException, Failure {
        if(json.has("error")) throw new Failure("DeepSeek 识别失败",false);
        JSONArray pages=json.getJSONArray("pages");
        if(pages.length()==0) throw new Failure("DeepSeek 未返回结果",false);
        List<OcrNumbers.Hit> hits=new ArrayList<>();
        boolean truncated=false;
        for(int i=0;i<pages.length();i++) {
            JSONObject page=pages.getJSONObject(i);
            String finish=page.optString("finish_reason","stop");
            if(finish.equals("length")) truncated=true;
            else if(!finish.equals("stop")) throw new Failure("DeepSeek 未完成识别",false);
            hits.addAll(OcrNumbers.plain(page.getString("text")));
        }
        return new Result(hits,true,truncated?"DeepSeek 只返回了部分文字，请核对":"");
    }

    private Failure error(int status, String body, boolean ds) {
        String name=ds?"DeepSeek":"UAPI";
        if(status==413) return new Failure("图片太大，请裁剪后重试",false);
        if(status==400 || status==415 || status==422) return new Failure(name+" 无法读取此图片",false);
        if(ds && (status==401 || status==403 || status==402)) {
            keyRejected=true;
            return new Failure(status==402?"DeepSeek 余额不足":"DeepSeek 密钥无效或无权限",false);
        }
        if(!ds && (status==402 || body.contains("VISITOR_MONTHLY_QUOTA_EXHAUSTED"))) {
            quotaGone=true;
            return new Failure("UAPI 本月免费额度已用完",true);
        }
        if(status==429) return new Failure(name+" 请求频繁，请稍后再试",true);
        return new Failure(name+" 暂时不可用",status>=500 || status==408 || status==401 || status==403 || status==200);
    }

    private static String field(String boundary,String name,String value) {
        return "--"+boundary+"\r\nContent-Disposition: form-data; name=\""+name+"\"\r\n\r\n"+value+"\r\n";
    }
    private JSONObject send(OcrImage image, String token) throws IOException, JSONException {
        check();
        boolean ds=token!=null;
        String boundary="JM-"+UUID.randomUUID();
        String fields=ds?field(boundary,"purpose","text_recognition"):
                field(boundary,"need_location","true")+field(boundary,"enable_cls","false");
        byte[] head=(fields+"--"+boundary+"\r\nContent-Disposition: form-data; name=\"file\"; filename=\"image."
                +image.type+"\"\r\nContent-Type: image/"+image.type+"\r\n\r\n").getBytes(StandardCharsets.US_ASCII);
        byte[] end=("\r\n--"+boundary+"--\r\n").getBytes(StandardCharsets.US_ASCII);
        HttpURLConnection c=opener.open(new URL(ds?DEEPSEEK:UAPI));
        active=c;
        try {
            check();
            c.setInstanceFollowRedirects(false);
            c.setUseCaches(false);
            c.setConnectTimeout(12000);
            c.setReadTimeout(ds?185000:35000);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type","multipart/form-data; boundary="+boundary);
            if(ds) c.setRequestProperty("Authorization","Bearer "+token);
            c.setFixedLengthStreamingMode(head.length+image.data.length+end.length);
            try(OutputStream out=c.getOutputStream()) {
                out.write(head);
                for(int pos=0;pos<image.data.length;pos+=16384) {
                    check();
                    out.write(image.data,pos,Math.min(16384,image.data.length-pos));
                }
                out.write(end);
            }
            check();
            int status=c.getResponseCode();
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            try(InputStream in=status==200?c.getInputStream():c.getErrorStream()) {
                byte[] chunk=new byte[8192];
                int size;
                while(in!=null && (size=in.read(chunk))!=-1) {
                    check();
                    if(bytes.size()+size>4*1024*1024) throw new Failure("识别内容过多，请分图重试",false);
                    bytes.write(chunk,0,size);
                }
            }
            check();
            String body=bytes.toString("UTF-8").trim();
            if(status!=200) throw error(status,body,ds);
            JSONObject json=new JSONObject(body);
            if(json.has("error") || !json.optBoolean("success",true)) throw error(status,body,ds);
            return json;
        } finally {
            active=null;
            c.disconnect();
        }
    }
}
