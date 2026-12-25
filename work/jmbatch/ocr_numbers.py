"""Extract reviewable IDs in reading order. Keep coordinates only for local correction."""
from __future__ import annotations

import re
import unicodedata
from dataclasses import dataclass

from core import parse_ids

ID = re.compile(r'(?<![0-9])[0-9]{5,7}(?![0-9])')
DIGITS = re.compile(r'[0-9]+')
HAN = re.compile(r'[\u4e00-\u9fff]')
INDEX = re.compile(r'^\s*[0-9]{1,2}\s*[.、)]\s*(?=(?:JM\s*)?[0-9]{5,7}(?![0-9]))', re.I)
DATE = re.compile(r'\d{1,4}[-./年]\d{1,2}[-./月]\d{1,2}')
NOISE = re.compile(
    r'小红书号|抖音号|粉丝勋章|(?:no|cd)\s*\.\s*\d+|lv\s*\d|\d+(?:天|小时|分钟)前|'
    r'条回复|昨天\s*\d+:|评论\s*\(?\d+|^\d+月\d+日|^\d{1,2}:\d\d$|[0-9]+%', re.I)


@dataclass(frozen=True)
class Hit:
    code: str
    top: float = 0
    bottom: float = 1


@dataclass
class _Line:
    text: str
    left: int = 0
    top: int = 0
    right: int = 0
    bottom: int = 0

    @property
    def height(self):
        return self.bottom - self.top

    @property
    def center(self):
        return (self.top + self.bottom) / 2

    def join(self, other):
        return _Line(self.text + ' ' + other.text, min(self.left, other.left),
                     min(self.top, other.top), max(self.right, other.right), max(self.bottom, other.bottom))


def _wrapped(line, following, width):
    if ID.search(following.text) or DIGITS.fullmatch(following.text):
        return False
    if not width:
        return (len(line.text) >= 10 and
                re.fullmatch(r'[0-9]{1,4}(小时|分钟|次|个|场)[。,.!]?', following.text))
    return (line.right >= width * .84 and abs(following.left - line.left) < width * .09
            and 0 < following.center - line.center < line.height * 2.4 and following.right < width * .64)


def _codes(text):
    for part in re.split(r'[。!！?？;；\n]', text):
        direct = ID.findall(part)
        if direct:
            yield from (code for code in direct if int(code))
        elif HAN.search(part) and (not DATE.search(part) or re.search(r'级|伤害|攻击力|分钟', part)):
            pieces = DIGITS.findall(part)
            code = ''.join(pieces)
            if len(pieces) > 1 and 5 <= len(code) <= 7 and int(code):
                yield code


def _extract(lines, width=0, height=0):
    hits = []
    i = 0
    while i < len(lines):
        line = lines[i]
        i += 1
        line.text = INDEX.sub('', line.text)
        if (i < len(lines) and not ID.search(line.text) and DIGITS.search(line.text)
                and _wrapped(line, lines[i], width)):
            line = line.join(lines[i])
            i += 1
        for code in _codes(line.text):
            if height and 0 <= line.top < line.bottom <= height:
                hits.append(Hit(code, line.top / height, line.bottom / height))
            else:
                hits.append(Hit(code))
    return hits


def plain(text: str) -> list[Hit]:
    text = unicodedata.normalize('NFKC', text)
    # Layout coordinates are not IDs, even when the last tag was truncated.
    text = re.sub(r'<\|(box|det)\|>.*?(?:<\|/\1\|>|\Z)', ' ', text, flags=re.I | re.S)
    text = re.sub(r'<\|/?(?:ref|box|det)\|>', ' ', text, flags=re.I)
    lines = (s.strip() for s in text.splitlines())
    return _extract([_Line(s) for s in lines if s and not NOISE.search(s)])


def uapi(data: dict, width: int, height: int) -> list[Hit]:
    words = data.get('words_result')
    if not words:
        text = data.get('plain_text', data.get('text'))
        if text is None and words != []:
            raise ValueError('missing OCR text')
        return plain(text or '')
    boxes = []
    for word in words:
        text = unicodedata.normalize('NFKC', word['words']).strip()
        if not text or NOISE.search(text):
            continue
        loc = word.get('location') or {}
        if int(loc.get('height', 0)) <= 0:
            return plain('\n'.join(item['words'] for item in words))
        x, y = int(loc['left']), int(loc['top'])
        box = _Line(text, x, y, x + int(loc['width']), y + int(loc['height']))
        if (box.center < height * .037 and not ID.search(text)
                and (1.7 * width < height < 2.8 * width or re.search(r'\dG|%|[kKmM]/[sS]|HD\d?|\d:\d\d', text))):
            continue
        if x > width * .78 and (box.height < width * .034 or re.match(r'^(NO|CD)[. ]', text, re.I)):
            continue
        boxes.append(box)
    # Group fragments of one baseline before sorting each row left to right.
    boxes.sort(key=lambda box: (box.center, box.left))
    rows = []
    start = 0
    while start < len(boxes):
        anchor = boxes[start]
        end = start + 1
        while end < len(boxes):
            other = boxes[end]
            if other.center - anchor.center >= min(anchor.height, other.height) * .52:
                break
            end += 1
        row, *rest = sorted(boxes[start:end], key=lambda box: box.left)
        for box in rest:
            row = row.join(box)
        rows.append(row)
        start = end
    return _extract(rows, width, height)


def existing_ids(draft: str) -> set[str]:
    try:
        return set(parse_ids(draft))
    except ValueError:
        # A user may still be typing a range. Leave their draft untouched.
        return set()


def additions(checked, existing: set[str]) -> list[str]:
    seen = existing.copy()
    result = []
    for code in checked:
        key = str(int(code))
        if key not in seen:
            result.append(code)
            seen.add(key)
    return result
