"""R8 text normalization, bracket grammar and chapter parsing."""
from functools import lru_cache
from unicodedata import normalize
import re
import reading_order as ro

B=re.compile(r'\[([^\[\]]{1,150})\]')
P=re.compile(r'\(([^()]{1,100})\)')
JP=re.compile('[ぁ-ゖァ-ヺ]')
HAN=re.compile('[一-龥]')
META=re.compile(r'(?i)汉化|漢化|chinese|中国语|中國語|中[文译訳]|翻[译譯訳]|[机機]翻|重嵌|简体|繁體|^mtl$|^english$|^cn$|汉译|[個个]人[譯译]|[譯译]制')
VERSION=re.compile(r'^(?:dl(?:版)?|digital|同人[志誌]|全彩|full colou?r|彩色|修正版|高[清画质]+版?|电子(?:版|书)?|[无無]修正?|无码|去码|decensored|uncensored|カラー化|フルカラー|[0-9]+p|原版|ai generated)$')
SRC=re.compile(r'^(?:c[0-9]{2,3}$|comiket|comitia|comic(?:[ \d]|$)|コミック|[月周]刊|fanbox|twitter|patreon|例大祭|pixiv|fantia|dlsite|週刊|weekly )')
PART=re.compile(r'^(?:第?[0-9一二三四五六七八九十]+[卷话回集章季]?|[上下中前后][编篇卷]?|番外.*|外传|特典.*|总集.*|序章|终章|后日谈.*|完结.*|最终.*|side story.*)$')
TAGS=('作者','译制','版本','来源','篇章','其他')
EXTRA=str.maketrans('【】〔〕〖〗漢譯學會燈記邊鄰處當護變風愛義開頭國與個們驚夢書終職隱雙戀戰為時間貓裏這將來體傳畫後臺',
                    '[][][]汉译学会灯记边邻处当护变风爱义开头国与个们惊梦书终职隐双恋战为时间猫里这将来体传画后台')

def norm(s):
    return ' '.join(normalize('NFKC',s).lower().translate(ro._VARIANTS).translate(EXTRA).split())
def key(s):
    return ''.join(c for c in norm(s)if c.isalnum())
def jp(s):
    return bool(JP.search(s))
def cname(s):
    return len(HAN.findall(s))>=2 and not jp(s)
def stem(base):
    return base[len(ro._credit(base)):].strip()
def author_name(s):
    m=P.search(s)
    return (m[1]if m else s).strip()
def clean_meta(s):
    return ' '.join(B.sub(' ',P.sub(lambda m:' ' if SRC.match(m[1]) or META.search(m[1]) or VERSION.fullmatch(m[1]) else m[0],s)).strip(' :|~-').split())
def plain(s):
    return re.sub(r'\s*[\(（][^()（）]{1,80}[\)）]\s*$','',s.strip()).strip(' ：:~-—')
@lru_cache(maxsize=12000)
def side(s):
    """Return a normalized identity independently for either side of a credit."""
    t=norm(s)
    body,part=ro.chapter_text(t)
    lay=ro._layout(t,body)
    name,pos,sub=ro._parse(t,lay)
    if part is not None and pos[3]>=0:
        pos=pos[:-1]+(part,)
    core=plain(stem(name))
    # Use Arabic numbers preceding subtitles only if an explicit unit is present.
    if pos==ro._PLAIN:
        m=re.match(r'^(.{2,}?)\s*第?\s*([0-9]{1,3})\s*[话章回]\s*[-—:~ ]+.+$',t)
        if m:
            core=m[1].strip()
            pos=pos[:3]+(float(m[2]),)+pos[4:]
    return key(core),pos,lay.branch
def regular(p):
    return p[:3]==(1,-1,1) and 0<=p[3]<1000 and p[4:]==(1,0,0)

from typing import NamedTuple

def _base(text):
    name,pos,branch=side(text)
    stripped=plain(text)
    if pos==ro._PLAIN and stripped!=text:
        root,p,b=side(stripped)
        if regular(p):return root,p,b
    return name,pos,branch

