package app.jmbatch.android;

import java.util.*;
import java.util.regex.*;
import static app.jmbatch.android.ReadingOrder.*;
import static app.jmbatch.android.ReadingGrammar.*;

import static app.jmbatch.android.ReadingFields.*;

/** R8.1 and R8.2. Metadata must not strip volume, branch, or chapter markers.
 * A proposed spelling cannot supply evidence for another proposal. */
final class ReadingTags {
    static final Pattern L_BLOCK = Pattern.compile("(?:\\[([^\\[\\]]{1,120})\\]|\\(([^()]{1,120})\\))$");
    static final Pattern L_FROM_LANGUAGE = Pattern.compile("^\\[([^\\[\\]]{1,32})\\]\\s*(?=\\[[^\\[\\]]+\\]\\s*\\S)");
    static final Pattern L_TRANSLATOR = Pattern.compile(".{0,26}(?:[机機]翻(?:自校|自修|校对|校對|润色|潤色)?|个人翻译|译制组)");
    static final Pattern L_LANG = Pattern.compile("(?:[英日中韩法德西俄葡](?:语|語|文)?(?:译|訳|版)|英文|英语|日文|日本語|中国[语語]|简中|繁中|english|japanese|eng|en|raw|chs|cht|chinese|中文)");
    static final Pattern L_REMASTER = Pattern.compile("(?:リマスタ(?:ード?)?(?:版)?|remaster(?:ed)?(?: edition)?|重[制製]版)$", Pattern.CASE_INSENSITIVE);
    static final Pattern L_EDITION = Pattern.compile("(?:(?:dl|dmm|fanza|fanbox|booth|电子|電子|修正|彩色)版|digital|无修正?|無修正?|无修改|無修改|全彩|カラー化|中国(?:翻译|翻訳)|(?:个人)?汉化|.{1,40}汉化组|.{1,32}个人汉化)");
    static final Pattern L_ISSUE = Pattern.compile("(.{2,80}?)\\s*(?:(?:vol(?:ume)?|no|issue)\\s*[.#:]?\\s*\\d{1,4}|(?:19|20)\\d{2}年\\s*\\d{1,2}月[号號]|第?\\s*\\d{1,4}\\s*[期号號])$");
    static final Pattern L_END_MARK = Pattern.compile("(?:[0-9零〇一二两三四五六七八九十百]+\\s*[话回章节集卷册]|[前后中上下][编篇半卷]|[\\[(][前后上下中](?:编|篇)?[\\])]|[\\[(](?:第\\s*)?\\d{1,3}\\s*[话回章节集卷册]?[\\])]|(?<![0-9])\\d{1,3}(?:\\.\\d{1,4})?~?)\\]?$");
    static final Pattern L_PUNCT = Pattern.compile("[。.!?、]+$");
    static final Pattern L_VOL = Pattern.compile("(?:(?<![a-zA-Z])(?i:vol(?:ume)?)|(?<=[a-z])(?:Vol(?:ume)?|VOL(?:UME)?))\\s*\\.?\\s*(\\d{1,3})$");
    static final Pattern L_ARC = Pattern.compile("(~[^~\\[\\]()]{1,80}?[編编篇]\\s*\\d{1,3})~(?=\\]?$)");
    static final Pattern L_SPACE = Pattern.compile("&(?:nbsp|#160|#xa0);", Pattern.CASE_INSENSITIVE);
    static final Pattern L_INLINE = Pattern.compile("(.{2,180}?)\\s+([0-9]{1,3}(?:\\.[0-9]{1,4})?)(?:\\s+|\\s*[:—]\\s*)(.{2,110})$");
    static final Pattern L_NOT_SUBTITLE = Pattern.compile("^(?:[时時点分秒岁歲才人頁页卷集话回章节冊册季期号號]|[年月日天周](?:$|[刊前后内间間目份年月日历度週間终末号號記之以]|[. /-])|上[篇编卷]|下[篇编卷]|前[编篇]|中[编篇]|后[篇编]|其[一二三]|vol|no\\.|part\\b|ep\\b|sp\\b|ch\\b|chapter\\b|p\\b|pages?\\b|fps\\b|mb\\b|gb\\b|cm\\b|mm\\b|特典|特别|序[篇章]|终[篇章]|番外|整合|外传|后日谈|附录|合集|总集|侧记|side story|bonus|extra|season|special|omake|[+~\\-–/×])|[0-9]|第[一二三四五六七八九十百]+[章回话卷]|[编篇]$");
    static final Pattern L_TOKEN = Pattern.compile("(?<=\\s)\\d{1,3}(?:\\.\\d{1,4})?(?=[\\s:：—])");
    static final Pattern L_DIGITS = Pattern.compile("\\d+(?:\\.\\d+)?");
    static final Pattern L_ATTACHED = Pattern.compile("([^\\d]{3,150})(\\d{1,3}(?:\\.\\d{1,4})?)([^\\d\\s.~-][^\\d]{1,109})$");
    static final Pattern T_TRANSLATION = Pattern.compile("(?:.{0,30}(?:[機机](?:器)?(?:翻[译訳]?|[译訳])|ai翻[译訳])[^()\\[\\]]{0,32}|(?:中文|中国[語语]|简体中文?|繁[体體]中文?|中[译訳])(?:翻[译訳]|[译訳]制|汉化))");
    static final Pattern T_FRONT = Pattern.compile("^\\[([^\\[\\]]{1,65})\\]\\s*(?=\\[[^\\[\\]]{1,90}\\]\\s*\\S)");
    static final Pattern T_GUARD = Pattern.compile("\\d|(?:第?[一二三四五六七八九十百]+[话章卷回部册])|前半|后半|[上下前中后终完][编篇卷]|[篇编集卷部季]$|再录|完结|续作|合本|整合|扉页|幕间|附录|番外|漫画版|外伝|おまけ|特別|^(?:sp|ex|extra|vol(?:ume)?|ep|chapter|season|part|bonus|special|side story|omake)\\b");
    static final Pattern T_CODE = Pattern.compile("(?<=[0-9话章回集])\\s+([a-z]{1,4})[-_]([a-z]{2,9})[._-]?([0-9]{1,5})$");
    static final Pattern T_WRAPPED = Pattern.compile("\\[([^\\[\\]]{3,155})\\]");
    static final Pattern T_ATTRIBUTION = Pattern.compile("(.{3,120}?)\\s+\\(([^()\\[\\]]{2,95})(?:\\)([^()\\[\\]]{0,64}))?");
    static final Pattern T_PREFIX_LANG = Pattern.compile("^\\[(?:中|英|日|汉化|中文|英译)\\]\\s*");
    static final Pattern T_FRONT_NOTE = Pattern.compile("(?:\\([^()]{1,65}\\)|\\[[^\\[\\]]{1,65}\\])");
    static final Pattern T_ROMAN_TAIL = Pattern.compile("(.{3,105})\\s+([ivxl]{1,10})");
    static final Pattern T_ROMAN_GRAMMAR = Pattern.compile("(?:xl|l?x{0,3})(?:ix|iv|v?i{0,3})");
    private static final Pattern ISSUE_TAIL=Pattern.compile("(?:vol(?:ume)?|issue|no)\\s*$|番外|特典|附录|总集|外传|合订|后日谈|第\\d+[话卷章]");
    private static final Pattern WEAK=Pattern.compile("[\\[\\]()]|(?:第|\\bvol\\.?|\\bno\\.?|[卷季~\\-/#])$");
    private static final Pattern NON_BOOK=Pattern.compile("番外|外传|总集|后日谈|特典|附录");
    private static final Pattern OPEN_RANGE=Pattern.compile("\\d\\s*[-~]\\s*$");
    private static final Set<String> RESERVED=new HashSet<>(Arrays.asList(
        "ch chapter ep episode vol volume season ver version part pt extra sp ex bonus book side file".split(" ")));
    private final ReadingFields fields=new ReadingFields();
    private final Map<String,String> prepared=new HashMap<>();

