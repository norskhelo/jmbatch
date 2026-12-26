package app.jmbatch.android;

import java.util.*;
import java.util.regex.*;
import static app.jmbatch.android.ReadingOrder.*;
import static app.jmbatch.android.ReadingGrammar.*;

/** Separate the author, source title and translated title before matching episodes. */
final class ReadingFields {
    static final Pattern F_B = Pattern.compile("\\[([^\\[\\]]{1,150})\\]");
    static final Pattern F_P = Pattern.compile("\\(([^()]{1,100})\\)");
    static final Pattern F_JP = Pattern.compile("[ぁ-ゖァ-ヺ]");
    static final Pattern F_HAN = Pattern.compile("[一-龥]");
    static final Pattern F_META = Pattern.compile("(?i)汉化|漢化|chinese|中国语|中國語|中[文译訳]|翻[译譯訳]|[机機]翻|重嵌|简体|繁體|^mtl$|^english$|^cn$|汉译|[個个]人[譯译]|[譯译]制", Pattern.CASE_INSENSITIVE);
    static final Pattern F_VERSION = Pattern.compile("^(?:dl(?:版)?|digital|同人[志誌]|全彩|full colou?r|彩色|修正版|高[清画质]+版?|电子(?:版|书)?|[无無]修正?|无码|去码|decensored|uncensored|カラー化|フルカラー|[0-9]+p|原版|ai generated)$");
    static final Pattern F_SRC = Pattern.compile("^(?:c[0-9]{2,3}$|comiket|comitia|comic(?:[ \\d]|$)|コミック|[月周]刊|fanbox|twitter|patreon|例大祭|pixiv|fantia|dlsite|週刊|weekly )");
    static final Pattern F_PART = Pattern.compile("^(?:第?[0-9一二三四五六七八九十]+[卷话回集章季]?|[上下中前后][编篇卷]?|番外.*|外传|特典.*|总集.*|序章|终章|后日谈.*|完结.*|最终.*|side story.*)$");
    static final Pattern F_EXTRA_TAG = Pattern.compile("^(?:[0-9]{1,5}\\s*(?:p|pp|页|頁|ページ)|(?:dlsite|dl|booth|fanbox|fantia|dmm|fanza|digital|電子|电子)版|無修改|无修改|無修正|无修正|chinsese|原版|高清版|[简簡繁]中)$");
    static final Pattern F_SPLIT = Pattern.compile("(?<![0-9.])(?:第\\s*)?((?:[0-9]{1,3}(?:\\.[0-9]{1,3})?|[零〇一二两三四五六七八九十百]{1,5}))\\s*([话章回集节]?)\\s*(?:[\\[(]\\s*((?:前[篇编半]|中[篇编]|后[篇编半]|上[篇编半]|下[篇编半]|上|中|下|前|后))\\s*[\\])]|((?:前[篇编半]|中[篇编]|后[篇编半]|上[篇编半]|下[篇编半]|上|中|下|前|后))(?=$|[\\s:~—\\-（(\\[]))");
    static final Pattern F_EPISODE = Pattern.compile("(?<![0-9.])(?:第\\s*)?((?:[0-9]{1,3}(?:\\.[0-9]{1,3})?|[零〇一二两三四五六七八九十百]{1,5}))\\s*[话章回集节](?:$|(?=[\\s:~—\\-（(\\[]))");
    static final Pattern F_SPAN = Pattern.compile("(?<![0-9.])(?:第\\s*)?(\\d{1,3})\\s*[-~至–—]\\s*(\\d{1,3})(?:\\s*[话章节回集])?\\s*$");
    static final Pattern F_PAREN_NUM = Pattern.compile("(?<!\\d)\\s*[\\[(](?:第\\s*)?([0-9]{1,3})\\s*[话章节回集]?[\\])]\\s*$");
    static final Pattern F_SOURCE_SUFFIX = Pattern.compile("\\s*\\(([^()]{1,90})\\)\\s*$");
    static final Pattern F_SPECIAL = Pattern.compile("番外|特別篇|特别篇|后日谈|短篇集|总集|合订|外传|総集|特典|前传|序章|最終|最终|終章|终章|合集|附录|外伝|extra\\b|side\\s*story", Pattern.CASE_INSENSITIVE);
    static final Pattern F_ISSUE = Pattern.compile("(?:19|20)\\d\\d年\\s*\\d{1,2}月[号號](?:\\s*vol\\.?\\s*\\d+)?$");
    static final Pattern F_TRIAL = Pattern.compile("^(?:試看|试看|試閱|试阅|試し読み|サンプル|sample|preview)$");
    static final Pattern F_EDITION = Pattern.compile("^(?:[中日英韩韓][文語语版]|[无無]修[正改]|[個个]人[嵌译譯]|[机機]翻|[彩黑白]+版|翻譯|抄嵌|扫图|掃圖|高清|流出|翻新|已完结|原档|电子书|[0-9]{1,4}(?:页|頁|p)|(?:dl|dmm|fanbox|booth|fanza|dlsite|digital|pixiv)(?:版)?|繁[体體]|[简簡][体體]|chinese|english|japanese|raw|chinsese|cn|zh|chs|cht|ver\\.?\\s*[0-9.]+)$");
    private static final String EXTRA="【】〔〕〖〗漢譯學會燈記邊鄰處當護變風愛義開頭國與個們驚夢書終職隱雙戀戰為時間貓裏這將來體傳畫後臺";
    private static final String REPLACEMENTS="[][][]汉译学会灯记边邻处当护变风爱义开头国与个们惊梦书终职隐双恋战为时间猫里这将来体传画后台";
    private static final Set<String> UNKNOWN=new HashSet<>(Arrays.asList(
        "未知","不明","不详","佚名","匿名","多作者","无名","作者不详","unknown","汉化","其他","合集","na"));
    private static final Pattern NOTE=Pattern.compile("(?:[漢汉]化組?|[机機]翻|[译譯]制|[翻嵌][译譯]|[汉漢]化|[翻嵌]组|重嵌|[简簡]繁|[掃扫][图圖])");
    private static final Pattern TRAILING=Pattern.compile("\\s*\\([^()]{1,80}\\)\\s*$");
    private static final Pattern WITH_NOTE=Pattern.compile("^(.{2,}?)\\s*第?\\s*([0-9]{1,3})\\s*[话章回]\\s*[-—:~ ]+.+$");
    private static final Pattern AMBIGUOUS=Pattern.compile("(?:\\d[.~/至–—-]|第?\\d+[卷季部])$");
    private static final Pattern STAGE_PUNCT=Pattern.compile("([前中后上下][编篇])[。.!！]+$");
    private static final Pattern UNIT=Pattern.compile("[话章回集节]");
    private static final Pattern TIME=Pattern.compile("^\\s*[天年月日时点]");
    private static final Pattern ENDING=Pattern.compile("(?:[0-9]|[话章节回集])\\s*$");
    private static final Pattern LATIN_NUMBER=Pattern.compile("[0-9]");
    private static final Pattern RANGE_TAG=Pattern.compile("(\\d)\\s*\\[[^\\]\\[]+\\]\\s*$");

