package app.jmbatch.android;

import java.util.*;
import java.util.regex.*;
import static app.jmbatch.android.ReadingOrder.*;
import static app.jmbatch.android.ReadingGrammar.*;

import static app.jmbatch.android.ReadingChapters.*;
import static app.jmbatch.android.ReadingTags.roman;

/** R8.4: catalog boundaries, verified volume/chapter patterns and fractional chapters.
 * A new instance is used for each visible list, so groups cannot leak across folders. */
final class ReadingR84 {
    static final Pattern R_PUBLISHED = Pattern.compile("([^《》]{2,72}?)\\s*(?:—{1,2}|-{2,3}|:)\\s*(?:第?\\s*\\d{1,5}\\s*[号號期]?\\s*)?《([^《》]{2,125})》([^《》]*)");
    static final Pattern R_SCODE = Pattern.compile("\\[s(\\d{2,5})\\]\\s*(.{2,140})");
    static final Pattern R_CATALOG = Pattern.compile("(?:【([^】]{2,25})】|\\[([^\\]]{2,25})\\])\\s*n(\\d{3,5})\\s+[-—:]\\s+(.+)");
    static final Pattern R_PARTIAL = Pattern.compile("(.{2,110}?)\\s*(?:第\\s*)?(?<!\\d)(\\d{1,3})(?:[话卷集回章])?\\s*([ivxl]{1,8})?");
    static final Pattern R_CJK = Pattern.compile("[\\u3400-\\u9fffぁ-ヿ]");
    static final Pattern R_CHAP = Pattern.compile("(.{2,110}?)\\s+(?:#|第\\s*|(?:ch(?:apter)?|ep)\\.?\\s*)?(\\d{1,3}(?:\\.\\d{1,4})?)(?:[章回话])?");
    static final Pattern R_ATTR = Pattern.compile("\\s+\\(([^()\\[\\]]{2,46})\\)$");
    static final Pattern R_NOISE = Pattern.compile("(?:[\\d.]+|vol\\.?|no\\.?|(?:ep|ch)(?:apter|isode)?|part|ver(?:sion)?\\.?|chapter|series|作品|作者|画集|同人志|作品集|短篇|漫画|系列|第|合集|总集[编篇]?|独立短篇|未命名|无题|無題|unknown|untitled)");
    static final Pattern R_BAD_ATTR = Pattern.compile("[0-9]|[卷册回编篇话部集季章]|特典|番外|特別|特别|序章|后日谈|外传|限定|附录|总集|extra|bonus|omake|after|epilogue|prologue|side.story");
    static final Pattern R_ISSUE_CODE = Pattern.compile("\\s+\\[[a-z]{2,6}-\\d{1,4}-[a-z]{0,3}\\d{2,7}\\]\\s*$");
    static final Pattern R_AI = Pattern.compile("\\s*\\[ai\\s+(?:translate|translated|translation)\\]$");
    static final Pattern R_NUMBERED = Pattern.compile("(.{3,90}?)\\s+第\\s*((?:\\d{1,3}|[一二两三四五六七八九十百零〇]{1,6}))\\s*(?:最终|最終)?(?:话|章|回)(?:[ :、—-]+[^\\]\\[\\n]{1,80})?");
    static final Pattern R_FINAL = Pattern.compile("第\\s*(?:\\d{1,3}|[一二两三四五六七八九十百零〇]{1,6})\\s*(?:最终|最終)(?:话|章|回)");
    static final Pattern R_DOUBLE = Pattern.compile("(.{3,100}?)\\s+(\\d{1,2})\\s+第\\s*(\\d{1,4})\\s*(?:章|话|回)");
    static final Pattern R_COMPLETE = Pattern.compile("(.{3,100}?)\\s+(\\d{1,2})\\s*(?:完|完结|全卷完)");
    static final Pattern R_COUNTER = Pattern.compile("(.{3,130}?)\\s*(第\\s*)?((?:\\d{1,3}|[一二两三四五六七八九十百零〇]{1,6}))\\s*(射|轮目|輪目|夜|限目|時目|時限|时限|戦目|战目|曲目|日目|局目|節目|ラウンド)(?:\\s*[「『][^」』]{1,65}[」』]|[: 、—-].{1,65})?");
    static final Pattern R_ROMAN = Pattern.compile("(.{3,115}?)\\s+(?:(vol(?:ume)?\\.?)\\s*)?([ivxl]{1,9})(?:\\s*\\(([^()]{2,48})\\))?");
    static final Pattern R_SUB = Pattern.compile("(.{4,82}?)\\s+(\\d{1,3})\\s+([^\\d()\\[\\]~|:—-][^()\\[\\]|]{0,64})");
    static final Pattern R_ATTACH = Pattern.compile("(.{3,100}?)\\s+(\\d{1,3})\\s+附(?:作者|作家)(?:作品)?合集");
    static final Pattern R_BOOK_HEAD = Pattern.compile("(.{2,85}?)\\s*\\[第?(\\d{1,3})卷\\]\\s*(\\[[^\\[\\]]{2,55}\\])\\s*(.+?)\\s+([ivxl]{1,9})\\s*~([^~]{2,85})~");
    static final Pattern R_VOL_NAME = Pattern.compile("(?:[^\\[\\]]{0,90}\\s*)?(\\[[^\\[\\]]{2,55}\\])\\s*~([^~]{3,55})~\\s*vol(?:ume)?\\.?\\s*(\\d{1,3})\\s+[^\\]\\[\\n]{1,105}");
    static final Pattern R_VOL_ALIAS = Pattern.compile("(?:.*\\s)?([^\\s\\[\\]]{3,60}系列)\\s+vol(?:ume)?\\.?\\s*(\\d{1,3})");
    static final Pattern R_STAGE = Pattern.compile("(.{3,100}?)\\s*(序[論论]|结[論论])");
    static final Pattern R_MULTI = Pattern.compile("(.{3,110}?)\\s*[-—]\\s*(?:(prologue)|(\\d{1,3})、(\\d{1,3}))");
    static final Pattern R_TRANS = Pattern.compile("^\\[[^\\[\\]]{0,40}(?:翻譯|翻译|漢化|汉化|渣翻|机翻)\\]\\s*(?=\\[)");
    private static final String SEP84=" ~-—:·";
    private static final Pattern BRACKETS=Pattern.compile("[\\[\\]《》|]");
    private static final Pattern TAIL=Pattern.compile("^\\s*第\\s*(\\d{1,4})\\s*[话章卷回]");
    private static final Pattern IMPRINT=Pattern.compile("集合所|工作室|发布|出品|社团|频道|出版社|工房|工作坊|studio|group");
    private static final Pattern NOTE=Pattern.compile("([\\u3400-\\u9fffぁ-ヿ]{5,75})\\s+([^\\d\\[\\]]{1,45}[-—:][^\\d\\[\\]]{1,45})");
    private static final Pattern ROMAN_END=Pattern.compile("(?:\\b(?:no|ver|vol|ep|part|ch|type|model)|第)\\.?$");
    private static final Pattern SPECIAL=Pattern.compile("番外|特典|总集|外传|后日谈|[上下前后中][篇编]|附录");
    private static final Pattern VERSION=Pattern.compile("(?:vol|episode|no|ch|part|#)\\.?$");
    private static final Pattern COUNTER=Pattern.compile("^(?:步|人|个|個|条|條|名|年|月|周|天|日|次|小时|時間|分钟|岁|歲|页|頁|万|种|種|公里|元|点|點|分|時|秒|部|章|卷|话|集|回)");
    private static final Pattern DECIMAL_END=Pattern.compile("\\d$|(?:ver|vol|version|no|季|卷|册)\\.?$");
    private static final class Claim {
        final String title,mode,root,form,proof,serial;
        final double slot;
        Claim(String title,String mode,String root,double slot,String form,String proof,String serial) {
            this.title=title;this.mode=mode;this.root=root;this.slot=slot;this.form=form;this.proof=proof;this.serial=serial;
        }
    }
    private static class Family {
        final Set<Double> slots=new HashSet<>();
        final Set<String> proofs=new HashSet<>(),serials=new HashSet<>();
        final List<Claim> items=new ArrayList<>();
        void add(Claim c) {
            slots.add(c.slot);
            if(!c.proof.isEmpty())proofs.add(c.proof);
            if(!c.serial.isEmpty())serials.add(c.serial);
            items.add(c);
        }
    }
    private final Map<String,Family> isolated=new LinkedHashMap<>(),families=new LinkedHashMap<>(),decimals=new LinkedHashMap<>();
    private final Map<String,Set<Double>> existing=new HashMap<>(),parts=new HashMap<>();
    private final Set<String> volumes=new HashSet<>();
    private final Map<String,String> forms=new LinkedHashMap<>();

