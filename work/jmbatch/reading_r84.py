"""R8.4. Evidence from the visible titles only. No model, network or library state."""
from collections import defaultdict
from functools import lru_cache
from typing import NamedTuple
from unicodedata import normalize
import re

import reading_r83 as prior
import reading_order as ro

# Keep the publisher, catalog code and work in separate fields. Never borrow
# the ordinal of the publication or a serial number from an unrelated work.
_PUBLISHED = re.compile(r'([^《》]{2,72}?)\s*(?:—{1,2}|-{2,3}|:)\s*(?:第?\s*\d{1,5}\s*[号號期]?\s*)?《([^《》]{2,125})》([^《》]*)')
_SCODE = re.compile(r'\[s(\d{2,5})\]\s*(.{2,140})')
_CATALOG = re.compile(r'(?:【([^】]{2,25})】|\[([^\]]{2,25})\])\s*n(\d{3,5})\s+[-—:]\s+(.+)')
_PARTIAL = re.compile(r'(.{2,110}?)\s*(?:第\s*)?(?<!\d)(\d{1,3})(?:[话卷集回章])?\s*([ivxl]{1,8})?')
_CJK = re.compile(r'[\u3400-\u9fffぁ-ヿ]')
_RN = r'[ivxl]{1,9}'
_NUM = r'(?:\d{1,3}|[一二两三四五六七八九十百零〇]{1,6})'
_END = r'(\d{1,3}(?:\.\d{1,4})?)'
_CHAP = re.compile(r'(.{2,110}?)\s+(?:#|第\s*|(?:ch(?:apter)?|ep)\.?\s*)?'+_END+r'(?:[章回话])?')
_ATTR = re.compile(r'\s+\(([^()[\]]{2,46})\)$')
_NOISE = re.compile(r'(?:[\d.]+|vol\.?|no\.?|(?:ep|ch)(?:apter|isode)?|part|ver(?:sion)?\.?|chapter|series|作品|作者|画集|同人志|作品集|短篇|漫画|系列|第|合集|总集[编篇]?|独立短篇|未命名|无题|無題|unknown|untitled)')
_BAD_ATTR = re.compile(r'[0-9]|[卷册回编篇话部集季章]|特典|番外|特別|特别|序章|后日谈|外传|限定|附录|总集|extra|bonus|omake|after|epilogue|prologue|side.story')
_ISSUE_CODE = re.compile(r'\s+\[[a-z]{2,6}-\d{1,4}-[a-z]{0,3}\d{2,7}\]\s*$')
_AI = re.compile(r'\s*\[ai\s+(?:translate|translated|translation)\]$')
_NUMBERED = re.compile(r'(.{3,90}?)\s+第\s*('+_NUM+r')\s*(?:最终|最終)?(?:话|章|回)(?:[ :、—-]+[^][\n]{1,80})?')
_FINAL = re.compile(r'第\s*'+_NUM+r'\s*(?:最终|最終)(?:话|章|回)')
_DOUBLE = re.compile(r'(.{3,100}?)\s+(\d{1,2})\s+第\s*(\d{1,4})\s*(?:章|话|回)')
_COMPLETE = re.compile(r'(.{3,100}?)\s+(\d{1,2})\s*(?:完|完结|全卷完)')
_COUNTER = re.compile(r'(.{3,130}?)\s*(第\s*)?('+_NUM+r')\s*(射|轮目|輪目|夜|限目|時目|時限|时限|戦目|战目|曲目|日目|局目|節目|ラウンド)(?:\s*[「『][^」』]{1,65}[」』]|[: 、—-].{1,65})?')
_ROMAN = re.compile(r'(.{3,115}?)\s+(?:(vol(?:ume)?\.?)\s*)?('+_RN+r')(?:\s*\(([^()]{2,48})\))?')
_SUB = re.compile(r'(.{4,82}?)\s+(\d{1,3})\s+([^\d()\[\]~|:—-][^()\[\]|]{0,64})')
_ATTACH = re.compile(r'(.{3,100}?)\s+(\d{1,3})\s+附(?:作者|作家)(?:作品)?合集')
_BOOK_HEAD = re.compile(r'(.{2,85}?)\s*\[第?(\d{1,3})卷\]\s*(\[[^\[\]]{2,55}\])\s*(.+?)\s+('+_RN+r')\s*~([^~]{2,85})~')
_VOL_NAME = re.compile(r'(?:[^\[\]]{0,90}\s*)?(\[[^\[\]]{2,55}\])\s*~([^~]{3,55})~\s*vol(?:ume)?\.?\s*(\d{1,3})\s+[^][\n]{1,105}')
_VOL_ALIAS = re.compile(r'(?:.*\s)?([^\s\[\]]{3,60}系列)\s+vol(?:ume)?\.?\s*(\d{1,3})')
_STAGE = re.compile(r'(.{3,100}?)\s*(序[論论]|结[論论])')
_MULTI = re.compile(r'(.{3,110}?)\s*[-—]\s*(?:(prologue)|(\d{1,3})、(\d{1,3}))')
_TRANS = re.compile(r'^\[[^\[\]]{0,40}(?:翻譯|翻译|漢化|汉化|渣翻|机翻)\]\s*(?=\[)')
_SEP = ' ~-—:·'