    static int roman(String s) {
        if(s==null || s.isEmpty() || !is(T_ROMAN_GRAMMAR,s))return 0;
        int prev=0,total=0;
        for(int i=s.length()-1;i>=0;i--) {
            char c=s.charAt(i);
            int n=c=='i'?1:c=='v'?5:c=='x'?10:50;
            total+=n>=prev?n:-n;
            prev=n;
        }
        return total;
    }
    private static boolean hasSlot(String s) {
        return has(L_END_MARK,L_PUNCT.matcher(norm(s)).replaceFirst("").trim());
    }
    private static boolean publication(String s) {
        Matcher m=full(L_ISSUE,s);
        if(m==null)return false;
        String imprint=strip(m.group(1)," .:-");
        int letters=0;
        for(int i=0;i<imprint.length();i++)if(Character.isLetter(imprint.charAt(i)))letters++;
        return letters>=2 && !has(ISSUE_TAIL,imprint);
    }
    private String prepare(String title) {return prepared.computeIfAbsent(title,this::normalizeTitle);}
    private String normalizeTitle(String title) {
        String t=trimEnd(L_SPACE.matcher(nfkc(title)).replaceAll(" ")," \t\n\r");
        boolean changed=false;
        Matcher m=find(L_FROM_LANGUAGE,t);
        if(m!=null) {
            String label=norm(m.group(1)), rest=t.substring(m.end());
            String author=new Parser(rest).author;
            if(is(L_LANG,label) || is(L_TRANSLATOR,label) && !author.isEmpty() && fields.analyze(title).author.equals(key(author))) {
                t=rest;changed=true;
            }
        }
        while((m=find(L_BLOCK,t))!=null) {
            String label=norm(either(m,1,2));
            if(is(L_LANG,label) || is(L_REMASTER,label) || publication(label))changed=true;
            else if(!is(L_EDITION,label))break;
            t=trimEnd(t.substring(0,m.start())," \t\n\r");
        }
        m=find(L_REMASTER,t);
        if(m!=null && m.start()>0 && Character.isWhitespace(t.charAt(m.start()-1))) {
            String head=trimEnd(t.substring(0,m.start())," \t\n\r");
            if(has(L_VOL,head)||has(CHAPTER,norm(head))||has(VOLUME,norm(head))) {t=head;changed=true;}
        }
        if(!changed && !has(L_PUNCT,t) && !has(L_ARC,t) && !t.toLowerCase(Locale.ROOT).contains("vol"))return title;
        if((m=find(L_PUNCT,t))!=null) {t=trimEnd(t.substring(0,m.start())," \t\n\r");changed=true;}
        if(!hasSlot(t) || is(L_BLOCK,t))return title;
        if((m=find(L_ARC,t))!=null && !hasSlot(t.substring(0,m.start()).trim())) {
            t=m.replaceFirst("$1");changed=true;
        }
        if((m=find(L_VOL,t))!=null && m.start()>0) {
            String root=trimEnd(t.substring(0,m.start())," \t\n\r");
            if(!root.isEmpty() && !root.endsWith("[") && !root.endsWith("(") && !has(OPEN_RANGE,root)) {
                String result=root+" Vol."+m.group(1);
                if(!result.equalsIgnoreCase(t)) {t=result;changed=true;}
            }
        }
        return changed?t:title;
    }
    private static class Proposal {
        final String series,form,reason;
        final double n;
        Proposal(String series,String form,String reason,double n) {
            this.series=series;this.form=form;this.reason=reason;this.n=n;
        }
    }
    private static boolean oneNumber(String t,String n) {
        Matcher m=L_DIGITS.matcher(t);
        return m.find() && n.equals(m.group()) && !m.find();
    }
    private static Proposal subtitle(String title) {
        Parser p=new Parser(title);
        String body=p.text,alias=p.translated;
        Matcher m=full(L_INLINE,body);
        if(m==null && !alias.isEmpty() && !p.author.isEmpty())m=full(L_ATTACHED,body);
        if(m==null || !Arrays.equals(parseBase(title).position,PLAIN))return null;
        String root=m.group(1),raw=m.group(2),note=strip(norm(m.group(3))," :-—~");
        if(!alias.isEmpty() && !(oneNumber(alias,raw) && oneNumber(body,raw)))return null;
        if(length(subtitleKey(root))<2 || length(note)<2 || !Character.isLetter(note.codePointAt(0))
           || has(L_NOT_SUBTITLE,note) || has(WEAK,root) || has(NON_BOOK,norm(root)))return null;
        String normalized=nfkc(title);
        Matcher token=(alias.isEmpty()?L_TOKEN:L_DIGITS).matcher(normalized);
        int hits=0,start=0,end=0;
        while(token.find())if(token.group().equals(raw)) {hits++;start=token.start();end=token.end();}
        if(hits!=(alias.isEmpty()?1:2))return null;
        String form=normalized.substring(0,start)+"第"+raw+"话:"+left(normalized.substring(end)," —:");
        Key k=parseBase(form);
        double n=Double.parseDouble(raw);
        if(!k.base.equals(p.author+root) || !k.branch.isEmpty() || !Arrays.equals(k.position,new double[]{1,-1,1,n,1,0,0}))return null;
        return new Proposal(k.base,form,"subtitle",n);
    }
    private Map<String,String> subtitles(Collection<String> titles) {
        Map<String,String> forms=forms(titles);
        Map<String,Proposal> proposals=new HashMap<>();
        Map<String,Set<Double>> proof=new HashMap<>();
        for(String t:forms.keySet()) {
            String cleaned=prepare(t);
            forms.put(t,cleaned);
            Proposal p=subtitle(cleaned);
            if(p!=null) {
                proposals.put(t,p);
                proof.computeIfAbsent(p.series,k->new HashSet<>());
            }
        }
        if(proposals.isEmpty())return forms;
        for(String t:forms.values()) {
            Key k=parseBase(t);
            if(proof.containsKey(k.base) && episode(k.position) && k.position[3]>=0 && k.position[3]<1000 &&
               k.position[5]==0 && k.branch.isEmpty() && !fields.analyze(t).conflict)proof.get(k.base).add(k.position[3]);
        }
        for(String t:proposals.keySet()) {
            Proposal p=proposals.get(t);
            Set<Double> peers=proof.get(p.series);
            if(peers.size()>=2 || !credit(p.series).isEmpty() && p.n==(int)p.n && peers.contains(p.n+0.5))forms.put(t,p.form);
        }
        return forms;
    }
    private Proposal ordinary(String form,String reason,int min) {
        ReadingFields.Record f=fields.analyze(form);
        Side s=f.main;
        if(f.author.isEmpty() || f.conflict || !s.numbered() || s.end!=0 || s.part!=0 ||
           s.number<=0 || s.number>=1000 || length(s.root)<min || digits(s.root))return null;
        String credit=new Parser(form).author;
        if(credit.isEmpty() || !key(credit).equals(f.author))return null;
        Key k=parseBase(form);
        double[] pos=k.position;
        if(!episode(pos) || pos[5]!=0 || pos[6]!=0 || !k.branch.isEmpty() || pos[3]>=0 && pos[3]!=s.number)return null;
        return new Proposal(pair(f.author,s.root),form,reason,s.number);
    }
    private static int metadata(String s) {
        if(is(F_PART,s) || has(F_SPECIAL,s))return 0;
        if(is(T_TRANSLATION,s))return 2;
        return is(L_LANG,s) || is(L_EDITION,s) || note(s)?1:0;
    }
    private String[] tags(String title) {
        String t=translate(nfkc(title),"【】〔〕〖〗","[][][]").trim();
        boolean changed=false;
        Matcher m=find(T_FRONT,t);
        if(m!=null && metadata(norm(m.group(1)))==2) {
            String after=t.substring(m.end()),author=new Parser(after).author;
            if(!author.isEmpty() && key(author).equals(fields.analyze(t).author) && possible(norm(signer(author)))) {
                changed=true;t=after;
            }
        }
        String body=t,source=null;
        boolean trailing=false,translated=false;
        while((m=find(L_BLOCK,body))!=null) {
            int kind=metadata(norm(either(m,1,2)));
            if(kind==0)break;
            trailing=true;
            translated|=kind==2;
            body=trimEnd(body.substring(0,m.start())," \t\n\r");
        }
        if(changed || translated) {
            if(hasSlot(body) && !new Parser(body).author.isEmpty()) {
                if(translated && m==null){changed=true;t=body;}
            } else changed=false;
        }
        if(trailing && m!=null && m.group(1)!=null) {
            String name=norm(m.group(1)), head=trimEnd(body.substring(0,m.start())," \t\n\r");
            if(length(key(name))>=2 && !has(T_GUARD,name) && !has(F_SPECIAL,name) && !is(F_PART,name)
                && !has(L_BLOCK,head) && hasSlot(head))source=head;
        }
        return new String[]{changed?t:title,source};
    }
    private Proposal edition(String header,String body) {
        Matcher m=full(T_WRAPPED,body);
        if(m!=null)body=m.group(1).trim();
        boolean front=has(T_PREFIX_LANG,norm(body));
        if(front)body=T_PREFIX_LANG.matcher(body).replaceFirst("");
        Matcher suffix=full(T_ATTRIBUTION,body);
        if(suffix!=null) {
            String info=norm(suffix.group(2)+" "+group(suffix,3));
            if(has(T_GUARD,info) || is(F_PART,info) || has(F_SPECIAL,info))return null;
            body=trimEnd(suffix.group(1)," ");
        }
        String reason;
        m=full(T_ROMAN_TAIL,body);
        if(m!=null && roman(m.group(2))>0 && !front) {
            body=m.group(1)+" 第"+roman(m.group(2))+"话";
            reason="roman";
        } else if(front && suffix!=null && "".equals(suffix.group(3)))reason="leading_tag";
        else if(!front && suffix!=null && !"".equals(suffix.group(3)))reason="trailing_source";
        else return null;
        return ordinary(header+body,reason,4);
    }
    private Proposal propose(String t,String source) {
        String prepared=prepare(t);
        if(source!=null) {
            Proposal q=ordinary(prepare(source),"work_tag",2);
            if(q!=null && !fields.analyze(t).conflict)return q;
        }
        Parser p=new Parser(prepared);
        if(p.author.isEmpty() || !p.fragment.isEmpty() || has(F_SPECIAL,norm(p.text)))return null;
        String author=signer(p.author);
        if(length(key(author))<2 || !fields.analyze(prepared).author.equals(key(author)))return null;
        String head=header(p);
        if(p.translated.isEmpty() || is(T_FRONT_NOTE,p.translated)) {
            Proposal q=edition(head,p.text);
            if(q!=null)return q;
        }
        if(!p.translated.isEmpty())return null;
        if(p.text.startsWith(author+" ")) {
            Proposal q=ordinary(head+p.text.substring(author.length()).trim(),"repeat_author",3);
            if(q!=null)return q;
        }
        Matcher m=find(T_CODE,p.text);
        if(m!=null && !RESERVED.contains(m.group(1)) && !RESERVED.contains(m.group(2))) {
            Proposal q=ordinary(head+trimEnd(p.text.substring(0,m.start())," "),"repeat_code",2);
            if(q!=null && q.n==num(m,3))return q;
        }
        return null;
    }
    private Map<String,String> editions(Collection<String> titles) {
        Map<String,String> forms=forms(titles);
        Map<String,List<String>> pending=new HashMap<>();
        Map<String,Proposal> proposals=new HashMap<>();
        Map<String,Set<Double>> proof=new HashMap<>();
        for(String t:forms.keySet()) {
            String[] tagged=tags(t);
            forms.put(t,tagged[0]);
            Proposal p=propose(tagged[0],tagged[1]);
            if(p==null)continue;
            proposals.put(t,p);
            pending.computeIfAbsent(pair(p.series,p.reason),x->new ArrayList<>()).add(t);
            proof.computeIfAbsent(p.series,x->new HashSet<>());
        }
        if(pending.isEmpty())return forms;
        for(String t:forms.keySet())if(!proposals.containsKey(t)) {
            Proposal p=ordinary(prepare(forms.get(t)),"",2);
            if(p!=null && proof.containsKey(p.series))proof.get(p.series).add(p.n);
        }
        for(List<String> group:pending.values()) {
            Proposal first=proposals.get(group.get(0));
            Set<Double> peers=proof.get(first.series);
            if(peers.isEmpty())continue;
            Set<Double> numbers=new HashSet<>();
            for(String t:group)numbers.add(proposals.get(t).n);
            String reason=first.reason;
            double min=Collections.min(peers),max=Collections.max(peers);
            if(reason.equals("roman") && (numbers.size()<2 || peers.size()<3))continue;
            if(reason.equals("repeat_author") && (!Collections.disjoint(numbers,peers) ||
               Collections.max(numbers)+1!=min && max+1!=Collections.min(numbers)))continue;
            for(String t:group) {
                Proposal p=proposals.get(t);
                boolean adjacent=peers.contains(p.n-1)||peers.contains(p.n+1);
                if(reason.equals("trailing_source") || reason.equals("leading_tag")) {
                    if(peers.size()<3 || !(min<p.n && p.n<max) ||
                       !adjacent && !peers.contains(p.n-2) && !peers.contains(p.n+2))continue;
                }
                if(reason.equals("repeat_code") && !adjacent)continue;
                if(reason.equals("work_tag") && !adjacent && peers.size()-(peers.contains(p.n)?1:0)<2)continue;
                forms.put(t,p.form);
            }
        }
        return forms;
    }
    Map<String,Key> rank(Collection<String> titles,Collection<String> members) {
        Map<String,String> variants=editions(titles);
        Collection<String> scope=mapScope(variants,members);
        Map<String,String> forms=subtitles(variants.values());
        Map<String,Key> result=ReadingLinks.rank(fields,forms.values(),mapScope(forms,scope));
        return restore(variants,restore(forms,result));
    }
}
