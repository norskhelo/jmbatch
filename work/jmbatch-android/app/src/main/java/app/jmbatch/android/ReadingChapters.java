package app.jmbatch.android;

import java.util.*;
import java.util.regex.*;
import static app.jmbatch.android.ReadingOrder.*;
import static app.jmbatch.android.ReadingGrammar.*;

import static app.jmbatch.android.ReadingFields.norm;
import static app.jmbatch.android.ReadingTags.*;

/** R8.3. Require independent numbered peers before treating subtitles as episodes. */
final class ReadingChapters {
    static final Pattern C_BOOK = Pattern.compile("^(.*?)\\s*(?:\\[(?:单|單|单行本?|單行本?|単行本|单本|單本|单话|單话)\\]\\s*)?\\[(?:(?:vol(?:ume)?|卷)\\.?\\s*(\\d{1,3})|第?(\\d{1,3})卷)\\]\\s*(.+)$");
    static final Pattern C_GENERIC = Pattern.compile("(?:单|單|单行本?|單行本?|単行本|单本|單本|单话|單话|[中英日]|chinese|pixiv|digital|dl版|(?:vol(?:ume)?|ep|ch|no|第)[. ]*\\d{1,4}(?:卷|话)?|全\\d+卷)");
    static final Pattern C_WEAK = Pattern.compile("(?:vol(?:ume)?|chapter|ep(?:isode)?|ch|no|part|分话|单行本|單行本)\\.?");
    static final Pattern C_TRADE = Pattern.compile("(?:\\((?:コミティア|comitia|コミケ|コミックマーケット|comicmarket|c|例大祭)\\s*\\d{1,3}\\)\\s*)+");
    static final Pattern C_SIGNED_NOTE = Pattern.compile("(?:(?:.{0,30}?(?:个人|自用|自制|汉化组)?(?:渣翻|机翻|机译|翻译|汉化)(?:[/、-](?:渣翻|机翻))?)|中文|个人翻译)");
    static final Pattern C_BRACKET = Pattern.compile("^\\[([^\\[\\]]{1,55})\\]\\s*(?=\\S)");
    static final Pattern C_SEASON = Pattern.compile("(.{2,95}?)\\s+s(?:eason)?\\s*(\\d{1,3})\\s*[.]\\s*(\\d{1,3})\\s*(?:\\[(?:中文翻[译譯]|中[国國]翻[译譯]|chinese)\\]\\s*)?(?:[無无][码碼])?");
    static final Pattern C_EP_HEAD = Pattern.compile("^(?:ep(?:isode)?|ch(?:apter)?|#)\\s*[.#]?\\s*(\\d{1,4})(?:\\s+|\\s*[:\\-—]\\s*)(.+)$");
    static final Pattern C_EP_PART = Pattern.compile("(.{2,95}?)[ :—\\-~]*(?:\\(?([上中下])(?:集|篇|编|部)\\)?)$");
    static final Pattern C_PART_NOTE = Pattern.compile("(.{2,120}?)\\s*(前篇|后篇|前编|后编|上篇|下篇|上编|下编|中篇|中编)\\s*\\(([^()\\[\\]]{2,70})\\)");
    static final Pattern C_PUNCT_PART = Pattern.compile("(.{2,85}?[!?。])([上中下])");
    static final Pattern C_BAD_NOTE = Pattern.compile("\\d|第?[一二三四五六七八九十百]+[话季部章回卷集册]|番外|特典|合订|附录|外传|插图|序章|后日谈|[篇编季卷话章部]$|side story|bonus|extra|special|omake");
    static final Pattern C_BILINGUAL = Pattern.compile("(.{2,116}?)\\s+(?:(?:ep(?:isode)?|ch(?:apter)?)\\s*[.#]?\\s*)?(\\d{1,3})\\s+(?:[|—\\-]\\s*)?([\\u3400-\\u9fff][^()\\[\\]\\d]{1,52}?)\\s*(?:第\\s*)?([0-9]{1,3}|[一二两三四五六七八九十百零〇]{1,6})\\s*(话|章节?|回|集)?$");
    static final Pattern C_BARE_END = Pattern.compile("(.{2,112}?)\\s+(\\d{1,3})\\s+(?:個人|个人)?(?:機翻|机翻|渣翻)(?:[/\\-、](?:機翻|机翻|渣翻))?");
    static final Pattern C_SIGN_END = Pattern.compile("(.{2,70}?)(\\d{1,3})\\s*([^\\[\\]\\d]{1,28}(?:個人|个人)[漢汉]化)\\s*\\[([^\\[\\]]{3,90})\\]");
    static final Pattern C_ISSUE = Pattern.compile("\\s*\\((?:comic|コミック|weekly|雑誌|月刊|週刊)[^()]{0,80}\\)\\s*$");
    static final Pattern C_COUNTER = Pattern.compile("(.{2,110}?)[~: ]*(?:第\\s*)?([0-9]{1,3}|[一二两三四五六七八九十百零〇]{1,6})\\s*(幕|時限目|时限目|歩|步|[枚場场夜乳話话]目)(?:[、: ~—-].{0,110})?");
    static final Pattern C_MATCH = Pattern.compile("(.{3,95}?)\\s*[-—]\\s*(match|round|game)\\s*[.#]?\\s*(\\d{1,3})\\s*[-—:]\\s*[^\\]\\[\\n]{2,120}");
    static final Pattern C_ROMAN = Pattern.compile("(.{3,70}?)(?<![a-z])([ivxl]{1,9})\\s*[:—]\\s*([^()\\[\\]]{2,100}?)(?:\\(([上中下])\\))?");
    static final Pattern C_NAMED = Pattern.compile("(.{2,98}?)\\s*[:~ ]\\s*第([0-9]{1,3}|[一二两三四五六七八九十百零〇]{1,6})(章|话|回)\\s+[^0-9()\\[\\]]{2,58}");
    static final Pattern C_SPAN = Pattern.compile("(.{2,95}?)\\s+(\\d{1,3})[-~—](\\d{1,3})\\s*\\(([上中下])\\)");
    static final Pattern C_ARC = Pattern.compile("\\(([^()\\[\\]]{2,62}[篇编])\\)\\s*(\\d{1,3})、[^\\d\\[\\]]{1,60}");
    static final Pattern C_PLATFORM = Pattern.compile("^\\[(?:pixiv|fanbox|patreon|booth)\\]\\s*(?:\\[(?:honeyselect2?|koikatsu|blender|mmd|daz3d)\\]\\s*)?(?=\\[)");
    static final Pattern C_COLLECTION = Pattern.compile("(?:总集[篇编]?|合集|合订本|合订版|合本版?)\\s*\\d{0,3}");
    static final Pattern C_CONTENTS = Pattern.compile("\\s*[\\(\\[]?\\s*(?:第\\s*)?[0-9]{1,3}(?:\\.\\d+)?\\s*(?:[-~—–至]\\s*\\d{1,3}(?:\\.\\d+)?(?:\\s*\\+\\s*\\d{1,3}(?:\\.\\d+)?)?\\s*[话章集卷册]?|[话章集卷册])\\s*[\\)\\]]?\\s*$");
    static final String SEPARATORS=" .:·-—~_";
    private static final Pattern FAN=Pattern.compile("渣翻|/|個人機翻|个人机翻");
    private static final Pattern LETTER=Pattern.compile("[a-zぁ-ヿ]"),KANA=Pattern.compile("[ぁ-ヿ]");
    private static final Pattern DIGITS=Pattern.compile("\\d+"),BRACKETS=Pattern.compile("[\\[\\]]");
    private static final Pattern SPLITTER=Pattern.compile("\\s*[|︱]\\s*");
    static boolean good(String stem) {
        return length(subtitleKey(stem))>=2 && !ReadingFields.digits(stem) && !is(C_WEAK,stem) && !is(C_GENERIC,stem);
    }
    private static boolean unsafe(String base) {
        String author=credit(base),main=base.substring(author.length()).trim();
        return subtitleKey(main).isEmpty() || !author.isEmpty() && (is(C_GENERIC,signer(author)) || is(C_WEAK,main));
    }
    private static String volumeForm(String t) {
        Matcher m=full(C_BOOK,t);
        if(m==null)return null;
        String first=m.group(1).trim();
        int vol=Integer.parseInt(either(m,2,3));
        if(has(BRACKETS,first) || vol==0 || !m.group(4).startsWith("["))return null;
        Parser p=new Parser(m.group(4));
        if(p.author.isEmpty() || !p.fragment.isEmpty() || !p.translated.isEmpty() || is(C_GENERIC,signer(p.author)))return null;
        String body=p.text;
        for(String sep:new String[]{"|","—","︱"}) {
            int i=body.lastIndexOf(sep);
            if(i>=0 && !first.isEmpty() && subtitleKey(body.substring(i+1)).equals(subtitleKey(first))) {
                body=body.substring(0,i).trim();break;
            }
        }
        if(!good(body) || has(BRACKETS,body) || has(KIND,body))return null;
        if((m=find(VOLUME,body))!=null) {
            if(number(either(m,1,2))!=vol)return null;
            body=body.substring(0,m.start()).trim();
        } else if(has(CHAPTER,body))return null;
        return good(body)?p.author+body+" 第"+vol+"卷":null;
    }
    static String initial(String title) {
        String t=plain(title);
        if(t.contains("[")) {
            String form=volumeForm(t);
            if(form!=null)return form;
        }
        Matcher m=find(C_PLATFORM,t);
        if(m!=null) {
            String work=t.substring(m.end());
            Parser p=new Parser(work);
            if(!p.author.isEmpty() && !is(C_GENERIC,signer(p.author)) && is(C_ARC,p.text))return work;
        }
        String front=t;
        Matcher note=find(C_BRACKET,front);
        if(note!=null && is(C_SIGNED_NOTE,norm(note.group(1))))front=front.substring(note.end());
        Matcher trade=C_TRADE.matcher(front);
        boolean event=trade.lookingAt();
        if(event)front=front.substring(trade.end());
        if(!front.equals(t) && has(CREDIT,front)) {
            Parser p=new Parser(front);
            if(!p.author.isEmpty() && !is(C_GENERIC,signer(p.author)) && good(p.text) &&
                (event || note!=null && has(FAN,note.group(1))))return front;
        }
        return title;
    }
    private static final class Claim {
        final String form,category,root,unit;
        final int slot;
        Claim(String form,String category,String root,int slot,String unit) {
            this.form=form;this.category=category;this.root=root;this.slot=slot;this.unit=unit;
        }
    }
    private static Claim chapterForm(String head,String stem,int n,String kind,String unit,String part) {
        stem=strip(stem,SEPARATORS);
        if(n<1 || n>999 || !good(stem) || has(KIND,stem))return null;
        String form=head+stem+" 第"+n+"话"+(part.isEmpty()?"":" "+part);
        Key k=parseBase(form);
        if(unsafe(k.base)||k.position[3]!=n||!episode(k.position))return null;
        return new Claim(form,kind,k.base,n,unit);
    }
    private static Claim printedPart(String head,Matcher m,String proof) {
        if(!good(m.group(1)))return null;
        String form=head+trimEnd(m.group(1)," ")+" "+m.group(2);
        Key k=parseBase(form);
        int part=(int)k.position[6];
        return part>=1 && part<=3?new Claim(form,"part",k.base,part,proof):null;
    }
    private static Claim propose(String t) {
        Parser p=new Parser(t);
        if(p.author.isEmpty() || !p.fragment.isEmpty() || is(C_GENERIC,signer(p.author)))return null;
        String head=header(p),s=p.text;
        Matcher m;
        if((m=full(C_EP_HEAD,s))!=null) {
            String story=m.group(2).trim();
            Matcher part=full(C_EP_PART,story);
            if(part!=null)story=strip(part.group(1),SEPARATORS);
            if(!good(story) || length(subtitleKey(story))<3)return null;
            return chapterForm(head,story,num(m,1),"story","",part==null?"":part.group(2));
        }
        if((m=full(C_SEASON,s))!=null && good(m.group(1)) && num(m,2)>0 && num(m,3)>0)
            return new Claim(head+m.group(1)+" 第"+m.group(2)+"卷 第"+m.group(3)+"话","season",head+m.group(1),num(m,3),"");
        if((m=full(C_PART_NOTE,s))!=null && !has(C_BAD_NOTE,m.group(3)) && !has(T_GUARD,norm(m.group(3))))
            return printedPart(head,m,m.group(3));
        if((m=full(C_PUNCT_PART,s))!=null)return printedPart(head,m,"");
        if((m=full(C_BARE_END,s))!=null)return chapterForm(head,m.group(1),num(m,2),"translator_tail","","");
        if((m=full(C_SIGN_END,s))!=null)return chapterForm(head,m.group(1),num(m,2),"signed_alias",m.group(4),"");
        if((m=full(C_BILINGUAL,s))!=null) {
            if(!has(LETTER,m.group(1)) || has(C_BAD_NOTE,m.group(3).trim()))return null;
            int first=num(m,2);
            if(first!=number(m.group(4)) || m.group(5)==null && !has(KANA,m.group(1)))return null;
            Matcher ns=DIGITS.matcher(p.translated);
            while(ns.find())if(Double.parseDouble(ns.group())!=first)return null;
            return chapterForm(head,m.group(1),first,"bilingual",m.group(3).trim(),"");
        }
        s=C_ISSUE.matcher(s).replaceFirst("");
        if(s.endsWith("[機翻]")||s.endsWith("[机翻]"))s=trimEnd(s.substring(0,s.length()-4)," ");
        if((m=full(C_COUNTER,s))!=null) {
            String unit=m.group(3).replace('歩','步').replace('时','時');
            if(has(C_BAD_NOTE,s.substring(m.end(3))))return null;
            return chapterForm(head,m.group(1)+" "+unit,(int)number(m.group(2)),"counter",unit,"");
        }
        if((m=full(C_MATCH,s))!=null)
            return chapterForm(head,trimEnd(m.group(1),SEPARATORS)+" "+m.group(2),num(m,3),"match",m.group(2),"");
        if((m=full(C_ROMAN,s))!=null)
            return chapterForm(head,m.group(1),roman(m.group(2)),"roman_subtitle","",group(m,4));
        if((m=full(C_NAMED,s))!=null && !has(C_BAD_NOTE,s.substring(m.end(3))))
            return chapterForm(head,m.group(1),(int)number(m.group(2)),"numbered_subtitle","","");
        if((m=full(C_SPAN,s))!=null && num(m,2)<=num(m,3) && good(m.group(1))) {
            String form=head+m.group(1)+" "+m.group(2)+"-"+m.group(3)+"话";
            return new Claim(form,"span",parseBase(form).base,num(m,2),m.group(4));
        }
        if((m=full(C_ARC,s))!=null)return chapterForm(head,m.group(1),num(m,2),"arc","","");
        return null;
    }
    private static Set<String> compilationNames(String title) {
        Parser p=new Parser(title);
        Set<String> names=new HashSet<>();
        if(p.author.isEmpty())return names;
        for(String chunk:SPLITTER.split(p.text)) {
            int start=0;
            Matcher m=C_COLLECTION.matcher(chunk);
            while(m.find()) {
                String stem=strip(chunk.substring(start,m.start()),SEPARATORS+"♥♡[]()");
                start=m.end();
                stem=strip(C_CONTENTS.matcher(stem).replaceFirst(""),SEPARATORS);
                if(good(stem))names.add(pair(p.author,seriesTitle(stem)));
            }
        }
        return names;
    }
    private static boolean supported(String t,String base,List<String> peers) {
        String author=credit(base);
        Set<String> names=compilationNames(t);
        if(author.isEmpty() || names.isEmpty())return false;
        if(names.contains(pair(author,seriesTitle(base))))return true;
        for(String other:peers)if(!t.equals(other) && parseBase(other).base.equals(base) &&
                !Collections.disjoint(names,compilationNames(other)))return true;
        return false;
    }
    private static boolean adjacent(Map<String,Claim> group,String category,int slot) {
        for(Claim c:group.values())if(c.category.equals(category) && c.slot==slot)return true;
        return false;
    }
    private static Map<String,String> resolve(Collection<String> titles,Map<String,Integer> spans) {
        Map<String,String> forms=forms(titles);
        Map<String,Map<String,Claim>> claims=new HashMap<>();
        Map<String,Set<Double>> chapters=new HashMap<>(),parts=new HashMap<>();
        for(String t:forms.keySet()) {
            String form=initial(t);
            forms.put(t,form);
            Claim c=propose(form);
            if(c!=null) {
                claims.computeIfAbsent(c.root,x->new HashMap<>()).put(t,c);
                continue;
            }
            Key k=parseBase(form);
            double[] p=k.position;
            if(p[0]==1 && p[1]<0 && p[4]==1 && p[5]==0) {
                if(p[6]>=1 && p[6]<=3 && p[3]<0)parts.computeIfAbsent(k.base,x->new HashSet<>()).add(p[6]);
                if(p[3]>0 && p[6]==0)chapters.computeIfAbsent(k.base,x->new HashSet<>()).add(p[3]);
            }
        }
        for(String root:claims.keySet()) {
            Map<String,Claim> group=claims.get(root);
            Map<String,Set<Integer>> slots=new HashMap<>();
            Set<String> aliases=new HashSet<>();
            for(Claim c:group.values()) {
                slots.computeIfAbsent(pair(c.category,c.unit),x->new HashSet<>()).add(c.slot);
                if(c.category.equals("bilingual"))aliases.add(c.unit);
            }
            Set<Double> plain=chapters.getOrDefault(root,Collections.emptySet()),segments=parts.getOrDefault(root,Collections.emptySet());
            for(Map.Entry<String,Claim> entry:group.entrySet()) {
                Claim c=entry.getValue();
                Set<Integer> numbers=slots.get(pair(c.category,c.unit));
                boolean ok=numbers.size()>=2;
                boolean regular=plain.size()>(plain.contains((double)c.slot)?1:0);
                switch(c.category) {
                    case "part": ok=(numbers.contains(1)||segments.contains(1.0))&&(numbers.contains(3)||segments.contains(3.0));break;
                    case "season": ok=true;break;
                    case "bilingual": ok=(ok||regular)&&aliases.size()==1;break;
                    case "translator_tail": ok|=regular;break;
                    case "numbered_subtitle": ok|=regular||adjacent(group,"span",c.slot+1);break;
                    case "span": ok=adjacent(group,"numbered_subtitle",c.slot-1);break;
                }
                if(ok) {
                    forms.put(entry.getKey(),c.form);
                    if(c.category.equals("span"))spans.put(entry.getKey(),PARTS.get(c.unit));
                }
            }
        }
        return forms;
    }
    static Map<String,Key> rank(Collection<String> titles,Collection<String> members) {
        Map<String,Integer> spans=new HashMap<>();
        Map<String,String> forms=resolve(titles,spans);
        Map<String,Key> ranked=new ReadingTags().rank(forms.values(),mapScope(forms,members));
        Map<String,List<String>> peers=new HashMap<>(),kept=new HashMap<>();
        Set<String> removed=new HashSet<>();
        for(String x:ranked.keySet()) {
            Key k=ranked.get(x);
            if(k.series!=null)peers.computeIfAbsent(k.base,v->new ArrayList<>()).add(x);
        }
        Map<String,Key> result=restore(forms,ranked);
        for(String t:forms.keySet()) {
            Key k=result.get(t);
            if(k.series==null || k.base.isEmpty())continue;
            String x=forms.get(t);
            boolean reject=unsafe(k.base);
            if(!reject && k.position[0]==6) {
                String a=seriesTitle(parseBase(x).base),b=seriesTitle(k.base);
                reject=!a.isEmpty() && !b.isEmpty() && !a.equals(b) && (a.contains(b)||b.contains(a)) &&
                    !supported(x,k.base,peers.get(k.base));
            }
            if(reject) {
                result.put(t,single(t));
                removed.add(k.base);
                continue;
            }
            kept.computeIfAbsent(k.base,v->new ArrayList<>()).add(t);
            if(spans.containsKey(t) && k.position[5]!=0 && k.position[6]==0)k.position[6]=spans.get(t);
        }
        for(String base:removed) {
            List<String> list=kept.get(base);
            if(list!=null && list.size()==1)result.put(list.get(0),single(list.get(0)));
        }
        return result;
    }
    private ReadingChapters() {}
}