def roman(token):
    if not token or not prior.older._ROMAN_GRAMMAR.fullmatch(token):
        return 0
    v = [prior.older._ROMAN_UNITS[c] for c in token]+[0]
    return sum(x if x>=y else -x for x,y in zip(v,v[1:]))

def strong(stem):
    if not stem.strip():return False
    return (len(ro._subtitle_key(stem))>=3 and prior.good(stem)
            and not _NOISE.fullmatch(stem) and not re.search(r'[\[\]《》|]',stem)
            and not ro._KIND.search(stem) and not _NOISE.fullmatch(stem.split()[-1]))

def plain(text):
    return ' '.join(ro._TAG.sub(' ',normalize('NFKC',text).lower().translate(ro._VARIANTS)).split())

def clean(text):
    if text.startswith('[') and text.endswith(']') and text.count('[')==1:
        return text[1:-1].strip()
    return text

def source(title):
    t = prior.initial(title)[0]
    author,circle,fragment,body,alias = ro._source(t)
    if author and body.startswith('['):
        front = _TRANS.sub('',plain(t))
        if front.startswith('[') and front!=plain(t):
            author,circle,fragment,body,alias=ro._source(front)
    if fragment or not author or prior._GENERIC.fullmatch(author[1:-2]):
        author=''
    return author,body,alias

def number(text):
    m = _PARTIAL.fullmatch(text)
    if m and (not m[3] or roman(m[3])):
        return m[1].rstrip(_SEP),int(m[2]),roman(m[3])
    return text.strip(),-1,0

def protected(title,author,body):
    text=plain(title)
    if m:=_PUBLISHED.fullmatch(text):
        publisher,story,tail=m.groups()
        stem,n,sub=number(story.strip())
        if n<0 and (a:=re.match(r'^\s*第\s*(\d{1,4})\s*[话章卷回]',tail)):
            n=int(a[1])
        if stem and (n>=0 or '——' in text or re.search(r'集合所|工作室|发布|出品|社团|频道|出版社|工房|工作坊|studio|group',publisher)):
            return 'publisher',publisher.strip()+' 《'+stem+'》',n,sub
    if not author:return None
    if m:=_SCODE.fullmatch(body):
        code,story=m.groups()
        # The bracketed S value is an issue identifier, not the season.
        # Only split a descriptive suffix after a long, uninterrupted CJK name.
        if z:=re.fullmatch(r'([\u3400-\u9fffぁ-ヿ]{5,75})\s+([^\d\[\]]{1,45}[-—:][^\d\[\]]{1,45})',story):
            story=z[1]
        stem,n,sub=number(story)
        return 'catalog_s',author+'[s'+code+'] '+stem,n,sub
    if m:=_CATALOG.fullmatch(body):
        # A publisher-local N number is not by itself a shared story name.
        return 'catalog_n',author+'【'+(m[1]or m[2])+'】 '+m[4].strip(),int(m[3]),0
    return None

