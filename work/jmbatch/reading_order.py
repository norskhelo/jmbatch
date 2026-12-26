"""Library title ordering. R6 is shared with Android. R7 is a desktop trial."""
import re
from functools import lru_cache
from typing import NamedTuple
from unicodedata import normalize

from name_sort import name_key
from reading_semantics import attach_related, chapter_text, fixed_numbers, place_after


_VARIANTS = str.maketrans('話巻後編終傳談錄兩聲記別冊節【】〜總総訂續來臨閑姦続結閒', '话卷后编终传谈录两声记别册节[]~总总订续来临闲奸续结闲')
_TAG = re.compile(r'\[(?:[^\[\]]{0,64}[汉漢]化[^\[\]]{0,24}|中文|chinese|(?:中[国國]|ai)?翻[译譯訳]'
                  r'|[无無]修正|dl版|同人[志誌]|ai generated|digital|全彩|买动漫|フルカラー'
                  r'|ce家族社|(?:禁漫)?去[码碼]|decensored|colorized|カラー化|大更新|更新版|繁[体體]'
                  r'|[^\[\]]{0,48}个人[无無]修(?:正)?|[^\[\]]{0,48}ai翻译)\]'
                  r'|\[[^\[\]]{0,48}上色\](?=\s*\[)'
                  r'|\((?:同人[志誌]|(?:c|例大祭)[0-9]{1,3}|フルカラー|オリジナル|全彩|成年コミック'
                  r'|(?:comic|weekly|コミック) [^()]{1,80}|[^()]{1,32}project'
                  r'|附 *第? *[0-9]+ *[话章回][^()]{0,24})\)')
_CREDIT = re.compile(r'^\[([^\[\]()]+?)(?: *\(([^()\[\]]+)\))?\] *(?=\S)')
_CIRCLE = re.compile(r'\[[^\[\]()]{1,80}\([^()\[\]]{1,80}\)\] *(?=[^\s\[])')
_PIXIV = re.compile(r'\(pixiv *:? *[0-9]+\)(?=\])')
_FRAGMENT = re.compile(r'^([^\[\]() ]{2,32})\)\] +(?=\S)')
_LEAFLET = re.compile(r'(?:[0-9]{1,3} *p *)?リーフレット$')
_INLINE = re.compile(r'([^0-9\s~][0-9]{1,3}) +([^0-9\s].*)$')
_SUBTITLE = re.compile(r'~([^~]+)~(?: *\(([^()~]+)\))?$')
_PLAIN = (1, -1, 1, -1, 1, 0, 0)
_SEP = ' \t·._-—:/|。'
_NUMBER = r'[0-9]{1,8}(?:\.[0-9]{1,6})?'
_ORDINAL = rf'({_NUMBER}|[零〇一二两三四五六七八九十百千]{{1,9}})'
_CHAPTER = re.compile(rf'(?:第 *)?{_ORDINAL} *(?:话|章|回|集|节)$')
_VOLUME = re.compile(rf'(?:第 *)?{_ORDINAL} *(?:卷|册)$|(?:\bvol(?:ume)?)\.? *({_NUMBER})$')
_BARE = re.compile(rf'(?:第 *|# *|(?:\bch(?:apter)?|\bep)\.? *)?({_NUMBER})$')
_PARTS = {word: index for index, names in enumerate((
    '前编 前篇 上篇 上编 上卷 上', '中编 中篇 中卷 中', '后编 后篇 下篇 下编 下卷 下',
    '终编 终篇 完结篇', '续篇 续编 再临 再来'
), 1) for word in names.split()}
_PART = re.compile('(' + '|'.join(_PARTS) + ')$')
_KINDS = {word: index for index, names in enumerate((
    '序章 序幕 序篇 序言 楔子 引子 prologue プロローグ', '',
    '最终话 最终章 最终回 终章 终幕 尾声 大结局 end', '后记 后日谈 epilogue エピローグ',
    '番外篇 番外编 番外 外传 特别篇 特别编 闲话', '特典 附录',
    '总集篇 总集编 总集 合集 合订本 合订版 合本版 合本'
)) for word in names.split()}
_KIND = re.compile('(' + '|'.join(_KINDS) + r')(?: *([0-9]{1,8}))?$')
_SEASON = re.compile(r'^(.+?)(?: *season *|(?<![a-z])s *| *第? *(?=[0-9]{1,3}季))([0-9]{1,3})季?(?![0-9])(.*)$')
_POST = re.compile(r'(?:第)?(?:完结)?后日谈 *(?:第 *)?([零〇一二两三四五六七八九十百千0-9]{1,8})[话章回]?(?=$|[ :(\[—-])')
_SPAN = re.compile(r'(第 *|file *|ch\.? *)?([0-9]{1,6}) *([-~–—至]) *([0-9]{1,6}) *([话章回集节]?)(?: *\([^()]{1,80}\))?$')
_DASH = re.compile(r'^(.+?)(?: *-| *[―—]+) *([^-―—]+?) *(?:[-―—]+|$)$')
_SIDE = re.compile(r' +side *story(?: +|-|$)')
_THEME = re.compile(r' +([^ ]{2,50}[编篇])$')
_PART_END = re.compile(r'(前[编篇]|中[编篇]|后[编篇]|终[编篇]|完结篇|[上下]篇)$')
_SPINOFF = re.compile(r' +闲话(集)?(?:[ -].*)?$')
_DIGITS = dict(zip('零〇一二两三四五六七八九', (0, 0, 1, 2, 2, 3, 4, 5, 6, 7, 8, 9)))
_UNITS = {'十': 10, '百': 100, '千': 1000}


