"""R8.1 local reading order. Normalize only the temporary parsing view.

The original title remains the record identifier and the last tie breaker.
The frozen R8 parser still owns series, aliases, extras and compilation order.
"""
from collections import defaultdict
from functools import lru_cache
import re
from unicodedata import normalize

import reading_order as ro
import reading_r8 as r8
from r8_fields import analyze, norm

# Only discard complete metadata blocks. Preserve e.g. (Vol.3), (下) and [第2话].
_BLOCK = re.compile(r'(?:\[([^\[\]]{1,120})\]|\(([^()]{1,120})\))$')
_FROM_LANGUAGE = re.compile(r'^\[([^\[\]]{1,32})\]\s*(?=\[[^\[\]]+\]\s*\S)')
_TRANSLATOR = re.compile(r'.{0,26}(?:[机機]翻(?:自校|自修|校对|校對|润色|潤色)?|个人翻译|译制组)')
_LANG = re.compile(r'(?:[英日中韩法德西俄葡](?:语|語|文)?(?:译|訳|版)|英文|英语|日文|日本語|'
                   r'中国[语語]|简中|繁中|english|japanese|eng|en|raw|chs|cht|chinese|中文)')
_REMASTER = re.compile(r'(?:リマスタ(?:ード?)?(?:版)?|remaster(?:ed)?(?: edition)?|重[制製]版)$', re.I)
_EDITION = re.compile(r'(?:(?:dl|dmm|fanza|fanbox|booth|电子|電子|修正|彩色)版|digital|'
                      r'无修正?|無修正?|无修改|無修改|全彩|カラー化|'
                      r'中国(?:翻译|翻訳)|(?:个人)?汉化|.{1,40}汉化组|.{1,32}个人汉化)')
_ISSUE = re.compile(r'(.{2,80}?)\s*(?:(?:vol(?:ume)?|no|issue)\s*[.#:]?\s*\d{1,4}|'
                    r'(?:19|20)\d{2}年\s*\d{1,2}月[号號]|第?\s*\d{1,4}\s*[期号號])$')
# End marks apply only to an actual chapter, volume or part, not to arbitrary titles.
_END_MARK = re.compile(r'(?:[0-9零〇一二两三四五六七八九十百]+\s*[话回章节集卷册]|'
                       r'[前后中上下][编篇半卷]|[\[(][前后上下中](?:编|篇)?[\])]|'
                       r'[\[(](?:第\s*)?\d{1,3}\s*[话回章节集卷册]?[\])]|'
                       r'(?<![0-9])\d{1,3}(?:\.\d{1,4})?~?)\]?$')
_PUNCT = re.compile(r'[。.!?、]+$')
# One missing space before VOL after a CJK title defeats the old \bvol check.
_VOL = re.compile(r'(?:(?<![a-zA-Z])(?i:vol(?:ume)?)|(?<=[a-z])(?:Vol(?:ume)?|VOL(?:UME)?))'
                  r'\s*\.?\s*(\d{1,3})$')
_ARC = re.compile(r'(~[^~\[\]()]{1,80}?[編编篇]\s*\d{1,3})~(?=\]?$)')
_SPACE = re.compile(r'&(?:nbsp|#160|#xa0);', re.I)


def has_slot(s):
    return bool(_END_MARK.search(_PUNCT.sub('', norm(s)).rstrip()))


def publication(s):
    marker = _ISSUE.fullmatch(s)
    if not marker:
        return False
    imprint = marker[1].strip(' .:-')
    return (sum(c.isalpha() for c in imprint) >= 2 and
            not re.search(r'(?:vol(?:ume)?|issue|no)\s*$', imprint) and
            not re.search(r'番外|特典|附录|总集|外传|合订|后日谈|第\d+[话卷章]', imprint))


@lru_cache(maxsize=16384)
def prepare(title):
    text = _SPACE.sub(' ', normalize('NFKC', title)).rstrip()
    reasons = []
    prefix = _FROM_LANGUAGE.match(text)
    if prefix:
        label = norm(prefix[1])
        following = text[prefix.end():]
        # A translation note can resemble an author. Remove it only if
        # the field parser independently credits the following bracket.
        if _LANG.fullmatch(label):
            text = following
            reasons.append('language')
        elif _TRANSLATOR.fullmatch(label):
            credit = ro._source(following)[0]
            if credit and analyze(title).author == r8.key(credit):
                text = following
                reasons.append('translator')
    # Peel a chain only while all its blocks have a known function. Keep the
    # original string if the remaining stem is not structurally marked.
    while m := _BLOCK.search(text):
        label = norm(m[1] or m[2])
        if _LANG.fullmatch(label):
            reasons.append('language')
        elif _REMASTER.fullmatch(label):
            reasons.append('edition')
        elif _EDITION.fullmatch(label):
            pass
        elif publication(label):
            reasons.append('issue')
        else:
            break
        text = text[:m.start()].rstrip()
    # Allow a final unbracketed edition label after an explicit volume/episode.
    edition = _REMASTER.search(text)
    if edition and edition.start() and text[edition.start()-1].isspace():
        prior = text[:edition.start()].rstrip()
        if _VOL.search(prior) or ro._CHAPTER.search(norm(prior)) or ro._VOLUME.search(norm(prior)):
            text = prior
            reasons.append('edition')
    if not reasons and not _PUNCT.search(text) and not _ARC.search(text) and 'vol' not in text.lower():
        return title, ()
    punct = _PUNCT.search(text)
    if punct:
        text = text[:punct.start()].rstrip()
        reasons.append('punctuation')
    if not has_slot(text) or _BLOCK.fullmatch(text):
        return title, ()
    # Keep the arc name. In "Title 5 ~Arc 1~" the outer number wins.
    arc = _ARC.search(text)
    if arc and not has_slot(text[:arc.start()].rstrip()):
        text = _ARC.sub(r'\1', text)
        reasons.append('arc')
    vol = _VOL.search(text)
    if vol and vol.start():
        root = text[:vol.start()].rstrip()
        if root and not root.endswith(('[', '(')) and not re.search(r'\d\s*[-~]\s*$', root):
            resolved = root + ' Vol.' + vol[1]
            if resolved.lower() != text.lower():
                text = resolved
                reasons.append('volume')
    return (text, tuple(dict.fromkeys(reasons))) if reasons else (title, ())


