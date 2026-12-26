"""R8.3 title-only rules. Build temporary spellings from the visible books.
Neither the library nor the earlier parsers are modified. No site IDs, trained
weights, network calls or dictionaries of specific authors / works.
"""
from collections import defaultdict
from functools import lru_cache
from typing import NamedTuple
from unicodedata import normalize
import re

import reading_order as ro
import reading_r82 as older
from r8_fields import norm

_SEP=' .:·-—~_'
_EDITION=r'单|單|单行本?|單行本?|単行本|单本|單本|单话|單话'
_BOOK=re.compile(rf'^(.*?)\s*(?:\[(?:{_EDITION})\]\s*)?\[(?:(?:vol(?:ume)?|卷)\.?\s*(\d{{1,3}})|第?(\d{{1,3}})卷)\]\s*(.+)$')
_GENERIC=re.compile(rf'(?:{_EDITION}|[中英日]|chinese|pixiv|digital|dl版|(?:vol(?:ume)?|ep|ch|no|第)[. ]*\d{{1,4}}(?:卷|话)?|全\d+卷)')
_WEAK=re.compile(r'(?:vol(?:ume)?|chapter|ep(?:isode)?|ch|no|part|分话|单行本|單行本)\.?')
_TRADE=re.compile(r'(?:\((?:コミティア|comitia|コミケ|コミックマーケット|comicmarket|c|例大祭)\s*\d{1,3}\)\s*)+')
_SIGNED_NOTE=re.compile(r'(?:(?:.{0,30}?(?:个人|自用|自制|汉化组)?(?:渣翻|机翻|机译|翻译|汉化)(?:[/、-](?:渣翻|机翻))?)|中文|个人翻译)')
_BRACKET=re.compile(r'^\[([^[\]]{1,55})\]\s*(?=\S)')
_SEASON=re.compile(r'(.{2,95}?)\s+s(?:eason)?\s*(\d{1,3})\s*[.]\s*(\d{1,3})\s*(?:\[(?:中文翻[译譯]|中[国國]翻[译譯]|chinese)\]\s*)?(?:[無无][码碼])?')
_EP_HEAD=re.compile(r'^(?:ep(?:isode)?|ch(?:apter)?|#)\s*[.#]?\s*(\d{1,4})(?:\s+|\s*[:\-—]\s*)(.+)$')
_EP_PART=re.compile(r'(.{2,95}?)[ :—\-~]*(?:\(?([上中下])(?:集|篇|编|部)\)?)$')
_PART_NOTE=re.compile(r'(.{2,120}?)\s*(前篇|后篇|前编|后编|上篇|下篇|上编|下编|中篇|中编)\s*\(([^()\[\]]{2,70})\)')
_PUNCT_PART=re.compile(r'(.{2,85}?[!?。])([上中下])')
_BAD_NOTE=re.compile(r'\d|第?[一二三四五六七八九十百]+[话季部章回卷集册]|番外|特典|合订|附录|外传|插图|序章|后日谈|[篇编季卷话章部]$|side story|bonus|extra|special|omake')
_NUM=r'[0-9]{1,3}|[一二两三四五六七八九十百零〇]{1,6}'
_BILINGUAL=re.compile(rf'(.{{2,116}}?)\s+(?:(?:ep(?:isode)?|ch(?:apter)?)\s*[.#]?\s*)?(\d{{1,3}})\s+(?:[|—\-]\s*)?([\u3400-\u9fff][^()[\]\d]{{1,52}}?)\s*(?:第\s*)?({_NUM})\s*(话|章节?|回|集)?$')
_BARE_END=re.compile(r'(.{2,112}?)\s+(\d{1,3})\s+(?:個人|个人)?(?:機翻|机翻|渣翻)(?:[/\-、](?:機翻|机翻|渣翻))?')
_SIGN_END=re.compile(r'(.{2,70}?)(\d{1,3})\s*([^\[\]\d]{1,28}(?:個人|个人)[漢汉]化)\s*\[([^\[\]]{3,90})\]')
_ISSUE=re.compile(r'\s*\((?:comic|コミック|weekly|雑誌|月刊|週刊)[^()]{0,80}\)\s*$')
_COUNTER=re.compile(rf'(.{{2,110}}?)[~: ]*(?:第\s*)?({_NUM})\s*(幕|時限目|时限目|歩|步|[枚場场夜乳話话]目)(?:[、: ~—-].{{0,110}})?')
_MATCH=re.compile(r'(.{3,95}?)\s*[-—]\s*(match|round|game)\s*[.#]?\s*(\d{1,3})\s*[-—:]\s*[^][\n]{2,120}')
_ROMAN=re.compile(r'(.{3,70}?)(?<![a-z])([ivxl]{1,9})\s*[:—]\s*([^()[\]]{2,100}?)(?:\(([上中下])\))?')
_NAMED=re.compile(r'(.{2,98}?)\s*[:~ ]\s*第('+_NUM+r')(章|话|回)\s+[^0-9()\[\]]{2,58}')
_SPAN=re.compile(r'(.{2,95}?)\s+(\d{1,3})[-~—](\d{1,3})\s*\(([上中下])\)')
_ARC=re.compile(r'\(([^()\[\]]{2,62}[篇编])\)\s*(\d{1,3})、[^\d\[\]]{1,60}')


