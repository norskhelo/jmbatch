package app.jmbatch.android;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.*;
import org.json.*;

/** Keep OCR independent of task creation. Even a plausible number can be missing a digit. */
final class OcrNumbers {
    private static final Pattern ID = Pattern.compile("(?<![0-9])[0-9]{5,7}(?![0-9])");
    private static final Pattern PIECE = Pattern.compile("[0-9]+");
    private static final Pattern HAN = Pattern.compile("[\\u4e00-\\u9fff]");
    private static final Pattern NOISE = Pattern.compile(
            "小红书号|抖音号|粉丝勋章|(?:no|cd)\\s*\\.\\s*\\d+|lv\\s*\\d|\\d+(?:天|小时|分钟)前|条回复|昨天\\s*\\d+:|评论\\s*\\(?\\d+|^\\d+月\\d+日|^\\d{1,2}:\\d\\d$|[0-9]+%", Pattern.CASE_INSENSITIVE);
    private static final Pattern INDEX = Pattern.compile("^\\s*[0-9]{1,2}\\s*[.、)]\\s*(?=(?:[Jj][Mm]\\s*)?[0-9]{5,7}(?![0-9]))");
    private static final Pattern DATE = Pattern.compile("\\d{1,4}[-./年]\\d{1,2}[-./月]\\d{1,2}");
    private static final Pattern GAME = Pattern.compile("级|伤害|攻击力|分钟");
    // DeepSeek layout coordinates must never become IDs (including an incomplete final tag).
    private static final Pattern BOX = Pattern.compile("(?is)<\\|box\\|>.*?(?:<\\|/box\\|>|\\z)");
    private static final Pattern TAG = Pattern.compile("(?i)<\\|/?(?:ref|det|box)\\|>");
    private static final Pattern DET = Pattern.compile("(?is)<\\|det\\|>.*?(?:<\\|/det\\|>|\\z)");

    static final class Hit {
        final String code, fragments;
        final float top, bottom;
        Hit(String code, String fragments, Line line, int height) {
            this.code=code;
            this.fragments=fragments;
            top=height>0 ? line.top/(float)height : 0;
            bottom=height>0 ? line.bottom/(float)height : 1;
        }
        boolean joined() { return !fragments.isEmpty(); }
    }

    private static final class Line {
        String text;
        int left, right, top, bottom;
        Line(String s, int x, int y, int w, int h) {
            text=s; left=x; right=x+w; top=y; bottom=y+h;
        }
        int height() { return bottom-top; }
        float center() { return (top+bottom)/2f; }
        void append(Line after) {
            text+=" "+after.text;
            left=Math.min(left,after.left); right=Math.max(right,after.right);
            top=Math.min(top,after.top); bottom=Math.max(bottom,after.bottom);
        }
    }

    private static String normalize(String s) {
        return Normalizer.normalize(s,Normalizer.Form.NFKC).trim();
    }

    static List<Hit> uapi(JSONObject response, int width, int height) throws JSONException {
        JSONArray words=response.optJSONArray("words_result");
        if(words==null || words.length()==0) {
            String plain=response.optString("plain_text",response.optString("text",""));
            if(words==null && plain.isEmpty()) throw new JSONException("missing OCR text");
            return plain(plain);
        }
        List<Line> boxes=new ArrayList<>();
        for(int i=0;i<words.length();i++) {
            JSONObject word=words.getJSONObject(i);
            String text=normalize(word.getString("words"));
            if(text.isEmpty() || NOISE.matcher(text).find()) continue;
            JSONObject l=word.optJSONObject("location");
            if(l==null || l.optInt("height")<=0) {
                StringBuilder s=new StringBuilder();
                for(int n=0;n<words.length();n++) s.append(words.getJSONObject(n).getString("words")).append('\n');
                return plain(s.toString());
            }
            Line b=new Line(text,l.getInt("left"),l.getInt("top"),l.getInt("width"),l.getInt("height"));
            // Exclude the status bar, but keep the first line on a cropped or tall image.
            if(b.center()<height*.037 && !ID.matcher(text).find()
                    && ((height>width*1.7 && height<width*2.8)
                    || text.matches(".*(?:\\dG|%|[kKmM]/[sS]|HD\\d?|\\d:\\d\\d).*"))) continue;
            if(b.left>width*.78 && (b.height()<width*.034 || text.matches("(?i)^(NO|CD)[. ].*"))) continue;
            boxes.add(b);
        }
        boxes.sort(Comparator.comparingDouble(Line::center).thenComparingInt(b -> b.left));
        List<Line> rows=new ArrayList<>();
        for(int start=0;start<boxes.size();) {
            Line anchor=boxes.get(start);
            int end=start+1;
            while(end<boxes.size()) {
                Line next=boxes.get(end);
                if(next.center()-anchor.center()>=Math.min(next.height(),anchor.height())*.52) break;
                end++;
            }
            boxes.subList(start,end).sort(Comparator.comparingInt(b -> b.left));
            Line row=boxes.get(start);
            for(int i=start+1;i<end;i++) row.append(boxes.get(i));
            rows.add(row);
            start=end;
        }
        return extract(rows,width,height);
    }

    static List<Hit> plain(String text) {
        String clean=BOX.matcher(normalize(text)).replaceAll(" ");
        clean=DET.matcher(clean).replaceAll(" ");
        clean=TAG.matcher(clean).replaceAll(" ");
        List<Line> lines=new ArrayList<>();
        for(String raw:clean.split("[\\r\\n]+")) {
            String s=raw.trim();
            if(!s.isEmpty() && !NOISE.matcher(s).find()) lines.add(new Line(s,0,0,0,0));
        }
        return extract(lines,0,0);
    }

    private static List<Hit> extract(List<Line> lines, int width, int height) {
        List<Hit> result=new ArrayList<>();
        for(int i=0;i<lines.size();i++) {
            Line row=lines.get(i);
            String s=INDEX.matcher(row.text).replaceFirst("");
            if(i+1<lines.size() && !ID.matcher(s).find() && PIECE.matcher(s).find()) {
                Line next=lines.get(i+1);
                float gap=next.center()-row.center();
                boolean wrapped=width>0 ? row.right>=width*.84 && Math.abs(next.left-row.left)<.09*width
                        && gap>0 && gap<row.height()*2.4 && next.right<.64*width
                        : s.length()>=10 && next.text.matches("^[0-9]{1,4}(小时|分钟|次|个|场)[。,.!]?$");
                if(wrapped && !ID.matcher(next.text).find() && !next.text.matches("[0-9]+")) {
                    row.append(next); s+=" "+next.text; i++;
                }
            }
            for(String part:s.split("[。!！?？;；\\n]")) {
                Matcher matches=ID.matcher(part);
                boolean direct=false;
                while(matches.find()) {
                    direct=true;
                    if(Long.parseLong(matches.group())>0) result.add(new Hit(matches.group(),"",row,height));
                }
                if(direct || !HAN.matcher(part).find() ||
                        (DATE.matcher(part).find() && !GAME.matcher(part).find())) continue;
                Matcher digits=PIECE.matcher(part);
                List<String> parts=new ArrayList<>();
                StringBuilder code=new StringBuilder();
                while(digits.find() && code.length()<=7) {
                    parts.add(digits.group()); code.append(digits.group());
                }
                if(parts.size()>1 && code.length()>=5 && code.length()<=7 && Long.parseLong(code.toString())>0)
                    result.add(new Hit(code.toString(),String.join(" + ",parts),row,height));
            }
        }
        return result;
    }
}
