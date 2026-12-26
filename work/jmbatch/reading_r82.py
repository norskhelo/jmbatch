"""R8.2: conservative metadata handling and local, same-author episode evidence.

Only the temporary spelling used by the parser can change. A proposed alias
is never used to validate another proposal. No dictionary of works, site
identifiers, source metadata, model weights or approximate matching is used.
"""
from collections import defaultdict
from functools import lru_cache
from typing import NamedTuple
from unicodedata import normalize
import re

import reading_order as ro
import reading_r81 as prior
from r8_fields import analyze, norm, key, SPECIAL, PART, tag


# Review whole bracketed fields. "机器翻译" can occur in a longer disclaimer.
_TRANSLATION = re.compile(
    r'(?:.{0,30}(?:[機机](?:器)?(?:翻[译訳]?|[译訳])|ai翻[译訳])[^()[\]]{0,32}|'
    r'(?:中文|中国[語语]|简体中文?|繁[体體]中文?|中[译訳])(?:翻[译訳]|[译訳]制|汉化))')
_FRONT = re.compile(r'^\[([^\[\]]{1,65})\]\s*(?=\[[^\[\]]{1,90}\]\s*\S)')
_BRACKETS = str.maketrans('【】〔〕〖〗', '[][][]')
_GUARD = re.compile(
    r'\d|(?:第?[一二三四五六七八九十百]+[话章卷回部册])|'
    r'前半|后半|[上下前中后终完][编篇卷]|[篇编集卷部季]$|'
    r'再录|完结|续作|合本|整合|扉页|幕间|附录|番外|漫画版|外伝|おまけ|特別|'
    r'^(?:sp|ex|extra|vol(?:ume)?|ep|chapter|season|part|bonus|special|side story|omake)\b')
# Limit codes to a final, separate identifier with an explicit separator.
# A number by itself after the title (e.g. "Series C-ori01") is not a repeat.
_CODE = re.compile(r'(?<=[0-9话章回集])\s+([a-z]{1,4})[-_]([a-z]{2,9})[._-]?([0-9]{1,5})$')
_RESERVED = frozenset('ch chapter ep episode vol volume season ver version part pt extra sp ex bonus book side file'.split())


class Proposal(NamedTuple):
    form: str
    reason: str
    series: tuple[str, str]
    number: float


@lru_cache(maxsize=16384)
def ordinary(title):
    """A literal author, main title and one ordinary chapter, without volume/arc conflict."""
    rec = analyze(title)
    s = rec.main
    if (not rec.author or rec.conflict or not s.numbered or s.end or s.part
            or not 0 < s.number < 1000 or len(s.root) < 2 or s.root.isdigit()):
        return None
    credit = ro._source(title)[0]
    if not credit or key(credit) != rec.author:
        return None
    _, pos, _ = ro._parse(title)
    if pos[:3] != (1, -1, 1) or pos[4:] != (1, 0, 0) or ro._layout(title).branch:
        return None
    if pos[3] >= 0 and pos[3] != s.number:
        return None
    return (rec.author, s.root), s.number


def metadata(s):
    """Separate explicit notes from a possible work tag, retaining all marked specials."""
    if PART.fullmatch(s) or SPECIAL.search(s):
        return ''
    if _TRANSLATION.fullmatch(s):
        return 'translation'
    if prior._LANG.fullmatch(s) or prior._EDITION.fullmatch(s) or tag(s) == 'note':
        return 'note'
    return ''


def parse_tags(title):
    text = normalize('NFKC', title).translate(_BRACKETS).strip()
    flags = []
    lead = _FRONT.match(text)
    if lead and metadata(norm(lead[1])) == 'translation':
        after = text[lead.end():]
        credit = ro._source(after)[0]
        # Keep the full real credit; never treat a solitary note as a second signer.
        if credit and key(credit) == analyze(text).author and tag(norm(credit[1:-2])) == 'possible':
            flags.append('credit')
            text = after

    # A translation label after a chapter can hide the boundary of a volume
    # ("NameVol.4 [中文翻译]"). Resolve it before calling the R8.1 volume grammar.
    body = text
    trailing = []
    while m := prior._BLOCK.search(body):
        label = norm(m[1] or m[2])
        kind = metadata(label)
        if not kind:
            break
        trailing.append(kind)
        body = body[:m.start()].rstrip()
    if 'translation' in trailing and prior.has_slot(body) and not m and ro._source(body)[0]:
        flags.append('translation')
        text = body
    if flags and (not prior.has_slot(body) or not ro._source(body)[0]):
        flags.clear()
        text = title
    clean = text if flags else title
    # A single opaque square-bracket source between an episode and a known
    # tag needs additional support from the other books. No blind stripping.
    if trailing and m and m[1]:
        source = norm(m[1])
        head = body[:m.start()].rstrip()
        if (len(key(source)) >= 2 and not _GUARD.search(source) and not SPECIAL.search(source)
                and not PART.fullmatch(source) and not prior._BLOCK.search(head)
                and prior.has_slot(head)):
            return clean, tuple(flags), head
    return clean, tuple(flags), None

# A final parenthesis can be truncated by a site or followed by the localized
# work name. Only accept these variants *inside* a well supported sequence.
_WRAPPED = re.compile(r'\[([^\[\]]{3,155})\]')
_ATTRIBUTION = re.compile(r'(.{3,120}?)\s+\(([^()[\]]{2,95})(?:\)([^()[\]]{0,64}))?')
_PREFIX_LANG = re.compile(r'^\[(?:中|英|日|汉化|中文|英译)\]\s*')
_FRONT_NOTE = re.compile(r'(?:\([^()]{1,65}\)|\[[^\[\]]{1,65}\])')
_ROMAN_TAIL = re.compile(r'(.{3,105})\s+([ivxl]{1,10})')
_ROMAN_GRAMMAR = re.compile(r'(?:xl|l?x{0,3})(?:ix|iv|v?i{0,3})')
_ROMAN_UNITS = {'i':1,'v':5,'x':10,'l':50}