class Proposal(NamedTuple):
    mode:str
    family:str
    slot:float
    form:str
    proof:str=''
    serial:str=''

def terminal_part(text):
    # A final 中 can be part of a phrase. Only standalone single characters
    # or multi-character segment markers take priority over a subtitle.
    part=ro._PART.search(text)
    return part and (len(part[1])>1 or not part.start() or text[part.start()-1] in ' -~—:0123456789')

def candidate(title,author,body,alias):
    # A translated cover and an explicit volume mark can precede the credit.
    text=plain(title)
    if m:=_BOOK_HEAD.fullmatch(text):
        vol=int(m[2])
        if vol and vol==roman(m[5]) and strong(m[4]):
            root=m[3]+' '+m[4]
            return Proposal('volume_roman',root,vol,root+' 第'+str(vol)+'卷',m[1].strip()+'|'+m[6])
        return None
    if m:=_VOL_NAME.fullmatch(text):
        if strong(m[2]) and int(m[3]):
            root=m[1]+' '+m[2]
            return Proposal('volume_named',root,int(m[3]),root+' 第'+m[3]+'卷')
    if not author:return None
    if m:=_VOL_ALIAS.fullmatch(alias):
        if strong(m[1]) and int(m[2]) and not ro._VOLUME.search(body) and not ro._CHAPTER.search(body):
            root=author+m[1]
            return Proposal('volume_series',root,int(m[2]),root+' 第'+m[2]+'卷')
    body=clean(body)
    if (a:=_AI.search(body)) and (m:=ro._VOLUME.search(body[:a.start()])):
        root=author+body[:m.start()].strip()
        if strong(root[len(author):]):
            return Proposal('volume_tag',root,ro._number(m[1]or m[2]),author+body[:a.start()])
    if _ISSUE_CODE.search(body):
        stem=prior._ISSUE.sub('',_ISSUE_CODE.sub('',body))
        if (m:=ro._PART.search(stem)) and strong(stem[:m.start()].strip()):
            form=author+stem
            root,pos,_=ro._parse(form)
            if pos[-1]:return Proposal('part_code',root,pos[-1],form)
        return None
    short=prior._ISSUE.sub('',body)
    if m:=_COUNTER.fullmatch(short):
        unit=m[4].replace('輪','轮').replace('戦','战').replace('時','时')
        stem=m[1].strip(_SEP)
        n=int(ro._number(m[3]))
        if not m[2] and not unit.endswith('目'):return None
        if not strong(stem) or not 0<n<1000 or prior._BAD_NOTE.search(short[m.end(4):]):return None
        root=author+stem+' '+unit
        return Proposal('counter',root,n,root+' 第'+str(n)+'话',unit)
    if m:=_ROMAN.fullmatch(short):
        n=roman(m[3])
        stem=m[1].rstrip(_SEP)
        if not n or not strong(stem) or (m[4] and _BAD_ATTR.search(m[4])):return None
        if not m[2] and re.search(r'(?:\b(?:no|ver|vol|ep|part|ch|type|model)|第)\.?$',stem):return None
        root=author+stem
        return Proposal('roman_volume' if m[2] else 'roman',root,n,root+' 第'+str(n)+'卷',m[4]or'',m[3])
    if m:=_DOUBLE.fullmatch(short):
        if strong(m[1]) and int(m[2]) and int(m[3])>int(m[2]):
            root=author+m[1]
            return Proposal('volume_chapter',root,int(m[3]),root+' 第'+m[3]+'话',m[2])
    if m:=_ATTACH.fullmatch(short):
        if strong(m[1]):
            root=author+m[1]
            return Proposal('attached',root,int(m[2]),root+' 第'+m[2]+'话')
    if m:=_NUMBERED.fullmatch(short):
        if strong(m[1]) and not ro._VOLUME.search(m[1]) and not ro._BARE.search(m[1]):
            tail=short[m.end(2):]
            if re.search(r'番外|特典|总集|外传|后日谈|[上下前后中][篇编]|附录',tail):return None
            root=author+m[1]
            n=int(ro._number(m[2]))
            return Proposal('final' if _FINAL.search(short)else 'numbered',root,n,root+' 第'+str(n)+'话')
    if m:=_STAGE.fullmatch(short):
        if strong(m[1]):
            root=author+m[1]
            opening=m[2].startswith('序')
            return Proposal('bookends',root,int(not opening),root+(' 序章'if opening else' 终章'))
    if m:=_MULTI.fullmatch(short):
        if strong(m[1]) and (m[2] or int(m[4])==int(m[3])+1):
            root=author+m[1]
            return Proposal('sequence',root,0 if m[2]else int(m[3]),root+(' 序章'if m[2]else' '+m[3]+'-'+m[4]+'话'))
    if m:=_SUB.fullmatch(short):
        stem=m[1]
        if (strong(stem) and len(ro._subtitle_key(stem))>=5 and _CJK.search(stem)
                and not ro._BARE.search(stem) and not ro._VOLUME.search(stem)
                and not re.search(r'(?:vol|episode|no|ch|part|#)\.?$',stem)
                and _CJK.search(m[3]) and m[3].strip() not in ro._PARTS
                and not re.match(r'(?:步|人|个|個|条|條|名|年|月|周|天|日|次|小时|時間|分钟|岁|歲|页|頁|万|种|種|公里|元|点|點|分|時|秒|部|章|卷|话|集|回)',m[3])
                and not terminal_part(m[3]) and not ro._KIND.search(m[3])
                and not prior._BAD_NOTE.search(m[3])):
            root=author+stem
            return Proposal('subtitle',root,int(m[2]),root+' 第'+m[2]+'话')
    return None

