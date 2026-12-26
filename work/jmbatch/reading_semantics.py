"""Desktop reading trial. Pure rules plus optional offline HanLP evidence."""
from collections import defaultdict
from dataclasses import dataclass
from functools import lru_cache
import re


# The R6 parser normalizes the author and removes known credits before this pass.
_SPACES = re.compile(r'&(?:nbsp|#160|#xa0);')
_EDITION = re.compile(
    r'[\[(](?:修正版|修订版|修正済み|电子限定|電子限定|电子版|電子版|特典付き|特典付|加筆修正版)[\])]')
_FIXED = re.compile(r'(.{2,160}?) +([0-9]{1,4}) +((?:19|20)[0-9]{2}|[0-9]{3,4}p)$')
_MARK = re.compile(r'第 *[0-9零〇一二两三四五六七八九十百千]{1,8}(?:\.[0-9]{1,6})? *[话回章节集]')
_PART = re.compile(r'(?:part\.? *|その *|其(?:之)? *)([0-9]{1,3}|viii|vii|vi|iv|ix|iii|ii|i|v|x|[一二三四五六七八九十])$')
_ROMAN = ('i', 'ii', 'iii', 'iv', 'v', 'vi', 'vii', 'viii', 'ix', 'x')
_SECONDARY = re.compile(r'(?:幕间|幕間|间章|interlude) *([0-9]{0,3})$')
_SUFFIX = re.compile(r'(?<![a-z])(?:extra|special|bonus|omake|gaiden|sp(?= *[0-9])|ex(?= *[0-9])) *([0-9]{0,4})$')
_BONUS = re.compile(r'(特别番外编|特别番外篇|おまけ漫画|おまけ|オマケ|小剧场|小劇場)(?= *(?:[0-9]{0,4}|[前中后][编篇])[)\]]?$)')
_FRAGMENT = re.compile(r'(?:^|[-—]) *([^-—]{2,80}?) *fragment *[-—]?$')
_PAIRS = ('前半+后半', '前半+後半', '前半・后半', '前半/后半')
# Only these exact labels may be peeled off after a chapter marker.
_PART_LABELS = {'前半': '前编', '后半': '后编', '上半': '前编', '下半': '后编',
                '其一': '前编', '其二': '中编'}
_ALIAS = {'外伝': '外传',
          '完结编': '完结篇', '再録集': '总集篇', '再录集': '总集篇',
          'あとがき': '后记', 'afterword': '后记', 'after story': '后日谈',
          '付録': '附录', '付录': '附录'}
_ALIAS_PATTERN = re.compile(
    r'(' + '|'.join(map(re.escape, sorted(_ALIAS, key=len, reverse=True))) +
    r')(?= *(?:第? *[0-9一二三四五六七八九十]{0,6}[话回章]?|前编|中编|后编) *[)\]]? *$)')
_EPILOGUE = re.compile(r'后日[譚谭](?=$|[ :()—\[\]-]|第?[0-9零〇一二三四五六七八九十])')


def fixed_numbers(sources):
    """Ignore a repeated year/resolution only with three distinct preceding numbers."""
    groups = defaultdict(list)
    for title, (author, _, _, text, _) in sources.items():
        match = _FIXED.fullmatch(text)
        if match:
            root, chapter, fixed = match.groups()
            if int(chapter) < 1000:
                groups[author, root, fixed].append((title, int(chapter)))
    return {title: f'{root} 第{n}话' for (_, root, _), rows in groups.items()
            if len({n for _, n in rows}) >= 3 for title, n in rows}


def _alias(match):
    word = match[1]
    prev = match.string[match.start()-1:match.start()]
    if word.isascii() and prev.isascii() and prev.isalpha():
        return word
    return _ALIAS[word]


@lru_cache(maxsize=4096)
def chapter_text(body):
    """Retain a primary number before looking for a part, special or edition."""
    text = ' '.join(_EDITION.sub(' ', _SPACES.sub(' ', body)).split()).strip(' |')
    if text.startswith('[') and text.count('[') == 1 and text.endswith(']'):
        text = text[1:-1].strip()
    text = _ALIAS_PATTERN.sub(_alias, _EPILOGUE.sub('后日谈', text))
    text = _BONUS.sub('番外', text)
    extra = _SUFFIX.search(text)
    if extra:
        text = text[:extra.start()].rstrip() + ' 番外' + extra[1]
    marker = _MARK.search(text)
    if marker and text[:marker.start()].rstrip().endswith('后日谈'):
        return text, None  # The episode belongs to the epilogue. Preserve its own syntax.
    if not marker or marker.end() == len(text):
        for label in ('前半', '后半'):
            if text.endswith(' ' + label) and not text.endswith(_PAIRS):
                return text[:-len(label)] + _PART_LABELS[label], None
        return text, None
    head = text[:marker.end()]
    suffix = text[marker.end():].strip(' :_-—·[]()「」')
    if not suffix or suffix in _PAIRS:
        return head, None
    if suffix in _PART_LABELS:
        return head + ' ' + _PART_LABELS[suffix], None
    if m := _PART.fullmatch(suffix):
        raw = m[1]
        if raw in _ROMAN:
            n = _ROMAN.index(raw) + 1
        elif raw.isdecimal():
            n = int(raw)
        else:
            n = '一二三四五六七八九十'.index(raw) + 1
        return head, n
    if m := _SECONDARY.fullmatch(suffix):
        return head + ' 番外' + m[1], None
    # NFKC expands circled numbers. Only a single, attached sub-number is safe.
    if text[marker.end():] == suffix and re.fullmatch('[1-9]', suffix):
        return head, int(suffix)
    # Keep the existing syntax for ranges, chapter-scoped labels and subtitles.
    # Don't let a free-text subtitle become the series or steal the chapter number.
    if (text[marker.end()] in ' ([' and not _MARK.search(suffix)
            and not suffix.startswith(('~', '番外', '特别', '特典', '附录', '外传', '后日谈',
                                       '后记', 'side story', 'sidestory', '闲话', '总集', '合集',
                                       '前编', '中编', '后编', '终编', '完结篇', '前篇', '中篇',
                                       '后篇', '终篇', '续篇', '续编', '上', '下', '中', '终章',
                                       '最终', '序章', 'epilogue', 'prologue'))):
        return head + ':' + suffix, None
    return text, None