# Narrow grammar. Keep unknown parentheses; only bind a bare number to a
# subtitle if a segment marker makes the boundary explicit.
EXTRA_TAG=re.compile(r'^(?:[0-9]{1,5}\s*(?:p|pp|页|頁|ページ)|(?:dlsite|dl|booth|fanbox|fantia|dmm|fanza|digital|電子|电子)版|無修改|无修改|無修正|无修正|chinsese|原版|高清版|[简簡繁]中)$')
PARTS={'上':1,'前':1,'中':2,'下':3,'后':3}
SEG=r'(?:前[篇编半]|中[篇编]|后[篇编半]|上[篇编半]|下[篇编半]|上|中|下|前|后)'
N=r'(?:[0-9]{1,3}(?:\.[0-9]{1,3})?|[零〇一二两三四五六七八九十百]{1,5})'
BOUND=r'(?<![0-9.])'
SPLIT=re.compile(BOUND+rf'(?:第\s*)?(?P<n>{N})\s*(?P<unit>[话章回集节]?)\s*'
                 rf'(?:[\[(]\s*(?P<part>{SEG})\s*[\])]|(?P<suffix>{SEG})(?=$|[\s:~—\-（(\[]))')
EPISODE=re.compile(BOUND+rf'(?:第\s*)?(?P<n>{N})\s*[话章回集节](?:$|(?=[\s:~—\-（(\[]))')
SPAN=re.compile(BOUND+r'(?:第\s*)?(\d{1,3})\s*[-~至–—]\s*(\d{1,3})(?:\s*[话章节回集])?\s*$')
PAREN_NUM=re.compile(r'(?<!\d)\s*[\[(](?:第\s*)?([0-9]{1,3})\s*[话章节回集]?[\])]\s*$')
# A source field following the episode is separate from the title proper.
SOURCE_SUFFIX=re.compile(r'\s*\(([^()]{1,90})\)\s*$')
NO_AUTHOR={'未知','不明','不详','佚名','匿名','多作者','无名','作者不详','unknown','汉化','其他','合集','na'}
SPECIAL=re.compile(r'番外|特別篇|特别篇|后日谈|短篇集|总集|合订|外传|総集|特典|前传|序章|最終|最终|終章|终章|合集|附录|外伝|extra\b|side\s*story',re.I)

class Side(NamedTuple):
    root:str
    number:float=-1
    part:int=0
    end:int=0
    source:str=''
    blocked:bool=False
    @property
    def pos(self):
        return (1,-1,1,self.number,1,self.end,self.part)
    @property
    def numbered(self):
        return not self.blocked and self.number>=0
    @property
    def slot(self):
        return self.number,self.end,self.part

class Record(NamedTuple):
    author:str
    main:Side
    alias:Side
    conflict:bool=False
    @property
    def pair(self):
        a,b=self.main,self.alias
        return (not self.conflict and bool(self.author) and not a.blocked and not b.blocked and
                not a.end and not b.end and len(a.root)>=3 and len(b.root)>=3 and
                jp(a.root)and cname(b.root) and not SRC.match(b.root) and not META.search(b.root))

ISSUE=re.compile(r'(?:19|20)\d\d年\s*\d{1,2}月[号號](?:\s*vol\.?\s*\d+)?$')
TRIAL=re.compile(r'^(?:試看|试看|試閱|试阅|試し読み|サンプル|sample|preview)$')

def extra(s):
    return bool(EXTRA_TAG.fullmatch(s.strip()) or META.search(s)or VERSION.fullmatch(s)
                or SRC.match(s)or ISSUE.search(s)or TRIAL.fullmatch(s))

def clean(s):
    return ' '.join(P.sub(lambda m:' 'if extra(m[1])else m[0],s).strip(' |:-~').split())

def valid(root):
    return bool(root and not root.isdigit() and not SPECIAL.search(root))

def at(text,match,part=0,end=0,source=''):
    base=text[:match.start()].strip(' ._:—-')
    label=key(base)
    if not valid(label)or re.search(r'(?:\d[.~/至–—-]|第?\d+[卷季部])$',base):return
    n=match['n']if 'n'in match.re.groupindex else match[1]
    if not n.isascii()and not('第'in match[0]or re.search('[话章回集节]',match[0])):return
    return Side(label,ro._number(n),part,end,source)

