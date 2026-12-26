"""Turn displayed source metadata into reviewable album candidates. No network I/O."""
from __future__ import annotations

import math
import re
import unicodedata
from dataclasses import dataclass
from urllib.parse import urlsplit

DIRECT_MIN = 45
TITLE_MIN = 50
MAX_QUERIES = 3
MAX_MATCHES = 5
TITLE_SOURCES = {'ehentai': 'E-Hentai', 'nhentai': 'NHentai', 'panda': 'Panda', 'manhuacat': '漫画猫'}


@dataclass(frozen=True)
class Match:
    code: str
    title: str
    score: float  # Image similarity at the source, never a JM title confidence.
    chapters: int = 0  # Unverified hits are never eligible for import.
    origin: str = ''
    chapter: int | None = 0  # One-based catalog position, 0 if unknown, None on conflicting source data.
    chapter_id: str = ''


@dataclass(frozen=True)
class TitleHint:
    titles: tuple[str, ...]
    source: str
    score: float


@dataclass(frozen=True)
class Result:
    matches: tuple[Match, ...] = ()
    titles: tuple[str, ...] = ()  # Only titles suitable for JM lookup, original first.
    score: float = 0
    partial: bool = False
    warning: str = ''
    cached: bool = False
    source: str = ''
    alternatives: tuple[TitleHint, ...] = ()
    illustration: str = ''  # Optional display text only. Never a JM query.

    @property
    def source_name(self):
        return TITLE_SOURCES.get(self.source, 'E-Hentai')


def album_id(value):
    code = str(value)
    return code if re.fullmatch(r'[1-9][0-9]{2,9}', code) else ''


def display(value):
    if not isinstance(value, str):
        return ''
    # Avoid embedded newlines, direction overrides and control characters in review rows.
    return ' '.join(''.join(ch if ch.isprintable() else ' ' for ch in value[:512]).split())


def _jm_code(segment, source):
    # An album or photo ID is a catalog lookup key, never directly importable.
    ids = [album_id(v) for v in (segment.get('external_id'), source.get('id'))
           if v is not None and v != '']
    for url in (segment.get('source_url'), source.get('url')):
        if not url:
            continue
        try:
            path = urlsplit(str(url)).path
        except ValueError:
            return ''
        album = re.fullmatch(r'/(?:album|photo)/([0-9]+)(?:/.*)?', path)
        if not album:
            return ''
        ids.append(album_id(album[1]))
    return ids[0] if len(set(ids)) == 1 else ''


def _chapter_hint(segment, meta):
    """SoutuBot's chapter URL and its page number describe different things."""
    facts = _mapping(meta.get('facts'))
    numbers = {str(n) for n in (segment.get('chapter_no'), facts.get('chapter')) if n not in (None, '')}
    if len(numbers) > 1:
        return None
    value = next(iter(numbers), '')
    number = int(value) if re.fullmatch('[1-9][0-9]{0,6}', value) else 0
    link = segment.get('chapter_url')
    try:
        path = urlsplit(str(link or segment.get('source_url') or '')).path
    except ValueError:
        return None
    photo = re.fullmatch(r'/photo/([1-9][0-9]{2,9})(?:/.*)?', path)
    if link and not photo:
        return None
    return number, photo[1] if photo else ''


def resolve_catalog(hit, album, *, from_title=False):
    """JM can echo the requested chapter as album.id. Check actual catalog membership."""
    episodes = album.episode_list
    if not episodes:
        return None
    try:
        ordered = sorted((int(ep[1]), album_id(ep[0])) for ep in episodes)
    except (IndexError, ValueError, TypeError):
        return None
    members = {code for _, code in ordered}
    if (ordered[0][0] not in (0, 1) or album_id(album.id) not in (hit.code, ordered[0][1])
            or hit.code not in members or '' in members or len(members) != len(ordered)
            or len({index for index, _ in ordered}) != len(ordered)):
        return None
    codes = [code for _, code in ordered]
    first = codes[0]
    chapter, chapter_id = 0, ''
    if len(codes) > 1 and not from_title and hit.chapter is not None:
        # An album URL alone does not prove that the image is in the first chapter.
        # Some direct hits use a later chapter ID instead of a series ID.
        ref = hit.chapter_id or (hit.code if hit.code != first else '')
        if ref in members:
            position = codes.index(ref) + 1
            if not hit.chapter or hit.chapter == position:
                chapter, chapter_id = position, ref
        elif not ref and 0 < hit.chapter <= len(codes):
            chapter, chapter_id = hit.chapter, codes[hit.chapter - 1]
    return Match(first, display(album.name) or hit.title, hit.score, len(members),
                 hit.code, chapter, chapter_id), members