def decimal(author,body,alias):
    if not author:return None
    attr=_ATTR.search(body)
    if attr and _BAD_ATTR.search(attr[1]):return None
    text=body[:attr.start()].strip()if attr else body
    base,sep,translation=text.partition('|')
    if sep and alias:return None
    m=_CHAP.fullmatch(base.strip())
    if not m:return None
    stem=m[1].rstrip()
    if not strong(stem) or re.search(r'\d$|(?:ver|vol|version|no|季|卷|册)\.?$',stem):return None
    local=(translation if sep else alias).strip()
    if local:
        a=_CHAP.fullmatch(local)
        if not a or float(a[2])!=float(m[2]):return None
        local=ro._subtitle_key(a[1])
    root=author+stem
    return Proposal('decimal',root,float(m[2]),root+' 第'+m[2]+'话',local,attr[1]if attr else '')

@lru_cache(maxsize=16384)
def analyze(title):
    author,body,alias=source(title)
    isolated=protected(title,author,body)
    if isolated:return isolated,None,None,None,None
    proposal=candidate(title,author,body,alias)
    numbered=decimal(author,body,alias)
    root,pos,_=ro._parse(prior.initial(title)[0])
    volume=None
    if author and (m:=_COMPLETE.fullmatch(clean(body))):
        volume=(author+m[1],int(m[2]))
    elif author and pos[1]>0 and pos[3]<0 and pos[0]==1:
        volume=(root,int(pos[1]))
    return None,proposal,numbered,(root,pos),volume