def good(stem):
    return (len(ro._subtitle_key(stem))>=2 and not stem.isdigit()
            and not _WEAK.fullmatch(stem) and not _GENERIC.fullmatch(stem))


def unusable(base):
    signer=ro._credit(base)
    main=base[len(signer):].strip()
    return (not ro._subtitle_key(main) or bool(signer and _GENERIC.fullmatch(signer[1:-2]))
            or bool(signer and _WEAK.fullmatch(main)))


def volume_form(text):
    # A volume tag before the author is not an author. A second title is
    # redundant only when identical to the localized title printed in front.
    if not (m:=_BOOK.fullmatch(text)):return None
    first=m[1].strip()
    if '[' in first or ']' in first:return None
    vol=int(m[2]or m[3])
    if not vol:return None
    rest=m[4]
    author,circle,frag,body,alias=ro._source(rest)
    if not author or frag or alias or not rest.startswith('['):return None
    if _GENERIC.fullmatch(author[1:-2]):return None
    for splitter in ('|','—','︱'):
        head,sep,trans=body.rpartition(splitter)
        if sep and first and ro._subtitle_key(trans)==ro._subtitle_key(first):
            body=head.strip()
            break
    if not good(body) or re.search(r'[\[\]]',body) or ro._KIND.search(body):return None
    slot=ro._VOLUME.search(body)
    if slot:
        if ro._number(slot[1]or slot[2])!=vol:return None
        body=body[:slot.start()].strip()
    elif ro._CHAPTER.search(body):return None
    if not good(body):return None
    return author+body+' 第'+str(vol)+'卷'


_PLATFORM=re.compile(r'^\[(?:pixiv|fanbox|patreon|booth)\]\s*(?:\[(?:honeyselect2?|koikatsu|blender|mmd|daz3d)\]\s*)?(?=\[)')


def initial(title):
    # Preserve the raw form unless an explicit, bounded pattern was recognized.
    text=normalize('NFKC',title).lower().translate(ro._VARIANTS)
    text=' '.join(ro._TAG.sub(' ',text).split())
    if '['in text and (form:=volume_form(text)):
        return form,'volume_credit'
    # Permit a known translation or event in front of the actual bracketed
    # signer. Never search arbitrarily far for a more convenient signer.
    platform=_PLATFORM.match(text)
    if platform:
        work=text[platform.end():]
        actual=ro._source(work)
        if actual[0] and not _GENERIC.fullmatch(actual[0][1:-2]) and _ARC.fullmatch(actual[3]):
            return work,'platform'
    front=text
    note=_BRACKET.match(front)
    if note and _SIGNED_NOTE.fullmatch(norm(note[1])):
        front=front[note.end():]
    event=_TRADE.match(front)
    if event:front=front[event.end():]
    if front!=text and ro._CREDIT.match(front):
        named=ro._source(front)
        if named[0] and not _GENERIC.fullmatch(named[0][1:-2]) and good(named[3]):
            if event:return front,'event'
            if note and re.search(r'渣翻|/|個人機翻|个人机翻',note[1]):return front,'translator'
    return title,''


class Claim(NamedTuple):
    form:str
    category:str
    root:str
    slot:int
    unit:str=''


def as_chapter(header,stem,num,kind,unit='',part=''):
    stem=stem.strip(_SEP)
    if not 1<=num<=999 or not good(stem) or ro._KIND.search(stem):return None
    form=header+stem+' 第'+str(num)+'话'+(' '+part if part else '')
    base,position,_=ro._parse(form)
    if unusable(base) or position[3]!=num or position[:3]!=(1,-1,1) or position[4]!=1:return None
    return Claim(form,kind,base,num,unit)


def printed_part(header,stem,part,attribution=''):
    if not good(stem):return None
    form=header+stem.rstrip()+' '+part
    base,pos,_=ro._parse(form)
    if pos[-1]not in (1,2,3):return None
    return Claim(form,'part',base,pos[-1],attribution)


