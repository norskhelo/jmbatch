"""Left-to-right pinyin and numeric keys, shared in behavior with Android."""
import re
from unicodedata import decimal

from name_pinyin import GROUPS

_READINGS = {char: reading for row in GROUPS
             for reading, chars in [row.split('\t', 1)] for char in chars}


def name_key(title, *, numeric=True):
    lower = title.lower()
    # Keep one key per syllable (西 xi before 先 xian), but group decimal digits.
    parts = re.findall(r'\d+|\D', lower) if numeric else lower
    key = []
    for part in parts:
        if numeric and part.isdecimal():
            if not part.isascii():
                part = ''.join(str(decimal(char)) for char in part)
            digits = part.lstrip('0') or '0'
            # Only a number emits '0', so lengths compare only with lengths.
            # Comparing significant digits avoids any integer conversion limit.
            key.extend(('0', len(digits), digits))
        else:
            key.append(_READINGS.get(part, part))
    return tuple(key)
