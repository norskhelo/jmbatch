package app.jmbatch.android;

import java.util.*;
import java.util.regex.*;
import static app.jmbatch.android.ReadingOrder.*;

/** Shared title grammar. Only temporary parsing views are rewritten. */
final class ReadingGrammar {
    private ReadingGrammar() {}
    static final Pattern S_SPACES = Pattern.compile("&(?:nbsp|#160|#xa0);");
    static final Pattern S_EDITION = Pattern.compile("[\\[(](?:修正版|修订版|修正済み|电子限定|電子限定|电子版|電子版|特典付き|特典付|加筆修正版)[\\])]");
    static final Pattern S_FIXED = Pattern.compile("(.{2,160}?) +([0-9]{1,4}) +((?:19|20)[0-9]{2}|[0-9]{3,4}p)$");
    static final Pattern S_MARK = Pattern.compile("第 *[0-9零〇一二两三四五六七八九十百千]{1,8}(?:\\.[0-9]{1,6})? *[话回章节集]");
    static final Pattern S_PART = Pattern.compile("(?:part\\.? *|その *|其(?:之)? *)([0-9]{1,3}|viii|vii|vi|iv|ix|iii|ii|i|v|x|[一二三四五六七八九十])$");
    static final Pattern S_SECONDARY = Pattern.compile("(?:幕间|幕間|间章|interlude) *([0-9]{0,3})$");
    static final Pattern S_SUFFIX = Pattern.compile("(?<![a-z])(?:extra|special|bonus|omake|gaiden|sp(?= *[0-9])|ex(?= *[0-9])) *([0-9]{0,4})$");
    static final Pattern S_BONUS = Pattern.compile("(特别番外编|特别番外篇|おまけ漫画|おまけ|オマケ|小剧场|小劇場)(?= *(?:[0-9]{0,4}|[前中后][编篇])[)\\]]?$)");
    static final Pattern S_FRAGMENT = Pattern.compile("(?:^|[-—]) *([^-—]{2,80}?) *fragment *[-—]?$");
    static final Pattern S_ALIAS_PATTERN = Pattern.compile("(after\\ story|afterword|あとがき|完结编|再録集|再录集|外伝|付録|付录)(?= *(?:第? *[0-9一二三四五六七八九十]{0,6}[话回章]?|前编|中编|后编) *[)\\]]? *$)");
    static final Pattern S_EPILOGUE = Pattern.compile("后日[譚谭](?=$|[ :()—\\[\\]-]|第?[0-9零〇一二三四五六七八九十])");
    static String nfkc(String s) {
        return java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFKC);
    }
    static String translate(String s, String from, String to) {
        StringBuilder out = new StringBuilder(s.length());
        for (int i=0;i<s.length();i++) {
            char c=s.charAt(i);
            int j=from.indexOf(c);
            out.append(j<0 ? c : to.charAt(j));
        }
        return out.toString();
    }
    static String plain(String s) {
        String t=translate(nfkc(s).toLowerCase(Locale.ROOT), VARIANTS, STANDARD);
        return space(TAG.matcher(t).replaceAll(" "));
    }
    static String space(String s) { return WHITESPACE.matcher(s).replaceAll(" ").trim(); }
    static String strip(String s,String chars) {return trimEnd(left(s,chars),chars);}
    static String left(String s,String chars) {
        int i=0;
        while (i<s.length() && chars.indexOf(s.charAt(i))>=0) i++;
        return s.substring(i);
    }
    static boolean starts(String s,String... prefixes) {
        for (String prefix:prefixes) if(s.startsWith(prefix))return true;
        return false;
    }
    static boolean has(Pattern p,String s) {return p.matcher(s).find();}
    static boolean is(Pattern p,String s) {return p.matcher(s).matches();}
    static Matcher find(Pattern p,String s) {
        Matcher m=p.matcher(s);
        return m.find()?m:null;
    }
    static Matcher full(Pattern p,String s) {
        Matcher m=p.matcher(s);
        return m.matches()?m:null;
    }
    static String group(Matcher m,int n) {return m.group(n)==null?"":m.group(n);}
    static String either(Matcher m,int i,int j) {return m.group(i)!=null?m.group(i):m.group(j);}
    static int num(Matcher m,int n) {return Integer.parseInt(m.group(n));}
    static int length(String s) {return s.codePointCount(0,s.length());}
    static String signer(String s) {return s.substring(1,s.length()-2);}
    static String header(Parser p) {return p.circle.isEmpty()?p.author:"["+p.circle+" ("+signer(p.author)+")] ";}
    static String pair(String a,String b) {return a.length()+":"+a+b;}
    static Key parseBase(String t) {
        Parser parser=new Parser(t);
        return parser.build(t,parser.text,false);
    }
    static boolean episode(double[] pos) {
        return pos[0]==1 && pos[1]==-1 && pos[2]==1 && pos[4]==1;
    }
    static boolean regular(double[] pos) {
        return episode(pos) && pos[3]>=0 && pos[3]<1000 && pos[5]==0 && pos[6]==0;
    }
    static Key single(String title) {return new Key(title,null,PLAIN);}
    static Map<String,String> forms(Collection<String> titles) {
        Map<String,String> result=new LinkedHashMap<>();
        for(String t:titles)result.put(t,t);
        return result;
    }
    static Collection<String> mapScope(Map<String,String> forms, Collection<String> members) {
        if(members==null)return null;
        List<String> result=new ArrayList<>(members.size());
        for(String t:members)result.add(forms.getOrDefault(t,t));
        return result;
    }
    static Map<String,Key> restore(Map<String,String> forms,Map<String,Key> ranked) {
        Map<String,Key> result=new LinkedHashMap<>();
        for(Map.Entry<String,String> e:forms.entrySet()) {
            String t=e.getKey(), form=e.getValue();
            Key k=ranked.get(form);
            result.put(t,t.equals(form)?k:new Key(t,k,k.position));
        }
        return result;
    }
    static class Chapter {
        final String body;
        final int part;
        Chapter(String body,int part) {this.body=body;this.part=part;}
    }
    private static final Map<String,String> ALIASES=new HashMap<>(),PART_LABELS=new HashMap<>();
    static {
        String[] names={"外伝","外传","完结编","完结篇","再録集","总集篇","再录集","总集篇","あとがき","后记",
            "afterword","后记","after story","后日谈","付録","附录","付录","附录"};
        for(int i=0;i<names.length;i+=2)ALIASES.put(names[i],names[i+1]);
        for(String s:new String[]{"前半","上半","其一"})PART_LABELS.put(s,"前编");
        for(String s:new String[]{"后半","下半"})PART_LABELS.put(s,"后编");
        PART_LABELS.put("其二","中编");
    }
    private static final List<String> ROMANS=Arrays.asList("i","ii","iii","iv","v","vi","vii","viii","ix","x");
    private static final List<String> PAIRS=Arrays.asList("前半+后半","前半+後半","前半・后半","前半/后半");
    static Chapter chapter(String body) {
        String t=strip(space(S_EDITION.matcher(S_SPACES.matcher(body).replaceAll(" ")).replaceAll(" "))," |");
        if(t.startsWith("[") && t.lastIndexOf('[')==0 && t.endsWith("]"))t=t.substring(1,t.length()-1).trim();
        t=S_EPILOGUE.matcher(t).replaceAll("后日谈");
        Matcher m=find(S_ALIAS_PATTERN,t);
        if(m!=null && !(m.group(1).charAt(0)<128 && m.start()>0 && t.charAt(m.start()-1)<128 && Character.isLetter(t.charAt(m.start()-1))))
            t=t.substring(0,m.start())+ALIASES.get(m.group(1))+t.substring(m.end());
        t=S_BONUS.matcher(t).replaceAll("番外");
        if((m=find(S_SUFFIX,t))!=null)t=trimEnd(t.substring(0,m.start())," ")+" 番外"+m.group(1);
        m=find(S_MARK,t);
        if(m!=null && t.substring(0,m.start()).trim().endsWith("后日谈"))return new Chapter(t,0);
        if(m==null || m.end()==t.length()) {
            if(t.endsWith(" 前半") || t.endsWith(" 后半"))t=t.substring(0,t.length()-1)+"编";
            return new Chapter(t,0);
        }
        String head=t.substring(0,m.end()),rest=t.substring(m.end()),suffix=strip(rest," :_-—·[]()「」");
        if(suffix.isEmpty() || PAIRS.contains(suffix))return new Chapter(head,0);
        if(PART_LABELS.containsKey(suffix))return new Chapter(head+" "+PART_LABELS.get(suffix),0);
        if((m=full(S_PART,suffix))!=null) {
            String raw=m.group(1);
            int n=ROMANS.indexOf(raw)+1;
            if(n==0)n=Character.isDigit(raw.charAt(0))?Integer.parseInt(raw):"一二三四五六七八九十".indexOf(raw)+1;
            return new Chapter(head,n);
        }
        if((m=full(S_SECONDARY,suffix))!=null)return new Chapter(head+" 番外"+m.group(1),0);
        if(rest.equals(suffix) && suffix.length()==1 && "123456789".contains(suffix))return new Chapter(head,Integer.parseInt(suffix));
        if(" ([".indexOf(rest.charAt(0))>=0 && !has(S_MARK,suffix) &&
            !starts(suffix,"~","番外","特别","特典","附录","外传","后日谈","后记","side story","sidestory","闲话","总集","合集",
                "前编","中编","后编","终编","完结篇","前篇","中篇","后篇","终篇","续篇","续编","上","下","中","终章","最终","序章","epilogue","prologue"))
            return new Chapter(head+":"+suffix,0);
        return new Chapter(t,0);
    }
    static Map<String,String> fixedNumbers(Collection<String> titles) {
        Map<String,Set<Integer>> counts=new HashMap<>();
        Map<String,String> ids=new HashMap<>(),forms=new HashMap<>();
        for(String title:new LinkedHashSet<>(titles)) {
            Parser p=new Parser(title);
            Matcher m=full(S_FIXED,p.text);
            if(m==null || num(m,2)>=1000)continue;
            String id=pair(p.author,pair(m.group(1),m.group(3)));
            counts.computeIfAbsent(id,k->new HashSet<>()).add(num(m,2));
            ids.put(title,id);
            forms.put(title,m.group(1)+" 第"+num(m,2)+"话");
        }
        forms.keySet().removeIf(t->counts.get(ids.get(t)).size()<3);
        return forms;
    }
    static void attach(Map<String,Key> parsed) {
        Map<String,Set<String>> slots=new HashMap<>();
        Set<String> numbered=new HashSet<>();
        for(Key k:parsed.values()) {
            double[] p=k.position;
            if(!credit(k.base).isEmpty() && (p[1]>=0 || p[3]>=0))
                slots.computeIfAbsent(k.base,x->new HashSet<>()).add(p[1]+":"+p[3]);
            if(k.branch.isEmpty() && p[3]>=0 && p[4]==1)numbered.add(k.base);
        }
        for(Map.Entry<String,Key> e:parsed.entrySet()) {
            Key k=e.getValue();
            if(k.branch.isEmpty() && numbered.contains(k.base) && Arrays.equals(k.position,new double[]{1,-1,1,-1,1,0,4})) {
                k.position[0]=2;k.position[6]=0;
                continue;
            }
            String author=credit(k.base);
            if(author.isEmpty() || !Arrays.equals(k.position,PLAIN))continue;
            Parser p=new Parser(e.getKey());
            Matcher m=find(S_FRAGMENT,p.text),other=find(S_FRAGMENT,p.translated);
            if(m==null || other!=null && !other.group(1).trim().endsWith(m.group(1).trim()))continue;
            String target=author+m.group(1).trim();
            if(slots.getOrDefault(target,Collections.emptySet()).size()>=2) {
                k.base=target;k.position[0]=4;
            }
        }
    }
}
