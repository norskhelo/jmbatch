from unittest import TestCase

from reading_order import _analyze, _rank, reading_keys
from reading_semantics import Evidence


# Controlled probes. Test the extracted chapter as well as its actual rank.
CHAPTER_CASES = [
    '第2話（後日譚）', '第2話（後日談）', '第2话 [修正版]', '第2话 [DL版]',
    '第2话 前半', '第2话 前编', '第2話 幕間1', '第2話 番外', '第2话 Part II',
    '第2话 その2', '第2话②', '第2话 前半+后半', '第2话 [電子限定]', '第2话 修订',
    '第2話 おまけ', '第2话 SP01', '第2话 Omake', '第2话 其三', '第2话 [特典付き]',
    '第2话 附加内容', '第2话 预告'
]


def probe_counts():
    ok = [0, 0]
    for tail in CHAPTER_CASES:
        target = '[林] 星海 ' + tail
        books = [target, '[林] 星海 第4话', '[林] 星海 第3话', '[林] 星海 第1话']
        for i, keys in enumerate((_rank(*_analyze(books, enhanced=False), books), reading_keys(books))):
            seq = sorted(books, key=keys.get)
            position = keys[target][2]
            ok[i] += int(seq[1] == target and bool(position) and position[3] == 2)
    return ok


class HybridOrderTest(TestCase):
    def check_order(self, titles, **options):
        keys = reading_keys(reversed(titles), **options)
        self.assertEqual(sorted(reversed(titles), key=keys.get), titles)
        self.assertEqual(reading_keys(titles, **options), keys)
        self.assertEqual(len({keys[t][1] for t in titles}), 1)
        self.assertTrue(all(keys[t][2] for t in titles))
        return [keys[t][2] for t in titles]

    def test_retain_number(self):
        self.assertEqual(probe_counts()[1], len(CHAPTER_CASES))

    def test_parts_and_specials(self):
        pos = self.check_order(['山第1话', '山第2话 前半', '山第2话 Part II', '山第2话 后半',
                                '山第2话 幕間1', '山第2话 SP02', '山第3话', '山後日譚',
                                '山 番外 第2话', '山 再録集'])
        self.assertEqual([p[-1] for p in pos[1:4]], [1, 2, 3])
        self.assertEqual([p[5] for p in pos[4:6]], [1, 2])
        self.assertEqual([p[0] for p in pos[-3:]], [3, 4, 6])
        self.assertEqual(pos[-2][5], 2)
        self.check_order(['[林] 星海', '[林] 星海 外伝', '[林] 星海 特典'])
        self.check_order(['[林] 星海', '[林] 星海 特別番外編 前編', '[林] 星海 特別番外編 後編'])

    def test_distinct_fixed_slots(self):
        books = ['[甲] 星海 2 2024', '[甲] 星海 5 2024', '[甲] 星海 10 2024']
        self.assertEqual([p[3] for p in self.check_order(books)], [2,5,10])
        for third in ['[乙] 星海 10 2024', '[甲] 星海 10 2025', '[甲] 星海 2 2024']:
            keys = reading_keys(books[:2] + [third])
            self.assertFalse(keys[books[1]][2])

    def test_japanese_closing_labels_keep_their_scope(self):
        self.check_order(['旅途第1話', '旅途第2話', '旅途 完結編',
                          '旅途 完結後日譚第二話（原作）', '旅途 完結後日譚第三話（原作）'])
        pos = self.check_order(['[林] 旅途第1話', '[林] 旅途第2話 完結編', '[林] 旅途第3話'])
        self.assertEqual(pos[1][3:], (2, 1, 0, 4))

    def test_safe_boundaries(self):
        for tail in ('Index', 'comic exe', 'summer afterwording', 'weekend', 'myabcbonus', '风之Fragment'):
            title = '[林] 星海 ' + tail
            self.assertFalse(reading_keys(['[林] 星海1', title])[title][2], tail)
        self.check_order(['[甲] 两个&nbsp;星海1', '[甲] 两个 星海2'])
        self.check_order(['山第1话', '山第2话 前半+后半', '山第3话'])
        self.check_order(['山第1话', '山第2话 修订', '山第2话[修正版]', '山第3话'])

    def test_fragment_must_have_a_supported_parent(self):
        extra = '[林] 春-远航Fragment-'
        seq = ['[林] 远航1','[林] 远航2',extra,'[林] 远航总集']
        self.assertEqual(self.check_order(seq)[2][0], 4)
        for other in ['[张] 远航2','[林] 远航1','[林] 另一个远航2']:
            self.assertFalse(reading_keys([seq[0], other, extra])[extra][2])
        uncertain = '春-归途Fragment- [林] 春-远航Fragment-'
        self.assertFalse(reading_keys(seq[:2]+[uncertain])[uncertain][2])

    def test_model_requires_agreement_and_compatible_numbering(self):
        a, b = '山谷里的风车小镇', '山谷里的風車小鎮'
        token_map = {x: ('山谷','里','的','风车','小镇') for x in (a,b)}
        good = Evidence(token_map, {(a,b):.93, (b,a):.92})
        books = [f'[林] {a}第1话', f'[林] {a}第2话', f'[林] {b}第3话']
        self.check_order(books, evidence=good)
        for ev in (None, Evidence(token_map, {(a,b):.95, (b,a):.20}), Evidence({}, good.similarity)):
            self.assertFalse(reading_keys(books, evidence=ev)[books[-1]][2])
        for x in [f'[林] {b}第2话', f'[林] {b}第7话', f'[张] {b}第3话', f'[林] {b}']:
            self.assertFalse(reading_keys(books[:2]+[x], evidence=good)[x][2])

    def test_manual_order_is_local_and_non_destructive(self):
        books = ['星海1','星海2','星海3','星海番外','星海特典']
        baseline = reading_keys(books)
        keys = reading_keys(books, after={books[3]:books[1], books[4]:books[3]})
        self.assertEqual(sorted(books,key=keys.get), [books[i] for i in (0,1,3,4,2)])
        self.assertEqual(reading_keys(books, after={'星海2':'隐藏目标'}), baseline)
        with self.assertRaises(ValueError):
            reading_keys(books, after={'星海2':'星海1','星海1':'星海2'})