def propose(title):
    header,circle,frag,body,alias=ro._source(title)
    if not header or frag or _GENERIC.fullmatch(header[1:-2]):return None
    if circle:header=f'[{circle} ({header[1:-2]})] '
    if m:=_EP_HEAD.fullmatch(body):
        # A bare EP number has no parent. Reattach only a *repeated*
        # literal story name, ignoring an explicit part suffix.
        story=m[2].strip()
        part=_EP_PART.fullmatch(story)
        if part:story=part[1].strip(_SEP)
        if not good(story)or len(ro._subtitle_key(story))<3:return None
        return as_chapter(header,story,int(m[1]),'story',part=part[2]if part else '')
    if m:=_SEASON.fullmatch(body):
        if good(m[1]) and int(m[2]) and int(m[3]):
            return Claim(header+m[1]+' 第'+m[2]+'卷 第'+m[3]+'话','season',header+m[1],int(m[3]))
    if m:=_PART_NOTE.fullmatch(body):
        if not _BAD_NOTE.search(m[3]) and not older._GUARD.search(norm(m[3])):
            return printed_part(header,m[1],m[2],m[3])
    if m:=_PUNCT_PART.fullmatch(body):
        return printed_part(header,m[1],m[2])
    if m:=_BARE_END.fullmatch(body):
        return as_chapter(header,m[1],int(m[2]),'translator_tail')
    if m:=_SIGN_END.fullmatch(body):
        return as_chapter(header,m[1],int(m[2]),'signed_alias',m[4])
    if m:=_BILINGUAL.fullmatch(body):
        if not re.search(r'[a-zぁ-ヿ]',m[1]) or _BAD_NOTE.search(m[3].strip()):return None
        first=int(m[2])
        if first!=ro._number(m[4]):return None
        if not m[5] and not re.search(r'[ぁ-ヿ]',m[1]):return None
        if alias and any(int(x)!=first for x in re.findall(r'\d+',alias)):return None
        return as_chapter(header,m[1],first,'bilingual',m[3].strip())
    short=_ISSUE.sub('',body)
    if short.endswith('[機翻]')or short.endswith('[机翻]'):short=short[:-4].rstrip()
    if m:=_COUNTER.fullmatch(short):
        unit=m[3].replace('歩','步').replace('时','時')
        if _BAD_NOTE.search(short[m.end(3):]):return None
        return as_chapter(header,m[1]+' '+unit,int(ro._number(m[2])),'counter',unit)
    if m:=_MATCH.fullmatch(short):
        return as_chapter(header,m[1].rstrip(_SEP)+' '+m[2],int(m[3]),'match',m[2])
    if m:=_ROMAN.fullmatch(short):
        unit=m[2]
        if not older._ROMAN_GRAMMAR.fullmatch(unit):return None
        ns=[older._ROMAN_UNITS[ch]for ch in unit]+[0]
        number=sum(a if a>=b else -a for a,b in zip(ns,ns[1:]))
        return as_chapter(header,m[1],number,'roman_subtitle',part=m[4]or '')
    if m:=_NAMED.fullmatch(short):
        if not _BAD_NOTE.search(short[m.end(3):]):
            return as_chapter(header,m[1],int(ro._number(m[2])),'numbered_subtitle')
    if m:=_SPAN.fullmatch(short):
        if int(m[2])<=int(m[3])and good(m[1]):
            form=header+m[1]+' '+m[2]+'-'+m[3]+'话'
            base=ro._parse(form)[0]
            return Claim(form,'span',base,int(m[2]),m[4])
    if m:=_ARC.fullmatch(short):
        return as_chapter(header,m[1],int(m[2]),'arc')
    return None

@lru_cache(maxsize=16384)
def inspect_title(title):
    form,flag=initial(title)
    suggestion=propose(form)
    base,pos,_=ro._parse(form)
    return form,flag,suggestion,base,pos