def _mapping(value):
    return value if isinstance(value, dict) else {}


def parse_results(payload):
    data = _mapping(payload)
    if data.get('status', 'ok') != 'ok' or not isinstance(data.get('results'), list):
        raise ValueError('Bad search response')
    best = {}
    candidates = []
    pixiv_score, illustration = 0, ''
    valid = False
    for hit in data['results']:
        segments = _mapping(hit).get('path_segments')
        if not isinstance(segments, list):
            continue
        try:
            value = float(hit.get('score'))
        except (ValueError, TypeError, OverflowError):
            continue
        if not math.isfinite(value) or not 0 <= value <= 100:
            continue
        valid = True
        if value < DIRECT_MIN:
            continue
        for item in segments:
            segment = _mapping(item)
            meta = _mapping(segment.get('metadata'))
            source = _mapping(meta.get('source'))
            key = segment.get('source_key') or source.get('key')
            if source.get('key') and key != source['key']:
                continue
            info = _mapping(meta.get('title'))
            original = display(info.get('japanese_or_alias'))
            primary = display(info.get('primary'))
            if key == 'jmcomic':
                code = _jm_code(segment, source)
                if code and (code not in best or value > best[code].score):
                    number, chapter_id = _chapter_hint(segment, meta) or (None, '')
                    best[code] = Match(code, primary or original, value,
                                       chapter=number, chapter_id=chapter_id)
            elif key == 'pixiv' and value >= TITLE_MIN and value > pixiv_score:
                pixiv_score, illustration = value, primary or original
            elif isinstance(key, str) and key in TITLE_SOURCES and value >= TITLE_MIN:
                titles = _names(original, primary)
                if titles:
                    candidates.append(TitleHint(titles, key, value))
    if data['results'] and not valid:
        raise ValueError('Missing result fields')
    partial = bool(data.get('partial'))
    if best:
        ordered = sorted(best.values(), key=lambda match: -match.score)
        return Result(tuple(ordered[:MAX_MATCHES]), partial=partial)
    grouped = _group_titles(candidates)
    if pixiv_score and (not grouped or pixiv_score >= grouped[0].score):
        return Result(source='pixiv', score=pixiv_score, illustration=illustration, partial=partial)
    if not grouped:
        return Result(partial=partial)
    first = grouped[0]
    return Result(titles=first.titles, source=first.source, score=first.score,
                  alternatives=tuple(grouped[1:]), partial=partial)


def _names(original, primary):
    # NH may join the romanized and translated names with a vertical bar.
    names = []
    for value in (original, primary):
        parts = [part.strip() for part in re.split(r'[|｜]', value) if part.strip()]
        parts.sort(key=lambda part: not re.search(r'[ぁ-ヿ一-鿿]', _clean(part)))
        names.extend(parts)
    return tuple(dict.fromkeys(names))[:6]


def _group_titles(candidates):
    # Merge translated copies sharing the same normalized title. Retain volume numbers.
    groups = {}
    for hint in sorted(candidates, key=lambda item: -item.score):
        term = next(queries(hint.titles), None)
        if term is None:
            continue
        key = _key(_clean(hint.titles[0]))
        if len(key) < 3:
            key = _key(term)
        if key in groups:
            first = groups[key]
            titles = tuple(dict.fromkeys(first.titles + hint.titles))[:6]
            groups[key] = TitleHint(titles, first.source, first.score)
        elif len(groups) < MAX_QUERIES:
            groups[key] = hint
    return list(groups.values())


def lookup_plan(result):
    """Try one query per work in score order before spending spare attempts on aliases."""
    if not result.titles:
        return {}
    hints = (TitleHint(result.titles, result.source, result.score), *result.alternatives)
    options = [(hint, list(queries(hint.titles))) for hint in hints]
    plan = {}
    for index in range(MAX_QUERIES):
        for hint, terms in options:
            if index < len(terms):
                term = terms[index]
                if term in plan or len(plan) < MAX_QUERIES:
                    plan.setdefault(term, []).append(hint)
    return plan