def _number(value):
    if value.isascii():
        return float(value)
    total = digit = 0
    for c in value:
        if c in _UNITS:
            total += (digit or 1) * _UNITS[c]
            digit = 0
        else:
            digit = digit * 10 + _DIGITS[c]
    return total + digit


def _subtitle_key(value):
    return ''.join(ch for ch in value if ch.isalnum())


@lru_cache(maxsize=4096)
def _source(title):
    text = normalize('NFKC', title).lower().translate(_VARIANTS)
    text = ' '.join(_TAG.sub(' ', _PIXIV.sub('', text)).split())
    text = re.sub(r'(?<=[一-龥])ノ(?=[一-龥])', 'の', text)
    # A localized name can precede [circle (author)] original title.
    start = text.find('[')
    circle = _CIRCLE.search(text)
    if circle and start < circle.start() and text[:circle.start()].rstrip().endswith(']'):
        start = circle.start()
    credit = _CREDIT.match(text[start:]) if start >= 0 else None
    if credit:
        name = credit[1].strip()
        if start and (':' in text[:start] or text[start+credit.end()] in '(~'
                      or name in _PARTS or _KIND.fullmatch(name) or _CHAPTER.fullmatch(name)
                      or _VOLUME.fullmatch(name) or _BARE.fullmatch(name)):
            return '', '', '', text, ''
        author = '[' + (credit[2] or credit[1]).strip() + '] '
        return author, name if credit[2] else '', '', text[start + credit.end():], text[:start].strip()
    fragment = _FRAGMENT.match(text)
    if fragment:
        return '', '', fragment[1], text[fragment.end():], ''
    return '', '', '', text, ''


class _Layout(NamedTuple):
    text: str
    branch: str = ''
    season: int = 0
    alias: str = ''
    span: int = 0