# A spaced bare number needs stronger support than an explicit 第N话.
_INLINE = re.compile(r'(.{2,180}?)\s+([0-9]{1,3}(?:\.[0-9]{1,4})?)(?:\s+|\s*[:—]\s*)(.{2,110})$')
_NOT_SUBTITLE = re.compile(
    r'^(?:[时時点分秒岁歲才人頁页卷集话回章节冊册季期号號]|'
    r'[年月日天周](?:$|[刊前后内间間目份年月日历度週間终末号號記之以]|[. /-])|'
    r'上[篇编卷]|下[篇编卷]|前[编篇]|中[编篇]|后[篇编]|其[一二三]|'
    r'vol|no\.|part\b|ep\b|sp\b|ch\b|chapter\b|p\b|pages?\b|fps\b|mb\b|gb\b|cm\b|mm\b|'
    r'特典|特别|序[篇章]|终[篇章]|番外|整合|外传|后日谈|附录|合集|总集|侧记|'
    r'side story|bonus|extra|season|special|omake|[+~\-–/×])|'
    r'[0-9]|第[一二三四五六七八九十百]+[章回话卷]|[编篇]$')
_TOKEN = re.compile(r'(?<=\s)\d{1,3}(?:\.\d{1,4})?(?=[\s:：—])')
_DIGITS = re.compile(r'\d+(?:\.\d+)?')
_ATTACHED = re.compile(r'([^\d]{3,150})(\d{1,3}(?:\.\d{1,4})?)([^\d\s.~-][^\d]{1,109})$')


@lru_cache(maxsize=16384)
def candidate(title):
    credit, _, _, body, translated = ro._source(title)
    # With no separating spaces, require the same single number in both
    # language fields, plus separate evidence from this author's other books.
    m = _INLINE.fullmatch(body)
    if not m and translated and credit:
        m = _ATTACHED.fullmatch(body)
    if not m or ro._parse(title)[1] != ro._PLAIN:
        return None
    root, raw, note = m.groups()
    if translated and (_DIGITS.findall(translated) != [raw] or _DIGITS.findall(body) != [raw]):
        return None
    note = norm(note).strip(' :-—~')
    if (len(ro._subtitle_key(root)) < 2 or len(note) < 2 or not note[0].isalpha()
            or _NOT_SUBTITLE.search(note) or any(x in root for x in '[]()')
            or re.search(r'(?:第|\bvol\.?|\bno\.?|[卷季~\-/#])$', root)
            or re.search(r'番外|外传|总集|后日谈|特典|附录', norm(root))):
        return None
    normalized = normalize('NFKC', title)
    tokens = _DIGITS if translated else _TOKEN
    hits = [n for n in tokens.finditer(normalized) if n[0] == raw]
    if len(hits) != (2 if translated else 1):
        return None
    hit = hits[-1]
    rewritten = normalized[:hit.start()] + '第' + raw + '话:' + normalized[hit.end():].lstrip(' —:')
    base, pos, _ = ro._parse(rewritten)
    if (base != credit + root or pos != (1, -1, 1, float(raw), 1, 0, 0)
            or ro._layout(rewritten).branch):
        return None
    return base, rewritten, float(raw)


def resolve(titles):
    forms = {}
    hints = {}
    wanted = defaultdict(list)
    for title in titles:
        forms[title], hints[title] = prepare(title)
        if proposal := candidate(forms[title]):
            base, rewritten, number = proposal
            wanted[base].append((title, rewritten, number))
    if wanted:
        # Only pre-existing independent episodes can support a proposal.
        # A candidate must never create the evidence for a second one.
        proof = defaultdict(set)
        for text in forms.values():
            base, pos, _ = ro._parse(text)
            if (base in wanted and pos[:3] == (1, -1, 1) and 0 <= pos[3] < 1000
                    and pos[4:6] == (1, 0) and not ro._layout(text).branch
                    and not analyze(text).conflict):
                proof[base].add(pos[3])
        for base, items in wanted.items():
            for title, rewritten, number in items:
                # A credited 9.5 also confirms a matching 9. Never use a
                # single uncredited peer as the sole evidence.
                half = ro._credit(base) and number.is_integer() and number + .5 in proof[base]
                if len(proof[base]) >= 2 or half:
                    forms[title] = rewritten
                    hints[title] += ('subtitle',)
    return forms, hints


def rank(titles, members=None):
    """Return the sorting keys and the reasons for each temporary normalization."""
    forms, hints = resolve(dict.fromkeys(titles))
    normalized = None if members is None else [forms.get(t, t) for t in members]
    _, ranked, _ = r8.rank(forms.values(), normalized)
    result = {}
    for title, text in forms.items():
        order, base, position, original = ranked[text]
        if text != title:
            original = ro.name_key(title)
            if not base:
                # Never reorder unrelated singletons by their temporary spelling.
                order = ((order[0], order[1], order[2], original) if order[1]
                         else (original, '', False, original))
        result[title] = order, base, position, original
    return result, hints


def reading_keys(titles, *, collection_titles=None):
    return rank(titles, collection_titles)[0]