    static String norm(String s) {
        String value=translate(nfkc(s).toLowerCase(Locale.ROOT),VARIANTS,STANDARD);
        return space(translate(value,EXTRA,REPLACEMENTS));
    }
    static String key(String s) {return subtitleKey(norm(s));}
    static boolean digits(String s) {
        if(s.isEmpty())return false;
        for(int i=0;i<s.length();i++)if(!Character.isDigit(s.charAt(i)))return false;
        return true;
    }
    static boolean chinese(String s) {
        Matcher m=F_HAN.matcher(s);
        return m.find() && m.find() && !has(F_JP,s);
    }
    static boolean extra(String s) {
        return is(F_EXTRA_TAG,s.trim()) || has(F_META,s) || is(F_VERSION,s) ||
               has(F_SRC,s) || has(F_ISSUE,s) || is(F_TRIAL,s);
    }
    static boolean note(String s) {
        return !is(F_PART,s) && (extra(s) || is(F_EDITION,s) || has(NOTE,s));
    }
    static boolean possible(String s) {return !is(F_PART,s) && !note(s);}
    static String clean(String s,boolean brackets) {
        Matcher m=(brackets?F_B:F_P).matcher(s);
        StringBuffer out=new StringBuffer();
        while(m.find())if(brackets?note(m.group(1)):extra(m.group(1)))m.appendReplacement(out," ");
        String raw=m.appendTail(out).toString();
        return brackets?raw:space(strip(raw," |:-~"));
    }
    static class Side {
        final String root;
        final double number;
        final int part,end;
        final boolean blocked;
        Side(String root,boolean blocked) {this(root,-1,0,0,blocked);}
        Side(String root,double n,int part,int end,boolean blocked) {
            this.root=root;number=n;this.part=part;this.end=end;this.blocked=blocked;
        }
        double[] position() {return new double[]{1,-1,1,number,1,end,part};}
        boolean numbered() {return !blocked && number>=0;}
    }
    static class Record {
        final String author;
        final Side main,alias;
        final boolean conflict;
        Record(String credit,Side a,Side b,boolean alt) {
            String name=key(credit);
            author=length(name)<2 || UNKNOWN.contains(name)?"":name;
            main=a;alias=b;
            conflict=alt && ((a.numbered() && b.numbered() && a.number!=b.number) ||
                    (a.part!=0 && b.part!=0 && a.part!=b.part));
        }
        boolean bilingual() {
            return !conflict && !author.isEmpty() && !main.blocked && !alias.blocked && main.end==0 && alias.end==0 &&
                length(main.root)>=3 && length(alias.root)>=3 && has(F_JP,main.root) && chinese(alias.root) &&
                !has(F_SRC,alias.root) && !has(F_META,alias.root);
        }
    }
    private static boolean valid(String root) {return !root.isEmpty() && !digits(root) && !has(F_SPECIAL,root);}
    private static Side at(String text,Matcher match,int part,int end) {
        String base=strip(text.substring(0,match.start())," ._:—-");
        String label=key(base);
        if(!valid(label) || has(AMBIGUOUS,base))return null;
        String raw=match.group(1);
        if(raw.charAt(0)>127 && !match.group().contains("第") && !has(UNIT,match.group()))return null;
        return new Side(label,number(raw),part,end,false);
    }
    private static String bare(String text) {return strip(TRAILING.matcher(text.trim()).replaceFirst("")," ：:~-—");}
    private static Key parsed(String text) {
        String t=norm(text);
        Parser p=new Parser(t);
        Key k=p.build(t,t,true);
        k.base=key(bare(k.base.substring(credit(k.base).length())));
        Matcher m=full(WITH_NOTE,t);
        if(Arrays.equals(k.position,PLAIN) && m!=null) {
            k.base=key(m.group(1).trim());
            k.position[3]=num(m,2);
        }
        return k;
    }
    private static Side parseSide(String text) {
        text=STAGE_PUNCT.matcher(clean(text,false)).replaceFirst("$1");
        if(text.isEmpty())return new Side("",false);
        if(has(F_SPECIAL,text))return new Side(key(text),true);
        Matcher m=F_SPLIT.matcher(text);
        while(m.find()) {
            String part=either(m,3,4);
            if(m.group(4)!=null && (("前".equals(part)||"后".equals(part)||"中".equals(part)) && m.group(2).isEmpty() ||
                    has(TIME,text.substring(m.end()))))continue;
            int no="上前".indexOf(part.charAt(0))>=0?1:part.charAt(0)=='中'?2:3;
            Side s=at(text,m,no,0);
            if(s!=null)return s;
        }
        m=F_EPISODE.matcher(text);
        while(m.find()) {
            Side s=at(text,m,0,0);
            if(s!=null)return s;
        }
        Matcher tail=find(F_SOURCE_SUFFIX,text);
        if(tail!=null && !digits(tail.group(1)) && !is(F_PART,tail.group(1))) {
            String prefix=text.substring(0,tail.start()).trim();
            if(has(ENDING,prefix) || (length(key(prefix))>=3 && has(F_JP,prefix) &&
                Character.isWhitespace(tail.group().charAt(0)) && !has(LATIN_NUMBER,tail.group(1))))text=prefix;
        }
        String range=RANGE_TAG.matcher(text).replaceFirst("$1");
        m=find(F_SPAN,range);
        if(m!=null && num(m,2)>=num(m,1)) {
            Side s=at(range,m,0,num(m,2));
            if(s!=null)return s;
        }
        if((m=find(F_PAREN_NUM,text))!=null) {
            Side s=at(text,m,0,0);
            if(s!=null)return s;
        }
        Key k=parsed(text);
        String stem=bare(text);
        if(Arrays.equals(k.position,PLAIN) && !stem.equals(text)) {
            Key simple=parsed(stem);
            if(regular(simple.position))k=simple;
        }
        if(!k.branch.isEmpty() || !valid(k.base))return new Side(k.base,true);
        double[] p=k.position;
        if(regular(p) || (episode(p) && p[5]==0 && p[6]>=1 && p[6]<=3))
            return new Side(k.base,p[3],(int)p[6],0,false);
        return new Side(k.base,!Arrays.equals(p,PLAIN));
    }
    private final Map<String,Side> sides=new HashMap<>();
    private final Map<String,Record> records=new HashMap<>();
    Record analyze(String title) {return records.computeIfAbsent(title,this::inspect);}
    private Record record(String credit,String body,String alias) {
        return new Record(credit,sides.computeIfAbsent(body,ReadingFields::parseSide),
            sides.computeIfAbsent(alias,ReadingFields::parseSide),!alias.isEmpty());
    }
    private Record inspect(String title) {
        String text=norm(title);
        Parser p=new Parser(title);
        Matcher m=F_B.matcher(text);
        List<MatchResult> blocks=new ArrayList<>();
        while(m.find())blocks.add(m.toMatchResult());
        if(blocks.isEmpty())return record(p.author,p.text,p.translated);
        String standard=key(p.author),who="";
        MatchResult chosen=null;
        int score=-1;
        for(int i=0;i<blocks.size();i++) {
            MatchResult field=blocks.get(i);
            String s=field.group(1);
            if(!possible(s))continue;
            Matcher pub=find(F_P,s);
            String name=key(pub==null?s:pub.group(1));
            if(name.isEmpty() || UNKNOWN.contains(name))continue;
            int end=i+1<blocks.size()?blocks.get(i+1).start():text.length();
            if(length(key(clean(text.substring(field.end(),end),false)))<2)continue;
            int strength=(pub!=null?2:0)+(name.equals(standard)?1:0);
            if(strength>score) {score=strength;chosen=field;who=name;}
        }
        if(chosen==null)return record(possible(strip(p.author," []"))?p.author:"",p.text,p.translated);
        return record(who,clean(text.substring(chosen.end()),true),F_B.matcher(text.substring(0,chosen.start())).replaceAll(" "));
    }
}