@lru_cache(maxsize=4096)
def _layout(title, body=None):
    """Separate explicit branch and season labels before evaluating episode suffixes."""
    author, _, _, text, translated = _source(title)
    if body is not None:
        text = body
    text = text.rstrip('| ')
    if text.startswith('[') and text.count('[') == 1 and text.endswith(']'):
        text = text[1:-1].strip()
    text = re.sub(r'\[([^\[\]]+)\](?= *~)', r' \1', text)
    if ':' in text and _CHAPTER.search(text.split(':', 1)[0]):
        return _Layout(text)
    post = _POST.search(text)
    if post:
        stem = text[:post.start()].rsplit('——', 1)[-1].strip()
        return _Layout(stem + ' 后日谈 第' + post[1] + '话')
    text = re.sub(r'(?:\((再来|再临|续)\)|(?<![继连手存延持陆后])(续))。?$', lambda m: ' ' + (m[1] or m[2]), text)
    if text.endswith(' 续'):
        text = text[:-1] + '续篇'
    text = re.sub(r'\(整合版(?:本)?\)$', ' 总集篇', text)
    season = _SEASON.fullmatch(text)
    if season and int(season[2]):
        root, tail = season[1].strip(), season[3].strip(' :')
        localized = _SEASON.fullmatch(translated)
        alias = localized[1].strip() if localized and int(localized[2]) == int(season[2]) else ''
        episode = _CHAPTER.search(tail) or _BARE.search(tail)
        if tail.startswith(('追加', '预告', '番外', '特典')):
            suffix = ' 番外'
        elif episode:
            suffix = ' 第' + episode[1] + '话'
        else:
            suffix = ' ' + tail if tail in _PARTS or tail in _KINDS else ''
        return _Layout(root + ' 第' + season[2] + '卷' + suffix, season=int(season[2]), alias=alias)
    span = _SPAN.search(text)
    if span and int(span[2]) <= int(span[4]):
        prefix = text[:span.start()]
        plain = span[3] == '-' and prefix.endswith((' ', '。')) and len(span[2]) <= 3
        if (span[1] or span[5] or plain) and not prefix[-1:].isdigit():
            return _Layout(prefix.rstrip() + ' 第' + span[2] + '话', span=int(span[4]))
    if ':' in text and _KIND.search(text.split(':', 1)[0]):
        return _Layout(text)
    if text.endswith('[漫画版]') and '~' in text:
        return _Layout(text.split('~', 1)[0].strip(), '漫画版')
    side = _SIDE.search(text)
    if side:
        return _Layout(text[:side.start()] + ' 番外', text[side.end():].strip(' -'))
    short = _SPINOFF.search(text)
    if short:
        return _Layout(text[:short.start()] + (' 总集篇' if short[1] else ' 闲话'))
    dash = _DASH.fullmatch(re.sub(r' *- *preview *-$', '-', text))
    theme = _THEME.search(text)
    tilde = _SUBTITLE.search(text)
    if dash and (text.endswith(('-', '―', '—')) or '——' in text):
        root, detail = dash[1].strip(), dash[2].strip()
        if ' -' not in text and '―' not in text and '—' not in text and not _PART_END.search(detail):
            return _Layout(text)
    elif tilde and tilde.start() and tilde[1].endswith(('篇', '编')):
        root, detail = text[:tilde.start()].rstrip(), tilde[1]
    elif theme and author:
        root, detail = text[:theme.start()], theme[1]
    else:
        return _Layout(text)
    if _CHAPTER.search(root) or _BARE.search(root) or _VOLUME.search(root) or _KIND.search(root):
        return _Layout(text)
    if detail in _PARTS or _KIND.fullmatch(detail):
        return _Layout(root + ' ' + detail)
    part = _PART_END.search(detail)
    heading = detail[:part.start()].rstrip() if part else detail
    marker = _CHAPTER.search(heading) or _BARE.search(heading) or part
    if marker and marker.start():
        return _Layout(root + ' ' + detail[marker.start():], detail[:marker.start()].strip())
    return _Layout(root, detail)


@lru_cache(maxsize=4096)
def _parse(title, layout=None):
    author = _source(title)[0]
    if layout is None:
        layout = _layout(title)
    text = layout.text
    # Paired tildes enclose a subtitle, unlike ranges such as 2~4.
    subtitle_key = ''
    subtitle = _SUBTITLE.search(text)
    if subtitle and subtitle.start():
        head = text[:subtitle.start()].rstrip()
        if (_CHAPTER.search(head) or _BARE.search(head) or _KIND.search(head)
                or _PART.search(head) or _VOLUME.search(head)):
            text = head
            subtitle_key = _subtitle_key(subtitle[1])
            for label in subtitle.groups():
                if label and (label.strip() in _PARTS or _KIND.fullmatch(label.strip())):
                    text += ' ' + label.strip()
                    subtitle_key = ''
    text = re.sub(r'[\s()\[\]「」『』]+', ' ', text).strip()
    text = _LEAFLET.sub(' 特典', text)
    # A subtitle after a clear chapter label does not change the series.
    left, sep, right = text.replace('—', ':').partition(':')
    left, right = left.strip(), right.strip()
    if sep and (_CHAPTER.search(left) or _KIND.search(left) or left in _PARTS):
        label = right in _PARTS or _KIND.fullmatch(right)
        text = left + ' ' + right if label else left
        subtitle_key = '' if label else _subtitle_key(right)
    if _KIND.search(text.rstrip('-— ')):
        text = text.rstrip('-— ')

    def take(pattern):
        nonlocal text
        match = pattern.search(text)
        if not match:
            return None
        prefix = text[:match.start()]
        if prefix:
            prev = prefix[-1]
            # Don't split words like 雨中 or weekend, or the tail of a long number.
            if pattern in (_PART, _KIND) and (len(match[1]) == 1 or match[1].isascii()):
                if prev not in _SEP + '》话章回集节卷册0123456789':
                    return None
            if pattern in (_CHAPTER, _VOLUME, _BARE) and prev in '0123456789':
                return None
        text = prefix.rstrip(_SEP)
        return match

    part = take(_PART)
    kind = take(_KIND)
    chapter = take(_CHAPTER)
    if not chapter and not _VOLUME.search(text):
        chapter = take(_BARE)
        if author and not (chapter or kind or part):
            # A bare attached number can precede a space and a distinct chapter subtitle.
            inline = _INLINE.search(text)
            if inline and inline.start():
                text = text[:inline.end(1)]
                subtitle_key = _subtitle_key(inline[2])
                chapter = take(_BARE)
    if chapter and not part:
        part = take(_PART)
    # 番外 第2话 numbers the extras. 第2话 番外 belongs beside chapter 2.
    before = take(_KIND) if chapter and not kind else None
    volume = take(_VOLUME)
    if volume and not (chapter or before or kind):
        # "总集篇 第2卷" belongs to the compilation, not to volume 2 of the story.
        kind = take(_KIND)
    stage = _KINDS[kind[1]] if kind else 1
    extra = int(kind[2]) if kind and kind[2] else 0
    if before:
        stage, extra, chapter = _KINDS[before[1]], _number(chapter[1]), None
    # A stage only applies inside its own scope. An unnumbered book precedes 0 and 1.
    position = (stage if (not volume and not chapter) or stage == _KINDS['总集篇'] else 1,
                _number(volume[1] or volume[2]) if volume else -1,
                stage if volume and not chapter else 1,
                _number(chapter[1]) if chapter else -1,
                stage if chapter else 1,
                layout.span or extra, _PARTS[part[1]] if part else 0)
    return author + text.rstrip(_SEP), position, subtitle_key