def prepare(titles):
    forms={t:t for t in titles}
    reasons={}
    protected_groups=defaultdict(list)
    families=defaultdict(list)
    decimals=defaultdict(list)
    existing=defaultdict(set)
    parts=defaultdict(set)
    volumes=set()
    for t in titles:
        guarded,p,numbered,plain_slot,vol=analyze(t)
        if guarded:
            mode,root,n,sub=guarded
            protected_groups[mode,root].append((t,n,sub))
            reasons[t]=mode
            continue
        if vol:volumes.add(vol)
        if p:families[p.mode,p.family].append((t,p))
        if numbered:decimals[numbered.family].append((t,numbered))
        base,pos=plain_slot
        if pos[0]==1 and pos[1]<0 and pos[4]==1:
            if pos[-1] and pos[3]<0:parts[base].add(pos[-1])
            if pos[3]>=0 and not pos[-1]:existing[base].add(pos[3])
    for (mode,root),items in families.items():
        slots={p.slot for t,p in items}
        proofs={p.proof for t,p in items if p.proof}
        for t,p in items:
            accept=len(slots)>1 and len(proofs)<=1
            if mode=='volume_chapter':
                # Bare number before a chapter can also be part of a sequel title.
                peers=existing[root]
                accept=((root,int(p.proof))in volumes and len(peers)>=2
                        and p.slot-1 in peers and not existing[root+' '+p.proof]-{p.slot})
            elif mode=='part_code':
                accept={1,3}<=parts[root]
            elif mode in ('numbered','final'):
                # Keep ordinary numbers intact unless an explicit finale needs them.
                accept=bool(families.get(('final',root)) and families.get(('numbered',root))
                            and len(families['final',root])==1 and
                            any(a.slot+1==families['final',root][0][1].slot for _,a in families['numbered',root]))
            elif mode in ('bookends','sequence'):
                accept=accept and 0 in slots
            elif mode=='roman' and not any(len(other.serial)>=2 for _,other in items):
                accept=False
            if accept:
                forms[t]=p.form
                reasons[t]=mode
    for root,items in decimals.items():
        slots={p.slot for t,p in items}
        if len(slots)<2 or all(n.is_integer() for n in slots):continue
        # Only discard a consistent attribution. A different alias, or two
        # different bracketed work names, must not be bridged by one decimal.
        if len({p.proof for t,p in items if p.proof})>1 or len({p.serial for t,p in items if p.serial})>1:continue
        if not any(p.serial or p.proof for _,p in items):continue
        if not any(n.is_integer()for n in slots):continue
        for t,p in items:
            if t not in reasons:
                forms[t]=p.form
                reasons[t]=p.mode
    return forms,reasons,protected_groups

def rank(titles,members=None):
    unique=list(dict.fromkeys(titles))
    forms,why,guards=prepare(unique)
    # Run the unchanged historical engine on temporary spellings only.
    isolated={t for group in guards.values()for t,n,sub in group}
    scope=None if members is None else [forms.get(t,t)for t in members if t not in isolated]
    normal=[form for t,form in forms.items()if t not in isolated]
    ranked,_=prior.rank(normal,scope)
    result={}
    for t,x in forms.items():
        if t in isolated:continue
        order,root,pos,_=ranked[x]
        natural=ro.name_key(t)
        if t!=x and not root:
            order=order[:3]+(natural,)if order[1]else (natural,'',False,natural)
        result[t]=(order,root,pos,natural)
    # A protected title cannot leak back into its publisher through the older
    # parser. Use the same order-key structure and the raw title as tie breaker.
    for (mode,root),items in guards.items():
        primary=ro.name_key(root)
        distinct={n for _,n,_ in items}
        for t,n,sub in items:
            if len(items)<2 or (mode=='publisher' and len(distinct)<2 and n<0):
                result[t]=prior.singleton(t)
                continue
            natural=ro.name_key(t)
            order=(primary,'',False,primary,root,0,(),'')
            result[t]=(order,root,(1,-1,1,n,1,0,sub),natural)
    return result,{t:((why[t],)if t in why else ())for t in unique}

def reading_keys(titles,*,collection_titles=None):
    return rank(titles,collection_titles)[0]
