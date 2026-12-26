package app.jmbatch.android;

import java.util.*;
import java.util.regex.*;
import static app.jmbatch.android.ReadingOrder.*;
import static app.jmbatch.android.ReadingGrammar.*;

import static app.jmbatch.android.ReadingFields.*;

/** Merge a translated series only with one explicit, unambiguous bilingual witness. */
final class ReadingLinks {
    private static boolean compatible(Collection<Side> a,Collection<Side> b) {
        if(a.isEmpty() || b.isEmpty() || a.iterator().next().numbered()!=b.iterator().next().numbered())return false;
        boolean neighbor=false;
        for(Side x:a)for(Side y:b) {
            if(x.end!=0 || y.end!=0 || x.number==y.number && (x.part==0 || y.part==0 || x.part==y.part))return false;
            if(Math.abs(x.number-y.number)==1 || x.number==y.number)neighbor=true;
        }
        return neighbor;
    }
    private static boolean allowed(Key k,Side s) {
        if(k.series==null)return true;
        double[] p=k.position;
        return !k.last && k.tier==0 && k.branch.isEmpty() && episode(p) &&
            (p[3]<0 || p[3]==s.number) && (p[5]==0 || p[5]==s.end) && (p[6]==0 || p[6]==s.part);
    }
    private static String parent(Key k) {return k.series==null?"":k.base;}
    private static Key named(String author,String name,Set<String> titles,Map<String,Key> keys) {
        String root="["+author+"] "+name;
        Key anchor=single(root);
        anchor.base=root;
        anchor.series=anchor.natural;
        anchor.branchOrder=NameSort.key("");
        for(String t:titles) {
            Key other=keys.get(t);
            if(!other.group.isEmpty() && key(other.group).equals(author)) {
                anchor.group=credit(root);
                anchor.authorOrder=other.authorOrder;
                break;
            }
        }
        return anchor;
    }
    static Map<String,Key> rank(ReadingFields fields,Collection<String> titles,Collection<String> members) {
        Map<String,Key> keys=ReadingOrder.rankSeries(titles,members);
        Map<String,Map<String,Side>> groups=new LinkedHashMap<>(),batches=new LinkedHashMap<>();
        Map<String,Set<String>> original=new HashMap<>(),edges=new HashMap<>(),used=new HashMap<>();
        Map<String,String> owners=new HashMap<>(),names=new HashMap<>();
        for(Map.Entry<String,Key> entry:keys.entrySet()) {
            String t=entry.getKey();
            Key old=entry.getValue();
            if(old.series!=null)original.computeIfAbsent(old.base,x->new HashSet<>()).add(t);
            ReadingFields.Record f=fields.analyze(t);
            Side s=f.main;
            if(f.author.isEmpty() || length(s.root)<3 || f.conflict)continue;
            String id=pair(f.author,s.root);
            owners.put(id,f.author);
            names.put(id,s.root);
            if(f.bilingual())edges.computeIfAbsent(pair(f.author,f.alias.root),x->new HashSet<>()).add(id);
            if((s.numbered() || s.part!=0 && !s.blocked) && allowed(old,s))
                groups.computeIfAbsent(id,x->new LinkedHashMap<>()).put(t,s);
        }
        for(Map<String,Side> group:groups.values()) {
            boolean numbered=false;
            for(Side s:group.values())if(s.numbered()){numbered=true;break;}
            if(numbered)group.values().removeIf(s->!s.numbered());
        }
        Map<String,List<String>> candidates=new HashMap<>();
        for(String src:groups.keySet()) {
            Set<String> targets=edges.get(src);
            if(!chinese(names.get(src)) || targets==null || targets.size()!=1)continue;
            String dst=targets.iterator().next();
            if(groups.containsKey(dst) && compatible(groups.get(src).values(),groups.get(dst).values()))
                candidates.computeIfAbsent(dst,x->new ArrayList<>()).add(src);
        }
        Map<String,String> links=new HashMap<>();
        for(String dst:candidates.keySet())if(candidates.get(dst).size()==1)links.put(candidates.get(dst).get(0),dst);
        for(String src:groups.keySet())
            batches.computeIfAbsent(links.getOrDefault(src,src),x->new LinkedHashMap<>()).putAll(groups.get(src));
        for(String dst:batches.keySet())for(String t:batches.get(dst).keySet()) {
            String root=parent(keys.get(t));
            if(!root.isEmpty())used.computeIfAbsent(root,x->new HashSet<>()).add(dst);
        }
        Map<String,Key> out=new LinkedHashMap<>(keys);
        for(String dst:batches.keySet()) {
            String owner=owners.get(dst);
            Map<String,Side> batch=batches.get(dst);
            Set<String> slots=new HashSet<>();
            Map<String,Integer> counts=new HashMap<>(),direct=new HashMap<>();
            for(String t:batch.keySet()) {
                Side s=batch.get(t);
                slots.add(s.number+":"+s.end+":"+s.part);
                String root=parent(keys.get(t));
                if(root.isEmpty())continue;
                counts.merge(root,1,Integer::sum);
                if(groups.get(dst).containsKey(t))direct.merge(root,1,Integer::sum);
            }
            if(slots.size()<2)continue;
            List<String> companions=new ArrayList<>();
            boolean split=false;
            for(String root:counts.keySet()) {
                if(!batch.keySet().containsAll(original.get(root)))companions.add(root);
                if(used.get(root).size()>1)split=true;
            }
            if(split || companions.size()>1)continue;
            Key anchor;
            if(!counts.isEmpty()) {
                Comparator<String> preference=Comparator.<String>comparingInt(p->direct.getOrDefault(p,0))
                    .thenComparingInt(p->key(credit(p)).equals(owner)?1:0)
                    .thenComparingInt(counts::get).thenComparing(Comparator.naturalOrder());
                String root=companions.isEmpty()?Collections.max(counts.keySet(),preference):companions.get(0);
                if(!companions.isEmpty() && !key(credit(root)).equals(owner))continue;
                String first=null;
                for(String t:batch.keySet())if(root.equals(parent(keys.get(t))) && (first==null || t.compareTo(first)<0))first=t;
                anchor=keys.get(first);
            } else {
                anchor=named(owner,names.get(dst),batch.keySet(),keys);
                if(original.containsKey(anchor.base))continue;
            }
            for(String t:batch.keySet()) {
                Key k=keys.get(t);
                double[] pos=batch.get(t).position();
                if(!parent(k).equals(anchor.base) || !Arrays.equals(k.position,pos))out.put(t,new Key(t,anchor,pos));
            }
        }
        return out;
    }
    private ReadingLinks() {}
}