def _credit(base):
    end = base.find('] ')
    return base[:end+2] if base.startswith('[') and end > 1 else ''


def _series_title(base):
    text = base[len(_credit(base)):]
    return _subtitle_key(re.sub(r'(?:系列|シリーズ|\bseries)$', '', text))


def _resolve_series(parsed, branches, layouts):
    """Only reconcile variants supported by other books in this view."""
    parts, links, seasons, translated = {}, {}, {}, {}
    for title, (base, pos, _) in parsed.items():
        author = _credit(base)
        if not author:
            continue
        body, branch, layout = base[len(author):], branches[title], layouts[title]
        if layout.season:
            if pos[2] == 1:
                seasons.setdefault((body, layout.season), set()).add(base)
            if layout.alias and layout.alias != body and len(body) >= 2 and layout.alias.endswith(body):
                translated.setdefault(author + layout.alias, set()).add(base)
        if len(body) >= 6 and len(branch) >= 2 and 1 <= pos[-1] <= 4:
            parts.setdefault((author, branch, len(body)), {}).setdefault(base, set()).add(pos[-1])
    # A one-character spelling difference needs complementary parts of the same arc.
    for candidates in parts.values():
        if len(candidates) != 2:
            continue
        a, b = sorted(candidates, key=lambda base: min(candidates[base]))
        diff = [(x, y) for x, y in zip(a, b) if x != y]
        if (len(diff) == 1 and all('\u4e00' <= c <= '\u9fff' for c in diff[0])
                and candidates[a].isdisjoint(candidates[b])):
            links.setdefault(b, set()).add(a)
    aliases = {b: next(iter(targets)) for b, targets in links.items() if len(targets) == 1}
    for title, (base, pos, subtitle) in parsed.items():
        layout = layouts[title]
        if layout.season and not _credit(base) and pos[2] == 4:
            candidates = seasons.get((base, layout.season), ())
            if len(candidates) == 1:
                base = next(iter(candidates))
        if layout.season and len(translated.get(base, ())) == 1:
            base = next(iter(translated[base]))
        base = aliases.get(base, base)
        author = _credit(base)
        root, space, detail = base[len(author):].partition(' ')
        if author and space and author + root in aliases:
            base = aliases[author + root] + ' ' + detail
        parsed[title] = base, pos, subtitle

    # Require an actual parent for nested arcs or Japanese vowel marks used as dashes.
    roots = {b for b, _, _ in parsed.values() if _credit(b)}
    nested = {}
    for title, (base, pos, subtitle) in parsed.items():
        author = _credit(base)
        if not author:
            continue
        body = base[len(author):]
        if branches[title] or pos[-1]:
            parent, sep, detail = body.partition(' ')
        elif body.endswith('ー'):
            parent, sep, detail = body[:-1].partition('ー')
        else:
            continue
        if sep and detail and author + parent in roots:
            parsed[title] = author + parent, pos, subtitle
            branches[title] = detail
            if pos[3] >= 0:
                nested.setdefault((author, detail, pos[3]), set()).add(author + parent)

    # A co-billed volume can name an arc only after the second title.
    for title, (base, pos, subtitle) in parsed.items():
        if not nested or pos[3] < 0 or ' & ' not in base or ':' not in base:
            continue
        author = _credit(base)
        left, _, right = base.partition(' & ')
        parent, _, branch = right.rpartition(':')
        if not author or left in roots or len(branch) < 2:
            continue
        candidates = {b for n in (pos[3]-1, pos[3]+1) for b in nested.get((author, branch, n), ())
                      if (author + parent + ' ').startswith(b + ' ')}
        if len(candidates) == 1:
            parsed[title] = next(iter(candidates)), pos, subtitle
            branches[title] = branch