def names_by_author(parsed, credit):
    groups = defaultdict(set)
    for base, _, _ in parsed.values():
        author = credit(base)
        if author and len(base) >= len(author)+2:
            groups[author].add(base[len(author):])
    return groups


@dataclass
class Evidence:
    """No libraries, model loading, or network calls in the interactive sorter."""
    tokens: dict
    similarity: dict | None

    def agrees(self, a, b):
        # Stricter than topical resemblance. Models can score translations
        # asymmetrically. Compare both directions and require lexical support.
        left, right = self.tokens.get(a, ()), self.tokens.get(b, ())
        if self.similarity is None:
            return bool(left and right) and ''.join(left) == ''.join(right)
        common = set(left).intersection(right)
        overlap = sum(len(t) for t in common if any(c.isalnum() for c in t))
        return (overlap >= 4 and overlap >= .65 * max(len(a), len(b))
                and min(self.similarity.get((a, b), 0), self.similarity.get((b, a), 0)) >= .82)


def _similar_series(parsed, branches, credit, evidence):
    """Join only a unique pair of adjacent, non-overlapping runs by the same author."""
    runs = defaultdict(set)
    for title, (base, pos, _) in parsed.items():
        author = credit(base)
        if (author and not branches[title] and pos[:3] == (1, -1, 1)
                and pos[3] >= 0 and pos[4:] == (1, 0, 0)):
            runs[base].add(pos[3])
    peers = defaultdict(set)
    for author, names in names_by_author(parsed, credit).items():
        names = sorted(n for n in names if author+n in runs and len(n) >= 5)
        for i, a in enumerate(names):
            for b in names[i+1:]:
                left, right = runs[author+a], runs[author+b]
                if (len(left | right) >= 3 and left.isdisjoint(right)
                        and (max(left)+1 == min(right) or max(right)+1 == min(left))
                        and evidence.agrees(a, b)):
                    peers[author+a].add(author+b)
                    peers[author+b].add(author+a)
    links = {}
    for a, candidates in peers.items():
        if len(candidates) == 1:
            b = next(iter(candidates))
            if len(peers[b]) == 1 and min(runs[b]) < min(runs[a]):
                links[a] = b
    for title, (base, pos, sub) in parsed.items():
        if base in links:
            parsed[title] = links[base], pos, sub


def attach_related(parsed, branches, credit, source, evidence):
    if evidence is not None:
        _similar_series(parsed, branches, credit, evidence)
    # Fragment alone is ambiguous. Match the intact title between dashes
    # against a single established run. Different translations must agree.
    series = defaultdict(set)
    for base, pos, _ in parsed.values():
        if credit(base) and (pos[1] >= 0 or pos[3] >= 0):
            series[base].add((pos[1], pos[3]))
    numbered = {base for t, (base, pos, _) in parsed.items()
                if not branches[t] and pos[3] >= 0 and pos[4] == 1}
    for title, (base, pos, sub) in parsed.items():
        # A standalone conclusion follows a numbered run. Inside a named arc
        # or attached to a chapter, it is still a part within that scope.
        if pos == (1, -1, 1, -1, 1, 0, 4) and not branches[title] and base in numbered:
            parsed[title] = base, (2, -1, 1, -1, 1, 0, 0), sub
            continue
        if pos != (1, -1, 1, -1, 1, 0, 0):
            continue
        author = credit(base)
        if not author:
            continue
        _, _, _, body, alias = source(title)
        match = _FRAGMENT.search(body)
        if not match:
            continue
        target = author + match[1].strip()
        other = _FRAGMENT.search(alias)
        if other and not other[1].strip().endswith(match[1].strip()):
            continue
        if len(series.get(target, ())) >= 2:
            parsed[title] = target, (4, -1, 1, -1, 1, 0, 0), sub


def place_after(keys, after):
    """Optional local overrides by title. Ignore missing targets, reject cycles."""
    children = defaultdict(list)
    assigned = set()
    order = sorted(keys, key=keys.get)
    for title in order:
        if title in after and after[title] in keys:
            children[after[title]].append(title)
            assigned.add(title)
    if not assigned:
        return keys
    moved = []
    pending = [t for t in reversed(order) if t not in assigned]
    while pending:
        title = pending.pop()
        moved.append(title)
        pending.extend(reversed(children.get(title, ())))
    if len(moved) != len(keys):
        raise ValueError("阅读位置不能循环引用")
    return {title: (((i,),), *keys[title][1:]) for i, title in enumerate(moved)}