# Drop release-event, translation, artist and fandom decorations. Keep identifying
# text inside Japanese title quotes and keep volume/fascicle markers intact.
_DECORATIONS = re.compile(r'\[[^][]*\]|\([^()]*\)')
_EDITION = re.compile(r'(?:電子版|电子版|vol(?:ume)?\.?|part|第)\s*([0-9]+)', re.I)
_VARIANTS = str.maketrans('戰會國體畫圖冊學電櫻龍鬥战惡恶爲為', '戦会国体画図册学电桜竜闘戦悪悪为为')
_TRADITIONAL = str.maketrans('悪恶为爲', '惡惡為為')
_CREDIT = re.compile(r'^(?:\s*【[^】]*(?:漢化|汉化|翻譯|翻译|家族社)[^】]*】)+')
_BILINGUAL = re.compile(r'^(.{2,}[ぁ-ヿ一-鿿])\s+[A-Za-z]+(?:\s+[A-Za-z]+)+$')


def _clean(title):
    value = _CREDIT.sub('', title).replace('（', '(').replace('）', ')').replace('［', '[').replace('］', ']')
    for _ in range(3):
        value = _DECORATIONS.sub(' ', value)
    value = re.sub(r'[「」『』【】+|/\\:<>]', ' ', value)
    return ' '.join(value.split()).strip(' -~')


def _key(text):
    text = unicodedata.normalize('NFKC', text).casefold().translate(_VARIANTS).replace('戦斗', '戦闘')
    return ''.join(c for c in text if c.isalnum())


def _main_title(clean):
    # A trailing English translation is an additional clue. Keep numbered editions intact.
    match = _BILINGUAL.fullmatch(clean)
    return match[1] if match and not _editions(clean) else clean


def _terms(title):
    # For a quoted work followed by the kind of book and an edition, search
    # those three fields together. Preserve the original spelling in the query.
    quoted = re.search(r'[「『]([^」』]+)[」』]\s*(.*)', title)
    if quoted:
        first = _clean(quoted[1]).split()
        tail = _clean(quoted[2]).split()
        edition = [t for t in tail if _EDITION.search(unicodedata.normalize('NFKC', t))]
        if first and tail and edition:
            return list(dict.fromkeys((first[0], tail[0], edition[-1])))
    words = _clean(title).split()
    return words if len(words) <= 4 else [words[0], words[1], words[-1]]


def queries(titles):
    """Start with a restrictive intersection. Broaden only after no validated hits."""
    seen = set()
    plans = []
    for title in titles:
        clean = _clean(title)
        main = _main_title(clean)
        if main != clean:
            plans.append(_terms(main))
        plans.append(_terms(title))
        traditional = main.translate(_TRADITIONAL).replace('戦闘', '戰鬥').replace('战斗', '戰鬥')
        if traditional != main:
            plans.append(_terms(traditional))
    for words in plans + [p[:1] for p in plans]:
        if not words:
            continue
        query = words[0] if len(words) == 1 else ' '.join('+' + w for w in words)
        key = _key(query)
        if (query in seen or len(query) > 128 or len(key) < 3 or
                re.fullmatch(r'(?:jm)?\d+', key) or not any(ch.isalpha() for ch in key)):
            continue
        seen.add(query)
        yield query
        if len(seen) == MAX_QUERIES:
            return


def _editions(text):
    return _EDITION.findall(unicodedata.normalize('NFKC', text))


def _contains_title(key, wanted):
    # A bare volume suffix such as " 3" must not match " 30".
    if len(wanted) < 5:
        return False
    if not wanted[-1].isdigit():
        return wanted in key
    return re.search(re.escape(wanted) + r'(?!\d)', key) is not None


def by_title(clue, hits):
    """A successful keyword search alone is insufficient. Check the returned names."""
    clean = [_clean(t) for t in clue.titles]
    wanted = {_key(t) for t in clean if len(_key(t)) >= 3}
    aliases = {_key(_main_title(t)) for t in clean if len(_key(_main_title(t))) >= 3}
    editions = _editions(clean[0])
    ranked = {}
    for number, name in hits:
        code, title = album_id(number), display(name)
        candidate = _clean(title)
        key = _key(candidate)
        if not code or not key or (editions and editions != _editions(candidate)):
            continue
        # Only compare shortened bilingual names by equality, never as broad substrings.
        rank = (3 if key in wanted else 2 if key in aliases or _key(_main_title(candidate)) in wanted
                else 1 if any(_contains_title(key, t) for t in wanted) else 0)
        if rank and (code not in ranked or rank > ranked[code][0]):
            ranked[code] = rank, Match(code, title, clue.score)
    return tuple(m for _, m in sorted(ranked.values(), key=lambda pair: -pair[0])[:MAX_MATCHES])
