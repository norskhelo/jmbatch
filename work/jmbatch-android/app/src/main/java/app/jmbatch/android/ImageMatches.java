package app.jmbatch.android;

import java.net.URI;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.*;
import org.json.*;

/** Match only verified JM sources. The percentage always belongs to the original image. */
final class ImageMatches {
    static final int DIRECT_MIN=45, TITLE_MIN=50, MAX_BOOKS=5, MAX_QUERIES=3;
    private static final Set<String> TITLE_SOURCES=new HashSet<>(Arrays.asList(
            "ehentai","nhentai","panda","manhuacat"));
    static final class Book {
        final String code, title;
        final double score;
        int chapters, chapter;
        String chapterId="";
        Book(String code,String title,double score) {
            this.code=code;
            this.title=title;
            this.score=score;
        }
    }
    static final class Result {
        final List<Book> books=new ArrayList<>();
        final List<String> titles=new ArrayList<>();
        final List<Result> alternatives=new ArrayList<>();
        String source="",illustration="";
        double score;
        boolean partial,cached,pictureFailed;
        String warning="";
        boolean fromTitle(){return !titles.isEmpty();}
        String sourceName(){
            switch(source){
                case "nhentai":return "NHentai";
                case "panda":return "Panda";
                case "manhuacat":return "漫画猫";
                default:return "E-Hentai";
            }
        }
        void useTitle(Result hint){
            titles.clear();
            titles.addAll(hint.titles);
            source=hint.source;
            score=hint.score;
        }
        Result clues(){
            Result r=new Result();
            r.useTitle(this);
            r.partial=partial;
            return r;
        }
    }

    private static final Pattern ID=Pattern.compile("[1-9][0-9]{2,9}");
    private static final Pattern PATH=Pattern.compile("/(album|photo)/([1-9][0-9]{2,9})(?:/.*)?");
    static boolean valid(String value){return value!=null && ID.matcher(value).matches();}
    private static String field(JSONObject o,String key){return o==null||o.isNull(key)?"":o.optString(key,"");}
    private static String label(JSONObject o,String key){
        return o!=null&&o.opt(key) instanceof String?display(o.optString(key)):"";
    }
    private static String display(String title){
        return title.substring(0,Math.min(title.length(),512)).replaceAll("[\\p{C}\\s\\p{Z}]+"," ").trim();
    }
    private static String path(String value){
        try {return Objects.toString(URI.create(value).getPath(),"");}
        catch(IllegalArgumentException invalid){return "";}
    }
    private static Book direct(JSONObject segment,JSONObject meta,JSONObject source,String title,double score){
        Set<String> ids=new HashSet<>();
        ids.add(field(segment,"external_id"));
        ids.add(field(source,"id"));
        String photo="";
        for(String url:new String[]{field(segment,"source_url"),field(source,"url")}){
            if(url.isEmpty())continue;
            Matcher m=PATH.matcher(path(url));
            if(!m.matches())return null;
            ids.add(m.group(2));
            if("photo".equals(m.group(1)))photo=m.group(2);
        }
        ids.remove("");
        if(ids.size()!=1)return null;
        String id=ids.iterator().next();
        if(!valid(id))return null;
        Book book=new Book(id,title,score);
        String link=field(segment,"chapter_url");
        String n=field(segment,"chapter_no");
        String other=field(meta==null?null:meta.optJSONObject("facts"),"chapter");
        if(n.isEmpty())n=other;
        if(!other.isEmpty()&&!other.equals(n))book.chapter=-1;
        else if(n.matches("[1-9][0-9]{0,6}"))book.chapter=Integer.parseInt(n);
        if(!link.isEmpty()){
            Matcher m=PATH.matcher(path(link));
            if(m.matches()&&"photo".equals(m.group(1)))photo=m.group(2);
            else book.chapter=-1;
        }
        book.chapterId=photo;
        return book;
    }