@lru_cache(maxsize=16000)
def parse_side(text):
    text=re.sub(r'([前中后上下][编篇])[。.!！]+$',r'\1',clean(text))
    if not text:return Side('')
    if SPECIAL.search(text):return Side(key(text),blocked=True)
    # Boundaries must be read before removing parentheses or subtitle text.
    for m in SPLIT.finditer(text):
        part=m['part']or m['suffix']
        if m['suffix'] and part in ('前','后','中')and not m['unit']:continue
        if m['suffix'] and re.search(r'^\s*[天年月日时点]',text[m.end():]):continue
        x=at(text,m,PARTS[part[0]])
        if x:return x
    for m in EPISODE.finditer(text):
        x=at(text,m)
        if x:return x
    source=''
    tail=SOURCE_SUFFIX.search(text)
    if tail and not tail[1].isdigit()and not PART.fullmatch(tail[1]):
        prefix=text[:tail.start()].strip()
        if re.search(r'(?:[0-9]|[话章节回集])\s*$',prefix):
            text=prefix
            source=key(tail[1])
        elif len(key(prefix))>=3 and jp(prefix) and tail[0][:1].isspace() and not re.search(r'[0-9]',tail[1]):
            # Parenthesized attribution on an unnumbered bilingual witness.
            # Keep its value, but never infer a chapter from the attribution.
            source=key(tail[1])
            text=prefix
    # A trailing bracket after a complete range is a category, not its endpoint.
    span_text=re.sub(r'(\d)\s*\[[^][]+\]\s*$',r'\1',text)
    m=SPAN.search(span_text)
    if m and int(m[2])>=int(m[1]):
        x=at(span_text,m,end=int(m[2]),source=source)
        if x:return x
    m=PAREN_NUM.search(text)
    if m:
        x=at(text,m,source=source)
        if x:return x
    name,pos,branch=_base(text)
    if branch or not valid(name):return Side(name,blocked=True)
    if regular(pos):return Side(name,pos[3],source=source)
    if pos[:3]==(1,-1,1) and pos[4:6]==(1,0)and pos[6]in (1,2,3):
        return Side(name,pos[3],pos[6],source=source)
    return Side(name,source=source,blocked=pos!=ro._PLAIN)

def record(author,main,alt):
    author=key(author)
    if len(author)<2 or author in NO_AUTHOR:author=''
    a,b=parse_side(main),parse_side(alt)
    conflict=(bool(alt)and ((a.numbered and b.numbered and a.number!=b.number)
                           or (a.part and b.part and a.part!=b.part)))
    return Record(author,a,b,bool(conflict))

# A person or circle is typically the last bracket before the source name.
# A translation group may also appear before or after the work.
EDITION=re.compile(r'^(?:[中日英韩韓][文語语版]|[无無]修[正改]|[個个]人[嵌译譯]|[机機]翻|[彩黑白]+版|翻譯|抄嵌|扫图|掃圖|高清|流出|翻新|已完结|原档|电子书|[0-9]{1,4}(?:页|頁|p)|(?:dl|dmm|fanbox|booth|fanza|dlsite|digital|pixiv)(?:版)?|繁[体體]|[简簡][体體]|chinese|english|japanese|raw|chinsese|cn|zh|chs|cht|ver\.?\s*[0-9.]+)$')
def tag(s):
    if PART.fullmatch(s):return 'chapter'
    if extra(s) or EDITION.fullmatch(s):return 'note'
    if re.search(r'(?:[漢汉]化組?|[机機]翻|[译譯]制|[翻嵌][译譯]|[汉漢]化|[翻嵌]组|重嵌|[简簡]繁|[掃扫][图圖])',s):return 'note'
    return 'possible'

@lru_cache(maxsize=16384)
def analyze(t):
    text=norm(t)
    fields=list(B.finditer(text))
    credit,_,_,old,other=ro._source(t)
    standard=key(credit)
    if not fields:return record(credit,old,other)
    options=[]
    for i,m in enumerate(fields):
        s=m[1]
        if tag(s)!='possible':continue
        who=key(author_name(s))
        if not who or who in NO_AUTHOR:continue
        end=fields[i+1].start()if i+1<len(fields)else len(text)
        literal=text[m.end():end]
        if len(key(clean(literal)))<2:continue
        options.append(((bool(P.search(s)),who==standard,-i),i,who))
    if not options:
        if credit and tag(credit.strip(' []'))=='possible':
            return record(credit,old,other)
        return record('',old,other)
    _,ix,who=max(options)
    mark=fields[ix]
    right=B.sub(lambda m:' ' if tag(m[1])=='note' else m[0],text[mark.end():])
    return record(who,right,B.sub(' ',text[:mark.start()]))
