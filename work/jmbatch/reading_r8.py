"""R8. Evidence from the current titles only. Never change stored names."""
from collections import Counter,defaultdict
import reading_order as ro
from r8_fields import analyze,key,jp,cname

def compatible(a,b):
    if not a or not b:return False
    if any(x.numbered for x in a)!=any(y.numbered for y in b):return False
    if any(x.number==y.number and (not x.part or not y.part or x.part==y.part)
           for x in a for y in b):return False
    return any(abs(x.number-y.number)==1 or x.number==y.number for x in a for y in b)

def position_ok(k,side):
    order,parent,pos,natural=k
    if not pos:return True
    if len(order)>4 and (order[2]or order[5]or order[7]):return False
    if pos[:3]!=(1,-1,1)or pos[4]!=1:return False
    if pos[3]>=0 and pos[3]!=side.number:return False
    if pos[5]and pos[5]!=side.end:return False
    if pos[6] and pos[6]!=side.part:return False
    return True

def named_order(author,name,keys):
    parent='['+author+'] '+name
    natural=ro.name_key(parent)
    grouped=next((k[0][0] for k in keys if k[0][1] and key(k[0][1])==author),None)
    prefix=(natural,'',False,natural)if grouped is None else (grouped,ro._credit(parent),False,natural)
    return prefix+(parent,0,ro.name_key(''),''),parent

def explicit_links(groups,edges,meta):
    """Require a bilingual witness, one destination and compatible real slots."""
    proposals=defaultdict(list)
    for src in sorted(groups):
        if not cname(src[1]) or src not in edges:continue
        if len(edges[src])!=1:
            for t in groups[src]:meta[t]['reason']='ambiguous_alias'
            continue
        dst=next(iter(edges[src]))
        a,b=groups[src].values(),groups.get(dst,{}).values()
        if any(x.end for x in a) or any(x.end for x in b) or not compatible(a,b):
            for t in groups[src]:meta[t]['reason']='no_safe_neighbor'
            continue
        proposals[dst].append(src)
    accepted={}
    for dst,options in proposals.items():
        if len(options)==1:accepted[options[0]]=(dst,'explicit')
        else:
            for src in options:
                for t in groups[src]:meta[t]['reason']='competing_sources'
    return accepted

def consolidate(titles,prior):
    fields={t:analyze(t)for t in titles}
    meta={t:dict(action='keep',record=f)for t,f in fields.items()}
    edges=defaultdict(set)
    groups=defaultdict(dict)
    original=defaultdict(set)
    out=prior.copy()
    for t,f in fields.items():
        old=prior[t]
        if old[1]:original[old[1]].add(t)
        if not f.author or len(f.main.root)<3:continue
        if f.conflict:
            meta[t]['reason']='side_conflict'
            continue
        node=(f.author,f.main.root)
        if f.pair:edges[f.author,f.alias.root].add(node)
        s=f.main
        if not s.numbered and not (s.part and not s.blocked):continue
        if not position_ok(old,s):
            meta[t]['reason']='protected'
            continue
        groups[node][t]=s
    # Unnumbered front/middle/end parts may form their own series. They
    # cannot establish adjacency with a numbered run of the same name.
    for group in groups.values():
        if any(x.numbered for x in group.values()):
            for t,x in list(group.items()):
                if not x.numbered:del group[t]
    accepted=explicit_links(groups,edges,meta)
    batches=defaultdict(dict)
    modes={}
    for src,group in groups.items():
        dest,kind=accepted.get(src,(src,'literal'))
        batches[dest].update(group)
        for t in group:modes[t]=kind
    used=defaultdict(set)
    for dest,group in batches.items():
        for t in group:
            if prior[t][1]:used[prior[t][1]].add(dest)
    for dest,group in sorted(batches.items()):
        owner,root=dest
        if len({s.slot for s in group.values()})<2:continue
        parents=Counter(prior[t][1]for t in group if prior[t][1])
        # Group collisions must not split a prior series. Preserve specials and
        # unnumbered works by keeping the only parent that has such companions.
        companions=[p for p in parents if original[p].difference(group)]
        conflict=(len(companions)>1 or any(len(used[p])>1 for p in parents))
        if not conflict and parents:
            def prefer(p):
                return (sum(prior[t][1]==p for t in groups[dest]),
                        int(key(ro._credit(p))==owner),parents[p],p)
            parent=companions[0]if companions else max(parents,key=prefer)
            anchor=min(t for t in group if prior[t][1]==parent)
            order=prior[anchor][0]
            if parent in companions and key(ro._credit(parent))!=owner:
                conflict=True
        elif not conflict:
            order,parent=named_order(owner,root,(prior[t] for t in group))
            if parent in original:conflict=True
        if conflict:
            for t in group:meta[t]['reason']='existing_series_conflict'
            continue
        for t,s in group.items():
            old=prior[t]
            pos=s.pos
            if old[1]==parent and old[2]==pos:continue
            # Only the numbered item within its assigned series is touched.
            out[t]=(order,parent,pos,old[3])
            meta[t]['action']=modes[t] if old[1]!=parent else 'segment'if s.part else 'position'
            if modes[t] =='explicit':
                meta[t]['link']=modes[t]
    return out,meta

def rank(titles,members=None):
    unique=list(dict.fromkeys(titles))
    prior=ro.reading_keys(unique,collection_titles=members)
    result,meta=consolidate(unique,prior)
    return prior,result,meta

def reading_keys(titles,*,collection_titles=None):
    return rank(titles,collection_titles)[1]