def other_edition(header, body):
    wrapped = _WRAPPED.fullmatch(body)
    if wrapped:
        body = wrapped[1].strip()
    prefix = _PREFIX_LANG.match(norm(body))
    if prefix:
        body = _PREFIX_LANG.sub('', body, count=1)
    suffix = _ATTRIBUTION.fullmatch(body)
    if suffix:
        info = norm(suffix[2] + ' ' + (suffix[3] or ''))
        if _GUARD.search(info) or PART.fullmatch(info) or SPECIAL.search(info):
            return None
        body = suffix[1].rstrip()
    roman = _ROMAN_TAIL.fullmatch(body)
    if roman and _ROMAN_GRAMMAR.fullmatch(roman[2]) and not prefix:
        raw = roman[2]
        values = [_ROMAN_UNITS[c] for c in raw]+[0]
        n = sum(x if x>=y else -x for x,y in zip(values,values[1:]))
        body = roman[1]+' 第'+str(n)+'话'
        reason = 'roman'
    elif prefix and suffix and suffix[3] == '':
        reason = 'leading_tag'
    elif suffix and suffix[3] != '' and not prefix:
        reason = 'trailing_source'
    else:
        return None
    form = header+body
    evidence = ordinary(form)
    if evidence and len(evidence[0][1]) >= 4:
        return Proposal(form, reason, *evidence)
    return None


def propose(title, source):
    prepared = prior.prepare(title)[0]
    if source:
        visible = prior.prepare(source)[0]
        evidence = ordinary(visible)
        if evidence and not analyze(title).conflict:
            return Proposal(visible, 'work_tag', *evidence)
    credit, circle, fragment, body, localized = ro._source(prepared)
    if not credit or fragment or SPECIAL.search(norm(body)):
        return None
    author = credit[1:-2]
    if len(key(author)) < 2 or analyze(prepared).author != key(author):
        return None
    header = f'[{circle} ({author})] ' if circle else credit
    if not localized or _FRONT_NOTE.fullmatch(localized):
        variant = other_edition(header, body)
        if variant:
            return variant
    if localized:
        return None
    if body.startswith(author + ' '):
        # Match a whole repeated author token only, not an author embedded
        # in a longer title. Do not compare the spelling to other authors.
        form = header + body[len(author):].strip()
        evidence = ordinary(form)
        if evidence and len(evidence[0][1]) >= 3:
            return Proposal(form, 'repeat_author', *evidence)
    code = _CODE.search(body)
    if code and not _RESERVED.intersection(code.groups()[:2]):
        form = header + body[:code.start()].rstrip()
        evidence = ordinary(form)
        if evidence and evidence[1] == int(code[3]):
            return Proposal(form, 'repeat_code', *evidence)
    return None


@lru_cache(maxsize=12000)
def parse(title):
    clean, flags, source = parse_tags(title)
    return clean, flags, propose(clean, source)


def resolve(titles):
    forms, hints = {}, {}
    pending = defaultdict(list)
    targets = set()
    for title in titles:
        clean, flags, proposal = parse(title)
        forms[title], hints[title] = clean, flags
        if proposal:
            pending[proposal.series, proposal.reason].append((title, proposal))
            targets.add(proposal.series)
    if not pending:
        return forms, hints

    # Evidence is limited to visible titles. A different folder cannot
    # change the result, even when the folder supplies collection metadata.
    proof = defaultdict(set)
    for title, clean in forms.items():
        if parse(title)[2]:
            continue
        evidence = ordinary(prior.prepare(clean)[0])
        if evidence and evidence[0] in targets:
            proof[evidence[0]].add(evidence[1])
    for (series, reason), group in pending.items():
        peers = proof.get(series)
        if not peers:
            continue
        numbers = {p.number for _,p in group}
        if reason == 'roman':
            # Multiple distinct, valid Roman indices plus existing decimal
            # chapters are necessary. Never guess from one isolated suffix.
            if len(numbers)<2 or len(peers)<3:
                continue
        if reason == 'repeat_author':
            # Require a continuous transition to a literal run. Two
            # overlapping lists may be different works with similar titles.
            if (numbers & peers or not (max(numbers)+1 == min(peers) or max(peers)+1 == min(numbers))):
                continue
        for title, p in group:
            neighbor = p.number-1 in peers or p.number+1 in peers
            if reason in ('trailing_source', 'leading_tag'):
                if len(peers)<3 or not min(peers)<p.number<max(peers):
                    continue
                if not neighbor and p.number-2 not in peers and p.number+2 not in peers:
                    continue
            if reason == 'repeat_code' and not neighbor:
                continue
            if reason == 'work_tag' and not (neighbor or len(peers - {p.number}) >= 2):
                continue
            forms[title] = p.form
            hints[title] += (reason,)
    return forms, hints


def rank(titles, members=None):
    """Return original title keys and R8.2-only normalization explanations."""
    forms, hints = resolve(dict.fromkeys(titles))
    scope = None if members is None else [forms.get(t,t) for t in members]
    ranked, _ = prior.rank(forms.values(), scope)
    keys = {}
    for title, form in forms.items():
        order, root, position, natural = ranked[form]
        if title != form:
            natural = ro.name_key(title)
            if not root:
                order = (order[:3]+(natural,) if order[1] else (natural,'',False,natural))
        keys[title] = order, root, position, natural
    return keys, hints


def reading_keys(titles, *, collection_titles=None):
    return rank(titles, collection_titles)[0]