def _align_editions(parsed, chapters, shared, series):
    """Use only visible, credited chapters to confirm shortened or changed credits."""
    circles, by_base, copies, short = {}, {}, {}, {}
    for title, (base, pos, _) in parsed.items():
        author = _credit(base)
        if not author or pos[3] < 0 or pos[4] != 1 or base not in chapters:
            continue
        body = base[len(author):]
        copies.setdefault((body, pos), set()).add(base)
        if ' -' in body:
            short.setdefault(author + body.partition(' -')[0], set()).add(base)
        circle = _source(title)[1]
        if circle and len(body) >= 2 and pos[1] < 0:
            circles.setdefault((circle, body), set()).add(base)
            by_base.setdefault(base, set()).add(circle)

    for title, (base, pos, subtitle) in parsed.items():
        fragment = _source(title)[2]
        if fragment:
            candidates = [b for b in copies.get((base, pos), ())
                          if _credit(b).endswith(fragment + '] ')]
            if len(candidates) != 1:
                parsed[title] = fragment + ')] ' + base, _PLAIN, ''
                continue
        elif pos[0] == _KINDS['特典'] and base not in chapters:
            candidates = short.get(base, ())
        elif pos == _PLAIN and base not in series and base.endswith('~'):
            # The first book may carry the same subtitle as the numbered sequels.
            stem, _, detail = base.partition('~')
            candidate = stem.rstrip()
            if not shared.get(candidate) or _subtitle_key(detail) != shared[candidate]:
                continue
            candidates = [candidate]
        else:
            continue
        if len(candidates) == 1:
            target = next(iter(candidates))
            parsed[title] = target, pos, subtitle
            if target not in series:
                series[target] = name_key(target)

    # Two signatures from one circle can alternate in a run. Do not combine
    # overlapping chapter numbers, separate runs or unrelated same-name authors.
    aliases = {}
    for bases in circles.values():
        if len(bases) != 2 or any(len(by_base[b]) != 1 for b in bases):
            continue
        a, b = sorted(bases, key=lambda base: min(chapters[base]))
        left, right = chapters[a], chapters[b]
        if (len(left) >= 2 and len(right) >= 2 and left.isdisjoint(right)
                and any(n-1 in left or n+1 in left for n in right)):
            aliases[b] = a
    return aliases


def _compilations(parsed, series, collection_titles):
    """Prefer a specific series. Unresolved compilations can close an author group."""
    totals = {t for t, (_, pos, _) in parsed.items() if pos[0] == _KINDS['总集篇']}
    if not totals:
        return set()
    works = {base for t, (base, _, _) in parsed.items() if t not in totals}
    by_author = {}
    names = {}
    for base in works:
        by_author.setdefault(_credit(base), set()).add(base)
        names[base] = _series_title(base)
    # A search or a favorites filter cannot turn a mixed folder into a single-author one.
    members = None if collection_titles is None else {_source(t)[0] for t in collection_titles}
    tails = set()
    for title in totals:
        base, pos, subtitle = parsed[title]
        author = _credit(base)
        if base in works:
            continue
        candidates = by_author.get(author, ()) if author else works
        stem = _series_title(base)
        found = [b for b in candidates if stem and stem == names[b]]
        if not found and len(stem) >= 2:
            # Require containment of a complete name, not just a few shared characters.
            found = [b for b in candidates if len(names[b]) >= 2
                     and (stem in names[b] or names[b] in stem)]
        if len(found) == 1:
            target = found[0]
            parsed[title] = target, pos, subtitle
            if target not in series:
                series[target] = name_key(target)
        elif author and candidates and (members == {author} or (members is None and len(candidates) > 1)):
            tails.add(title)
    return tails