    private static boolean strong(String stem) {
        return !stem.trim().isEmpty() && length(subtitleKey(stem))>=3 && good(stem) &&
            !is(R_NOISE,stem) && !has(BRACKETS,stem) && !has(KIND,stem) &&
            !is(R_NOISE,stem.substring(stem.lastIndexOf(' ')+1));
    }
    private static String unwrap(String s) {
        return s.startsWith("[") && s.endsWith("]") && s.lastIndexOf('[')==0?s.substring(1,s.length()-1).trim():s;
    }
    private static boolean terminalPart(String s) {
        Matcher m=find(PART,s);
        return m!=null && (m.group(1).length()>1 || m.start()==0 || " -~—:0123456789".indexOf(s.charAt(m.start()-1))>=0);
    }
    private boolean guard(String t,String mode,String root,int n,int sub) {
        isolated.computeIfAbsent(pair(mode,root),x->new Family()).add(new Claim(t,mode,root,n,"","",String.valueOf(sub)));
        return true;
    }
    private boolean protect(String t,String author,String body) {
        String text=plain(t);
        Matcher m=full(R_PUBLISHED,text);
        if(m!=null) {
            String publisher=m.group(1).trim(),stem=m.group(2).trim();
            int n=-1,sub=0;
            Matcher work=full(R_PARTIAL,stem),tail=find(TAIL,m.group(3));
            if(work!=null && (work.group(3)==null || roman(work.group(3))>0)) {
                stem=trimEnd(work.group(1),SEP84);n=num(work,2);sub=roman(work.group(3));
            }
            if(n<0 && tail!=null)n=num(tail,1);
            if(!stem.isEmpty() && (n>=0 || text.contains("——") || has(IMPRINT,publisher)))
                return guard(t,"publisher",publisher+" 《"+stem+"》",n,sub);
        }
        if(author.isEmpty())return false;
        if((m=full(R_SCODE,body))!=null) {
            String story=m.group(2);
            Matcher note=full(NOTE,story);
            if(note!=null)story=note.group(1);
            Matcher work=full(R_PARTIAL,story);
            String stem=story.trim();
            int n=-1,sub=0;
            if(work!=null && (work.group(3)==null || roman(work.group(3))>0)) {
                stem=trimEnd(work.group(1),SEP84);n=num(work,2);sub=roman(work.group(3));
            }
            return guard(t,"catalog_s",author+"[s"+m.group(1)+"] "+stem,n,sub);
        }
        if((m=full(R_CATALOG,body))!=null)
            return guard(t,"catalog_n",author+"【"+either(m,1,2)+"】 "+m.group(4).trim(),num(m,3),0);
        return false;
    }
    private void suggest(String t,String mode,String root,double n,String form,String proof,String serial) {
        families.computeIfAbsent(pair(mode,root),x->new Family()).add(new Claim(t,mode,root,n,form,proof,serial));
    }
    private void candidate(String t,String author,String body,String alias) {
        String text=plain(t),root;
        Matcher m;
        if((m=full(R_BOOK_HEAD,text))!=null) {
            int vol=num(m,2);
            if(vol>0 && vol==roman(m.group(5)) && strong(m.group(4))) {
                root=m.group(3)+" "+m.group(4);
                suggest(t,"volume_roman",root,vol,root+" 第"+vol+"卷",m.group(1).trim()+"|"+m.group(6),"");
            }
            return;
        }
        if((m=full(R_VOL_NAME,text))!=null && strong(m.group(2)) && num(m,3)>0) {
            root=m.group(1)+" "+m.group(2);
            suggest(t,"volume_named",root,num(m,3),root+" 第"+m.group(3)+"卷","","");return;
        }
        if(author.isEmpty())return;
        if((m=full(R_VOL_ALIAS,alias))!=null && strong(m.group(1)) && num(m,2)>0 && !has(VOLUME,body) && !has(CHAPTER,body)) {
            root=author+m.group(1);
            suggest(t,"volume_series",root,num(m,2),root+" 第"+m.group(2)+"卷","","");return;
        }
        body=unwrap(body);
        Matcher a=find(R_AI,body);
        if(a!=null && (m=find(VOLUME,body.substring(0,a.start())))!=null) {
            String stem=body.substring(0,m.start()).trim();
            if(strong(stem)) {
                suggest(t,"volume_tag",author+stem,number(either(m,1,2)),author+body.substring(0,a.start()),"","");return;
            }
        }
        if(has(R_ISSUE_CODE,body)) {
            String stem=C_ISSUE.matcher(R_ISSUE_CODE.matcher(body).replaceFirst("")).replaceFirst("");
            if((m=find(PART,stem))!=null && strong(stem.substring(0,m.start()).trim())) {
                Key k=parseBase(author+stem);
                if(k.position[6]!=0)suggest(t,"part_code",k.base,k.position[6],author+stem,"","");
            }
            return;
        }
        String s=C_ISSUE.matcher(body).replaceFirst("");
        if((m=full(R_COUNTER,s))!=null) {
            String unit=translate(m.group(4),"輪戦時","轮战时"),stem=strip(m.group(1),SEP84);
            int n=(int)number(m.group(3));
            if(m.group(2)==null && !unit.endsWith("目") || !strong(stem) || n<1 || n>=1000 ||
                    has(C_BAD_NOTE,s.substring(m.end(4))))return;
            root=author+stem+" "+unit;
            suggest(t,"counter",root,n,root+" 第"+n+"话",unit,"");return;
        }
        if((m=full(R_ROMAN,s))!=null) {
            int n=roman(m.group(3));
            String stem=trimEnd(m.group(1),SEP84);
            if(n==0 || !strong(stem) || has(R_BAD_ATTR,group(m,4)) || m.group(2)==null && has(ROMAN_END,stem))return;
            root=author+stem;
            suggest(t,m.group(2)!=null?"roman_volume":"roman",root,n,root+" 第"+n+"卷",group(m,4),m.group(3));return;
        }
        if((m=full(R_DOUBLE,s))!=null && strong(m.group(1)) && num(m,2)>0 && num(m,3)>num(m,2)) {
            root=author+m.group(1);
            suggest(t,"volume_chapter",root,num(m,3),root+" 第"+m.group(3)+"话",m.group(2),"");return;
        }
        if((m=full(R_ATTACH,s))!=null && strong(m.group(1))) {
            root=author+m.group(1);
            suggest(t,"attached",root,num(m,2),root+" 第"+m.group(2)+"话","","");return;
        }
        if((m=full(R_NUMBERED,s))!=null && strong(m.group(1)) && !has(VOLUME,m.group(1)) && !has(BARE,m.group(1))) {
            if(has(SPECIAL,s.substring(m.end(2))))return;
            root=author+m.group(1);
            int n=(int)number(m.group(2));
            suggest(t,has(R_FINAL,s)?"final":"numbered",root,n,root+" 第"+n+"话","","");return;
        }
        if((m=full(R_STAGE,s))!=null && strong(m.group(1))) {
            root=author+m.group(1);
            boolean start=m.group(2).startsWith("序");
            suggest(t,"bookends",root,start?0:1,root+(start?" 序章":" 终章"),"","");return;
        }
        if((m=full(R_MULTI,s))!=null && strong(m.group(1)) && (m.group(2)!=null || num(m,4)==num(m,3)+1)) {
            root=author+m.group(1);
            boolean start=m.group(2)!=null;
            suggest(t,"sequence",root,start?0:num(m,3),root+(start?" 序章":" "+m.group(3)+"-"+m.group(4)+"话"),"","");return;
        }
        if((m=full(R_SUB,s))!=null) {
            String stem=m.group(1),suffix=m.group(3);
            if(strong(stem) && length(subtitleKey(stem))>=5 && has(R_CJK,stem) && !has(BARE,stem) && !has(VOLUME,stem)
                && !has(VERSION,stem) && has(R_CJK,suffix) && !PARTS.containsKey(suffix.trim()) && !has(COUNTER,suffix) &&
                !terminalPart(suffix) && !has(KIND,suffix) && !has(C_BAD_NOTE,suffix)) {
                root=author+stem;
                suggest(t,"subtitle",root,num(m,2),root+" 第"+m.group(2)+"话","","");
            }
        }
    }
    private void decimal(String title,String author,String body,String alias) {
        if(author.isEmpty())return;
        Matcher attr=find(R_ATTR,body);
        if(attr!=null && has(R_BAD_ATTR,attr.group(1)))return;
        String text=attr==null?body:body.substring(0,attr.start()).trim();
        int split=text.indexOf('|');
        if(split>=0 && !alias.isEmpty())return;
        Matcher m=full(R_CHAP,(split<0?text:text.substring(0,split)).trim());
        if(m==null)return;
        String stem=trimEnd(m.group(1)," ");
        if(!strong(stem) || has(DECIMAL_END,stem))return;
        String local=(split<0?alias:text.substring(split+1)).trim();
        double n=Double.parseDouble(m.group(2));
        if(!local.isEmpty()) {
            Matcher a=full(R_CHAP,local);
            if(a==null || Double.parseDouble(a.group(2))!=n)return;
            local=subtitleKey(a.group(1));
        }
        String root=author+stem;
        decimals.computeIfAbsent(root,k->new Family()).add(new Claim(title,"decimal",root,n,
            root+" 第"+m.group(2)+"话",local,attr==null?"":attr.group(1)));
    }
    private void inspect(String t) {
        String form=initial(t);
        Parser parser=new Parser(form);
        if(!parser.author.isEmpty() && parser.text.startsWith("[")) {
            String normalized=plain(form),front=R_TRANS.matcher(normalized).replaceFirst("");
            if(front.startsWith("[") && !front.equals(normalized))parser=new Parser(front);
        }
        String author=parser.author;
        if(!author.isEmpty() && (!parser.fragment.isEmpty() || is(C_GENERIC,signer(author))))author="";
        if(protect(t,author,parser.text))return;
        forms.put(t,t);
        candidate(t,author,parser.text,parser.translated);
        decimal(t,author,parser.text,parser.translated);
        Key k=parseBase(form);
        double[] p=k.position;
        Matcher m=full(R_COMPLETE,unwrap(parser.text));
        if(!author.isEmpty() && m!=null)volumes.add(pair(author+m.group(1),String.valueOf(num(m,2))));
        else if(!author.isEmpty() && p[1]>0 && p[3]<0 && p[0]==1)volumes.add(pair(k.base,String.valueOf((int)p[1])));
        if(p[0]==1 && p[1]<0 && p[4]==1) {
            if(p[6]!=0 && p[3]<0)parts.computeIfAbsent(k.base,x->new HashSet<>()).add(p[6]);
            if(p[3]>=0 && p[6]==0)existing.computeIfAbsent(k.base,x->new HashSet<>()).add(p[3]);
        }
    }
    private boolean accept(Family f,Claim c) {
        boolean repeat=f.slots.size()>1 && f.proofs.size()<=1;
        switch(c.mode) {
            case "volume_chapter":
                Set<Double> peers=existing.getOrDefault(c.root,Collections.emptySet());
                Set<Double> sequel=existing.getOrDefault(c.root+" "+c.proof,Collections.emptySet());
                return volumes.contains(pair(c.root,String.valueOf(Integer.parseInt(c.proof)))) &&
                    peers.size()>=2 && peers.contains(c.slot-1) && (sequel.isEmpty() || sequel.size()==1 && sequel.contains(c.slot));
            case "part_code":
                Set<Double> ends=parts.getOrDefault(c.root,Collections.emptySet());
                return ends.contains(1.0) && ends.contains(3.0);
            case "numbered":
            case "final":
                Family last=families.get(pair("final",c.root)),previous=families.get(pair("numbered",c.root));
                return last!=null && previous!=null && last.items.size()==1 && previous.slots.contains(last.items.get(0).slot-1);
            case "bookends":
            case "sequence":return repeat && f.slots.contains(0.0);
            case "roman":
                for(Claim item:f.items)if(item.serial.length()>=2)return repeat;
                return false;
            default:return repeat;
        }
    }
    Map<String,Key> rank(Collection<String> titles,Collection<String> members) {
        for(String t:new LinkedHashSet<>(titles))inspect(t);
        Set<String> accepted=new HashSet<>();
        for(Family f:families.values())for(Claim c:f.items)if(accept(f,c)) {
            forms.put(c.title,c.form);
            accepted.add(c.title);
        }
        for(Family f:decimals.values()) {
            if(f.slots.size()<2 || f.proofs.size()>1 || f.serials.size()>1 || f.proofs.isEmpty()&&f.serials.isEmpty())continue;
            int whole=0;
            for(double n:f.slots)if(n==(int)n)whole++;
            if(whole==0 || whole==f.slots.size())continue;
            for(Claim c:f.items)if(!accepted.contains(c.title))forms.put(c.title,c.form);
        }
        Collection<String> scope=members;
        if(members!=null && !isolated.isEmpty()) {
            scope=new ArrayList<>(members);
            Set<String> hidden=new HashSet<>();
            for(Family f:isolated.values())for(Claim c:f.items)hidden.add(c.title);
            scope.removeAll(hidden);
        }
        Map<String,Key> result=restore(forms,ReadingChapters.rank(forms.values(),mapScope(forms,scope)));
        for(Family f:isolated.values())for(Claim c:f.items) {
            if(f.items.size()<2 || c.mode.equals("publisher") && f.slots.size()<2 && c.slot<0)result.put(c.title,single(c.title));
            else {
                Key k=new Key(c.title,null,new double[]{1,-1,1,c.slot,1,0,Integer.parseInt(c.serial)});
                k.base=c.root;k.series=NameSort.key(c.root);k.branchOrder=NameSort.key("");
                result.put(c.title,k);
            }
        }
        return result;
    }
}