    static Result parse(JSONObject data)throws JSONException {
        if(!"ok".equals(data.optString("status","ok")))throw new JSONException("search");
        JSONArray hits=data.getJSONArray("results");
        boolean valid=hits.length()==0;
        Map<String,Book> best=new LinkedHashMap<>();
        List<Result> candidates=new ArrayList<>();
        String illustration="";
        double pixivScore=0;
        Result r=new Result();
        r.partial=data.optBoolean("partial");
        for(int i=0;i<hits.length();i++){
            JSONObject hit=hits.optJSONObject(i);
            if(hit==null)continue;
            double value=hit.optDouble("score",Double.NaN);
            JSONArray segments=hit.optJSONArray("path_segments");
            if(segments==null||!Double.isFinite(value)||value<0||value>100)continue;
            valid=true;
            if(value<DIRECT_MIN)continue;
            for(int j=0;j<segments.length();j++){
                JSONObject seg=segments.optJSONObject(j);
                if(seg==null)continue;
                JSONObject meta=seg.optJSONObject("metadata");
                JSONObject source=meta==null?null:meta.optJSONObject("source");
                JSONObject title=meta==null?null:meta.optJSONObject("title");
                String key=field(seg,"source_key"), other=field(source,"key");
                if(key.isEmpty())key=other;
                if(!other.isEmpty()&&!other.equals(key))continue;
                String original=label(title,"japanese_or_alias");
                String primary=label(title,"primary");
                if("jmcomic".equals(key)){
                    Book b=direct(seg,meta,source,primary.isEmpty()?original:primary,value);
                    if(b!=null&&(!best.containsKey(b.code)||best.get(b.code).score<value))best.put(b.code,b);
                }else if("pixiv".equals(key)&&value>=TITLE_MIN&&value>pixivScore){
                    pixivScore=value;
                    illustration=primary.isEmpty()?original:primary;
                }else if(TITLE_SOURCES.contains(key)&&value>=TITLE_MIN){
                    Result hint=new Result();
                    hint.source=key;
                    hint.score=value;
                    addNames(hint,original);
                    addNames(hint,primary);
                    if(hint.fromTitle())candidates.add(hint);
                }
            }
        }
        if(!valid)throw new JSONException("missing results");
        if(!best.isEmpty()){
            List<Book> sorted=new ArrayList<>(best.values());
            sorted.sort((a,b)->Double.compare(b.score,a.score));
            r.books.addAll(sorted.subList(0,Math.min(MAX_BOOKS,sorted.size())));
            return r;
        }
        candidates.sort((a,b)->Double.compare(b.score,a.score));
        Map<String,Result> groups=new LinkedHashMap<>();
        for(Result hint:candidates){
            List<String> terms=queries(hint.titles);
            if(terms.isEmpty())continue;
            String id=key(clean(hint.titles.get(0)));
            if(id.length()<3)id=key(terms.get(0));
            Result first=groups.get(id);
            if(first!=null){
                for(String title:hint.titles)if(first.titles.size()<6&&!first.titles.contains(title))first.titles.add(title);
            }else if(groups.size()<MAX_QUERIES)groups.put(id,hint);
        }
        if(pixivScore>0&&(groups.isEmpty()||pixivScore>=groups.values().iterator().next().score)){
            r.source="pixiv";
            r.illustration=illustration;
            r.score=pixivScore;
            return r;
        }
        for(Result hint:groups.values()){
            if(!r.fromTitle())r.useTitle(hint);
            else r.alternatives.add(hint);
        }
        return r;
    }

    private static final Pattern CJK=Pattern.compile("[ぁ-ヿ一-鿿]");
    private static void addNames(Result hint,String value){
        // NH may supply a romanized name and a translated name in one field.
        List<String> parts=Arrays.asList(value.split("[|｜]"));
        parts.sort(Comparator.comparing(s->!CJK.matcher(clean(s)).find()));
        for(String part:parts){
            String title=part.trim();
            if(!title.isEmpty()&&!hint.titles.contains(title)&&hint.titles.size()<6)hint.titles.add(title);
        }
    }