def _analyze(titles, *, enhanced=True):
    """Keep original titles as identifiers, including different editions of one book."""
    sources = {title: _source(title) for title in titles}
    fixed = fixed_numbers(sources) if enhanced else {}
    parsed, layouts = {}, {}
    for title, source in sources.items():
        body, part = chapter_text(fixed.get(title, source[3])) if enhanced else (None, None)
        layout = layouts[title] = _layout(title, body)
        base, pos, subtitle = _parse(title, layout)
        if part is not None and pos[3] >= 0:
            pos = pos[:-1] + (part,)
        parsed[title] = base, pos, subtitle
    branches = {title: layout.branch for title, layout in layouts.items()}
    _resolve_series(parsed, branches, layouts)
    return parsed, branches, layouts


def reading_keys(titles, *, collection_titles=None, evidence=None, after=None):
    """Use optional, precomputed local signals. Never run inference in the UI."""
    parsed, branches, layouts = _analyze(titles)
    attach_related(parsed, branches, _credit, _source, evidence)
    keys = _rank(parsed, branches, layouts, collection_titles)
    return place_after(keys, after) if after else keys


def _rank(parsed, branches, layouts, collection_titles):
    first, series = {}, {}
    chapters, shared = {}, {}
    for title, (base, position, subtitle) in parsed.items():
        if _source(title)[2]:
            continue  # An incomplete credit cannot establish a series by itself.
        branch = branches[title]
        if base in first and base not in series and (
                first[base] != (branch, position) or (position == _PLAIN and _credit(base) and _series_title(base))):
            series[base] = name_key(base)
        first.setdefault(base, (branch, position))
        chapter = position[3]
        if chapter >= 0 and position[4] == 1 and not branch and not layouts[title].span and position[1] < 0:
            chapters.setdefault(base, set()).add(chapter)
            # One missing or conflicting subtitle rules out automatic inference.
            if shared.setdefault(base, subtitle) != subtitle:
                shared[base] = ''
    aliases = _align_editions(parsed, chapters, shared, series)
    for title, (base, position, subtitle) in parsed.items():
        # "独立短篇名-系列名13番外" needs a matching author, title and chapter.
        if position[4] == _KINDS['番外'] and base not in series and base.startswith('['):
            author, _, body = base.partition('] ')
            _, dash, stem = body.rpartition('-')
            candidate = author + '] ' + stem.strip()
            if dash and position[3] in chapters.get(candidate, ()):
                parsed[title] = candidate, position, subtitle
                if candidate not in series:
                    series[candidate] = name_key(candidate)
    for title, (base, position, subtitle) in parsed.items():
        # Only infer "[author] series subtitle" from distinct numbered peers.
        if position == _PLAIN and base not in series and base.startswith('['):
            author, _, body = base.partition('] ')
            stem, space, detail = body.partition(' ')
            candidate = author + '] ' + stem
            count = len(chapters.get(candidate, ()))
            if space and len(stem) >= 2 and count >= 2:
                base = candidate
                other = _subtitle_key(detail)
                if count >= 3 and shared[base] and other and other != shared[base]:
                    position = (_KINDS['番外'],) + position[1:]
                parsed[title] = base, position, subtitle
    tails = _compilations(parsed, series, collection_titles)
    grouped = {a: name_key(a) for a in {_credit(parsed[t][0]) for t in tails}}
    result = {}
    for title, (base, position, _) in parsed.items():
        natural = name_key(title)
        author = _credit(base)
        base = aliases.get(base, base)
        primary = series.get(base, natural)
        # Only cluster authors that actually need a separate compilation at the end.
        branch = branches[title] if base in series else ''
        # Main story, named arcs, then series-level epilogues, extras and compilations.
        tier = position[0] if position[0] >= 3 else int(bool(branch))
        if author in grouped:
            order = (grouped[author], author, title in tails, primary)
        else:
            order = (primary, '', False, primary)
        if base in series or title in tails:
            order += (base, tier, name_key(branch), branch)
        result[title] = ((order, base, position, natural) if base in series or title in tails
                         else (order, '', (), natural))
    return result