def resolve(titles):
    forms={}
    why={}
    proposals=defaultdict(list)
    ordinary=defaultdict(set)
    parts=defaultdict(set)
    for t in titles:
        form,reason,c,base,pos=inspect_title(t)
        forms[t]=form
        why[t]=(reason,)if reason else ()
        if c:
            proposals[c.root].append((t,c))
        elif pos[0]==1 and pos[1]<0 and pos[4]==1 and pos[5]==0:
            if pos[-1]in (1,2,3) and pos[3]<0:parts[base].add(pos[-1])
            if pos[3]>0 and not pos[-1]:ordinary[base].add(pos[3])
    for root,group in proposals.items():
        counts=defaultdict(set)
        for t,c in group:
            counts[c.category,c.unit].add(c.slot)
        aliases={c.unit for t,c in group if c.category=='bilingual'}
        for t,c in group:
            mode=c.category
            repeat=len(counts[mode,c.unit])>=2
            regular=ordinary.get(root,set())-{c.slot}
            if mode=='part':
                ok={1,3}.issubset(parts.get(root,set())|counts[mode,c.unit])
            elif mode=='season':
                ok=True
            elif mode in ('bilingual','translator_tail'):
                ok=(repeat or bool(regular)) and (mode!='bilingual' or len(aliases)==1)
            elif mode=='numbered_subtitle':
                ok=repeat or bool(regular)or any(x.category=='span'and x.slot==c.slot+1 for _,x in group)
            elif mode=='span':
                ok=any(x.category=='numbered_subtitle'and x.slot==c.slot-1 for _,x in group)
            else:
                ok=repeat
            if ok:
                forms[t]=c.form
                why[t]+=(mode,)
    return forms,why



_COLLECTION=re.compile(r'(?:总集[篇编]?|合集|合订本|合订版|合本版?)\s*\d{0,3}')
_CONTENTS=re.compile(r'\s*[\(\[]?\s*(?:第\s*)?[0-9]{1,3}(?:\.\d+)?\s*(?:[-~—–至]\s*\d{1,3}(?:\.\d+)?(?:\s*\+\s*\d{1,3}(?:\.\d+)?)?\s*[话章集卷册]?|[话章集卷册])\s*[\)\]]?\s*$')


def compilation_names(title):
    """Only literal stems next to a compilation marker are witnesses.
    A closed range, a volume label or a bilingual repetition may intervene.
    Never trim a stray leading word or digits inside the name.
    """
    author,_,_,body,_=ro._source(title)
    if not author:return set()
    stems=set()
    for chunk in re.split(r'\s*[|︱]\s*',body):
        last=0
        for m in _COLLECTION.finditer(chunk):
            stem=chunk[last:m.start()].strip(_SEP+'♥♡[]()')
            last=m.end()
            if not stem:continue
            stem=_CONTENTS.sub('',stem).strip(_SEP)
            if good(stem):
                stems.add((author,ro._series_title(stem)))
    return stems


def compilation_supported(t,root,candidates):
    author=ro._credit(root)
    names=compilation_names(t)
    if not author or not names:return False
    if (author,ro._series_title(root))in names:return True
    # Two editions can carry the same exact compilation name while the
    # older parser has kept a work attribution in the assigned series.
    return any(other!=t and ro._parse(other)[0]==root and names & compilation_names(other)
               for other in candidates)


def singleton(title):
    natural=ro.name_key(title)
    return ((natural,'',False,natural),'',(),natural)


def rank(titles,members=None):
    originals=list(dict.fromkeys(titles))
    forms,hints=resolve(originals)
    members=None if members is None else [forms.get(t,t)for t in members]
    ranked,_=older.rank(forms.values(),members)
    result={}
    removed=set()
    buckets=defaultdict(list)
    peers=defaultdict(list)
    for text,entry in ranked.items():
        if entry[1]:peers[entry[1]].append(text)
    for t,x in forms.items():
        order,root,pos,natural=ranked[x]
        reason=''
        if root and unusable(root):
            reason='unsafe_parent'
        elif root and pos and pos[0]==6:
            # Do not use containment to infer compilation membership.
            # Preserve genuine spelling/arc corrections that were established
            # before compilation handling, and exact series suffix variants.
            printed=ro._parse(x)[0]
            a,b=ro._series_title(printed),ro._series_title(root)
            if (a and b and a!=b and (a in b or b in a)
                    and not compilation_supported(x,root,peers[root])):
                reason='compilation_guard'
        if reason:
            result[t]=singleton(t)
            hints[t]+=(reason,)
            removed.add(root)
            continue
        if root:buckets[root].append(t)
        if root and 'span'in hints[t] and pos[5] and not pos[6]:
            letter=inspect_title(t)[2].unit
            pos=pos[:-1]+(ro._PARTS[letter],)
        if t!=x:
            natural=ro.name_key(t)
            if not root:
                order=(order[:3]+(natural,)if order[1]else(natural,'',False,natural))
        result[t]=(order,root,pos,natural)
    for root in removed:
        if len(buckets[root])==1:
            t=buckets[root][0]
            result[t]=singleton(t)
            hints[t]+=('orphan',)
    return result,hints


def reading_keys(titles,*,collection_titles=None):
    return rank(titles,collection_titles)[0]