    private static final Pattern DECOR=Pattern.compile("\\[[^\\[\\]]*\\]|\\([^()]*\\)");
    private static final Pattern QUOTED=Pattern.compile("[「『]([^」』]+)[」』]\\s*(.*)");
    private static final Pattern EDITION=Pattern.compile("(?:電子版|电子版|vol(?:ume)?\\.?|part|第)\\s*([0-9]+)",Pattern.CASE_INSENSITIVE);
    private static final Pattern CREDIT=Pattern.compile("^(?:\\s*【[^】]*(?:漢化|汉化|翻譯|翻译|家族社)[^】]*】)+");
    private static final Pattern BILINGUAL=Pattern.compile("^(.{2,}[ぁ-ヿ一-鿿])\\s+[A-Za-z]+(?:\\s+[A-Za-z]+)+$");
    private static String mainTitle(String clean){
        Matcher match=BILINGUAL.matcher(clean);
        return match.matches()&&editions(clean).isEmpty()?match.group(1):clean;
    }
    private static String clean(String name){
        String s=CREDIT.matcher(name).replaceFirst("").replace('（','(').replace('）',')').replace('［','[').replace('］',']');
        for(int i=0;i<3;i++)s=DECOR.matcher(s).replaceAll(" ");
        return s.replaceAll("[「」『』【】+|/\\\\:<>\\s]+"," ").replaceAll("^[ ~-]+|[ ~-]+$","");
    }
    private static String key(String text){
        String s=Normalizer.normalize(text,Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        String from="戰會國體畫圖冊學電櫻龍鬥战惡恶爲為",to="戦会国体画図册学电桜竜闘戦悪悪为为";
        for(int i=0;i<from.length();i++)s=s.replace(from.charAt(i),to.charAt(i));
        s=s.replace("戦斗","戦闘");
        return s.replaceAll("[^\\p{L}\\p{N}]","");
    }
    private static List<String> editions(String text){
        Matcher m=EDITION.matcher(Normalizer.normalize(text,Normalizer.Form.NFKC));
        List<String> values=new ArrayList<>();
        while(m.find())values.add(m.group(1));
        return values;
    }
    private static List<String> terms(String title){
        Matcher m=QUOTED.matcher(title);
        if(m.find()){
            String work=clean(m.group(1)),tail=clean(m.group(2));
            if(!work.isEmpty()&&!tail.isEmpty()){
                String[] parts=tail.split(" ");
                for(int i=parts.length-1;i>=0;i--)if(!editions(parts[i]).isEmpty())
                    return new ArrayList<>(new LinkedHashSet<>(Arrays.asList(work.split(" ")[0],parts[0],parts[i])));
            }
        }
        String[] parts=clean(title).split(" ");
        return parts.length<=4?Arrays.asList(parts):Arrays.asList(parts[0],parts[1],parts[parts.length-1]);
    }
    static List<String> queries(List<String> titles){
        LinkedHashSet<String> found=new LinkedHashSet<>();
        List<List<String>> plans=new ArrayList<>();
        for(String title:titles){
            String clean=clean(title),main=mainTitle(clean);
            if(!main.equals(clean))plans.add(terms(main));
            plans.add(terms(title));
            String traditional=main.replace("戦闘","戰鬥").replace("战斗","戰鬥")
                    .replace('悪','惡').replace('恶','惡').replace('为','為').replace('爲','為');
            if(!traditional.equals(main))plans.add(terms(traditional));
        }
        for(boolean firstOnly:new boolean[]{false,true})for(List<String> parts:plans){
            String q=firstOnly||parts.size()==1?parts.get(0):"+"+String.join(" +",parts);
            String k=key(q);
            if(q.length()>128||k.length()<3||k.matches("(?:jm)?[0-9]+")||!k.matches(".*\\p{L}.*"))continue;
            found.add(q);
            if(found.size()==MAX_QUERIES)return new ArrayList<>(found);
        }
        return new ArrayList<>(found);
    }

    // Spend the shared query budget on distinct works before retrying aliases.
    static Map<String,List<Result>> lookupPlan(Result raw){
        Map<String,List<Result>> plan=new LinkedHashMap<>();
        if(!raw.fromTitle())return plan;
        List<Result> hints=new ArrayList<>();
        hints.add(raw);
        hints.addAll(raw.alternatives);
        List<List<String>> terms=new ArrayList<>();
        for(Result hint:hints)terms.add(queries(hint.titles));
        for(int i=0;i<MAX_QUERIES;i++)for(int j=0;j<hints.size();j++){
            if(terms.get(j).size()<=i)continue;
            String term=terms.get(j).get(i);
            if(plan.containsKey(term)||plan.size()<MAX_QUERIES)
                plan.computeIfAbsent(term,k->new ArrayList<>()).add(hints.get(j));
        }
        return plan;
    }

    private static boolean containsTitle(String key,String wanted){
        if(wanted.length()<5)return false;
        // A bare volume suffix such as " 3" must not match " 30".
        if(!Character.isDigit(wanted.charAt(wanted.length()-1)))return key.contains(wanted);
        for(int at=key.indexOf(wanted);at>=0;at=key.indexOf(wanted,at+1)){
            int end=at+wanted.length();
            if(end==key.length()||!Character.isDigit(key.charAt(end)))return true;
        }
        return false;
    }

    static List<Book> byTitle(Result clue,JSONArray hits){
        List<String> required=editions(clean(clue.titles.get(0)));
        Set<String> keys=new HashSet<>(),aliases=new HashSet<>();
        for(String title:clue.titles){
            String clean=clean(title),k=key(clean),main=key(mainTitle(clean));
            if(k.length()>=3)keys.add(k);
            if(main.length()>=3)aliases.add(main);
        }
        Map<String,Book> exact=new LinkedHashMap<>(),translated=new LinkedHashMap<>(),partial=new LinkedHashMap<>();
        for(int i=0;i<hits.length();i++){
            JSONObject record=hits.optJSONObject(i);
            String code=field(record,"id"), name=label(record,"name");
            if(!valid(code)||name.isEmpty())continue;
            String title=clean(name),k=key(title);
            if(!required.isEmpty()&&!editions(title).equals(required))continue;
            if(keys.contains(k))exact.putIfAbsent(code,new Book(code,name,clue.score));
            else if(aliases.contains(k)||keys.contains(key(mainTitle(title))))
                translated.putIfAbsent(code,new Book(code,name,clue.score));
            else for(String wanted:keys)if(containsTitle(k,wanted)){
                partial.putIfAbsent(code,new Book(code,name,clue.score));
                break;
            }
        }
        for(Book book:translated.values())exact.putIfAbsent(book.code,book);
        for(Book book:partial.values())exact.putIfAbsent(book.code,book);
        List<Book> books=new ArrayList<>(exact.values());
        return books.subList(0,Math.min(MAX_BOOKS,books.size()));
    }

    /** Use the same ordered chapter list as Downloader. JM can echo the requested chapter as album.id. */
    static Book resolve(Book hit,JSONObject album,boolean fromTitle,Set<String> seen)throws JSONException {
        JSONArray series=album.optJSONArray("series");
        if(series==null&&!album.isNull("series"))return null;
        Set<Integer> sorts=new HashSet<>();
        Set<String> members=new HashSet<>();
        if(series!=null)for(int i=0;i<series.length();i++){
            JSONObject part=series.optJSONObject(i);
            String id=field(part,"id");
            String order=field(part,"sort");
            if(!valid(id)||!members.add(id)||!order.matches("[0-9]{1,9}")||!sorts.add(Integer.parseInt(order)))return null;
        }
        if(!sorts.isEmpty()&&Collections.min(sorts)>1)return null;
        List<ChapterRules.Chapter> catalog=ChapterSelection.catalog(album,hit.code);
        List<String> ids=new ArrayList<>();
        for(ChapterRules.Chapter c:catalog){
            if(!valid(c.id)||seen.contains(c.id))return null;
            ids.add(c.id);
        }
        String identity=field(album,"id");
        if(ids.isEmpty()||!ids.contains(hit.code)||(!identity.equals(hit.code)&&!identity.equals(ids.get(0))))return null;
        String name=label(album,"name");
        if(name.isEmpty())return null;
        Book b=new Book(ids.get(0),name,hit.score);
        b.chapters=ids.size();
        if(!fromTitle&&b.chapters>1&&hit.chapter>=0){
            String ref=hit.chapterId;
            if(ref.isEmpty()&&!hit.code.equals(b.code))ref=hit.code;
            int position=ref.isEmpty()?hit.chapter:ids.indexOf(ref)+1;
            if(position>0&&position<=ids.size()&&(hit.chapter==0||hit.chapter==position)){
                b.chapter=position;
                b.chapterId=ids.get(position-1);
            }
        }
        seen.addAll(ids);
        return b;
    }
}
