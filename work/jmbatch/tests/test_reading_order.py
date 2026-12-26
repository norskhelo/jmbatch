from types import SimpleNamespace
from unittest import TestCase
from unittest.mock import Mock, patch

from name_sort import name_key
from reading_order import reading_keys
from ui_library import sorted_items, sort_menu


class ReadingOrderTest(TestCase):
    def check_series(self, expected):
        keys = reading_keys(reversed(expected))
        self.assertTrue(all(k[2] for k in keys.values()))
        self.assertEqual(len({k[1] for k in keys.values()}), 1)
        self.assertEqual(sorted(reversed(expected), key=keys.get), expected)
        self.assertEqual(sorted(expected, key=keys.get, reverse=True), expected[::-1])

    def test_continuations_and_credits(self):
        self.check_series(["[林] 港口。", "异译 [林] 港口。续"])
        self.check_series(["[A个人无修] [画社 (林)] 晨光。", "再临 [画社 (林)] 晨光（再来）。"])
        self.check_series(["[林(pixiv:12345)] 湖畔", "译名 [画社 (林)] 湖畔2～远行编～",
                           "[画社 (林)] 湖畔～独立故事～【漫画版】"])
        self.check_series(["[林] 雨天 前戏编", "[林] 雨天 闲话 -春-", "译名[附注] [制作组] [社团 (林)] 雨天 闲话集"])
        self.check_series(["[林] 白昼", "[林] 白昼 第1季", "[林] 白昼 第2季"])

    def test_numbered_epilogues_and_ranges(self):
        self.check_series(["旅途第4话", "【大更新】旅途第5话：路上", "旅途第6话", "旅途后日谈：清晨", "旅途第后日谈2：雪",
                           "新年——旅途第完结后日谈第三话（原作）", "旅途第完结后日谈第四话-冬日", "旅途番外"])
        self.check_series(["[林] 星海第1话", "[林] 星海第1-4话", "[林] 星海。1-10 (原作)", "[林] 星海第2话",
                           "[林] 星海 file05-06", "[林] 星海 第7话"])
        self.check_series(["[林] 星海 第1卷", "[林] 星海 第1卷 第2话", "[林] 星海 第1卷 第3话", "[林] 星海 第2卷"])

    def test_nested_arcs_and_editions(self):
        self.check_series(["[林] 北方小镇的生活", "[林] 北方小镇的生活 第1-10话", "[林] 北方小镇的生活 ―小夏 前编― [カラー化]",
                           "[林] 北方小镇的生活 ―小夏 后编―", "[林] 北方小镇的生话 -小夏 终编-", "[林] 北方小镇的生活 后日谈",
                           "[林] 北方小镇的生活 Side Story -学园-", "[林] 北方小镇的生话 (整合版本)"])
        self.check_series(["[林] 星海", "[林] 星海 -东港 2 前编-", "[林] 星海 -东港 2 后编-", "[林] 星海 -西港 1-",
                           "[林] 星海合集"])
        self.check_series(["[林] 星海", "[林] 星海 游记 ―山间编―", "[林] 其他 & 星海 画集：游记2",
                           "[林] 星海 游记 3 sidestory 岛上", "[林] 星海总集篇"])
        self.check_series(["[林] 初雪 ～春天编～", "[林] 初雪～冬日编～"])

    def test_seasons_with_bilingual_alias(self):
        self.check_series(["[林] JK旅途 Season1", "[林] JK旅途 Season2",
                           "JK旅途 Season2 追加更新(9P)+S2发布预告", "JK旅途 Season3 山村4 [林] 旅途S3：小镇编④",
                           "[林] 旅途S3：小镇编⑤"])
        self.check_series(["[林] 星海 S1", "[林] 星海 S1E2", "[林] 星海 S1 追加", "[林] 星海 Season 2",
                           "[林] 星海 Season 2 预告"])

    def test_ambiguous_series_never_supply_a_match(self):
        extra = "旅途 Season2 追加"
        ambiguous = ["[甲] 旅途 Season2", "[乙] 旅途 Season2", extra]
        self.assertFalse(reading_keys(ambiguous)[extra][2])
        first = "[林] 北方小镇的生活 -小夏 前编-"
        for other in ["[张] 北方小镇的生话 -小夏 后编-", "[林] 北方小镇的生话 -小雪 后编-",
                      "[林] 北方小镇的生话 -小夏 前编-", "[林] 北方小镇的生话 -小夏 后编-"]:
            pair = [first, other]
            self.assertEqual(bool(reading_keys(pair)[first][2]), other == "[林] 北方小镇的生话 -小夏 后编-")
        conflict = ["[林] 星海", "[林] 其他", "[林] 星海 游记 3 sidestory 岛上",
                    "[林] 其他 & 星海 画集：游记2"]
        self.assertFalse(reading_keys(conflict)[conflict[-1]][2])
        for unrelated in ["星海 2020-2021", "星海1～3", "星海 继续", "星海 长久持续"]:
            self.assertFalse(reading_keys(["星海1", unrelated])[unrelated][2])

    def test_original_titles_credits_and_inline_subtitles(self):
        cases = [
            ["[CE家族社](例大祭14) [画社 (林)] 月夜 (东方Project)",
             "译名2 [画社 (林)] 月夜2 春天 (东方Project) [中国翻译]",
             "别名3[画社(林)] 月夜3 夏天 (东方Project)", "[画社 (林)] 月夜4 秋天 (东方Project)"],
            ["译名甲 [汉化组] [林] 小路", "另一个译名 ―后篇― [林] 小路2"],
            ["[画社 (林)] 星海～回家～", "[汉化组][画社 (林)] 星海～回家～2 [禁漫去码]",
             "别名3[甲汉化组] [画社 (林)] 星海～回家～3", "[画社 (林)] 星海～回家～3 后编"],
            ["[汉化组] [林] 雨天...", "[汉化组]  [林] 雨天…2 [DL版]"],
            ["[林] 远方～东海～", "[林] 远方2～东海～"],
            ["第一版[林] 星海 VOL.1", "别名[林] 星海 VOL. 2｜", "[林] 星海第3卷"],
            ["[林] 白昼", "[林] 白昼［第二章］～春～", "又名 [林] 白昼#3 (COMIC A 2025年8月号)"],
            ["旅程第2话：甲【注释】(原作)", "旅程第10话：乙【补记】(原作)", "旅程最终话"],
        ]
        for expected in cases:
            with self.subTest(expected=expected):
                self.check_series(expected)

    def test_magazine_issues_included_chapters_and_leaflets(self):
        titles = ["[林] 天空 -sky- Ch.1 (COMIC TEST #09)", "[林] 天空 -sky- Ch.2 (COMIC TEST #14)",
                  "[林][天空 -sky- 第4话]", "[林][天空 -sky- 第5话(附第6话生肉)]",
                  "[林][天空 -sky- 第6话]", "[林][天空 -sky- 第7话]", "[林][天空 4Pリーフレット]"]
        keys = reading_keys(titles)
        self.assertEqual(sorted(reversed(titles), key=keys.get), titles)
        self.assertEqual([keys[t][2][3] for t in titles], [1, 2, 4, 5, 6, 7, -1])
        self.assertEqual(keys[titles[-1]][2][0], 5)
        self.assertFalse(reading_keys(titles + ["[林] 天空 -blue- 1"])[titles[-1]][2])

    def test_changing_signature_and_clipped_duplicate(self):
        titles = ["[画社 (Z小林)] 远航", "(C82) [画社 (Z小林)] 远航2[CE家族社]",
                  "[画社(Z小林)][远航3]", "小林)] 远航3", "[画社 (A)] 远航4",
                  "[画社 (A)] 远航5", "[画社 (Z小林)] 远航6", "[画社 (Z小林)] 花-远航6番外编-"]
        keys = reading_keys(reversed(titles))
        self.assertEqual(sorted(reversed(titles), key=keys.get), titles)
        self.assertEqual(len({k[1] for k in keys.values()}), 1)
        self.assertEqual(keys[titles[-1]][2][4], 4)
        self.assertFalse(reading_keys(titles + ["[B小林] 远航3"])[titles[3]][2])
        self.assertFalse(reading_keys(titles + ["小林)] 远航9"])["小林)] 远航9"][2])

    def test_same_title_requires_continuity_and_common_circle(self):
        for right in (["[乙社 (B)] 星海3", "[乙社 (B)] 星海4"],
                      ["[甲社 (B)] 星海2", "[甲社 (B)] 星海3"],
                      ["[甲社 (B)] 星海5", "[甲社 (B)] 星海6"],
                      ["[甲社 (B)] 星海3"]):
            titles = ["[甲社 (A)] 星海1", "[甲社 (A)] 星海2"] + right
            keys = reading_keys(titles)
            self.assertNotEqual(keys[titles[0]][1], keys[right[0]][1])

    def test_compilation_in_single_author_folder_requires_all_members(self):
        total = '[画社 (林)] A作品总集編'
        books = ['[林] 月光1', '[林] 月光2', '[林] 月光番外']
        titles = [total] + books
        for members, expected in [(titles, books+[total]), (titles+['[张] 其他'], titles),
                                  (titles+['未署名'], titles), (None, titles)]:
            keys = reading_keys(titles, collection_titles=members)
            self.assertEqual(sorted(titles, key=keys.get), expected)
        # A known series takes priority even in a single-author collection.
        expected = ['[林] a1','[林] a2','[林] a总集篇','[林] b1','[林] b2',total]
        view = SimpleNamespace(sort_mode='reading', collection='shelf')
        items = [(s, dict(title=s,collection='shelf')) for s in reversed(expected)]
        self.assertEqual([s for s,_ in sorted_items(view,items)], expected)
        view.sort_descending = True
        self.assertEqual([s for s,_ in sorted_items(view,items)], expected[::-1])
        items[-1][1]['favorite'] = True
        self.assertEqual(sorted_items(view,items)[0][0], expected[0])

    def test_default_library_compilations_resolve_unique_titles_or_author_tail(self):
        cases = [
            ['[A] 星海1','[A] 星海2','[A] 星海特典','[A] 星海系列总集篇','[A] 月光1','[A] 月光2'],
            ['[A] 星海1','[A] 星海2','[A] 星海归航总集篇','[A] 月光1','[A] 月光2'],
            ['[A] 星海东京1','[A] 星海东京2','[A] 星海京都1','[A] 星海京都2',
             '[A] 月光1','[A] 月光2','[A] 星海总集篇','[B] 出发1','[B] 出发2'],
            ['[A] a1','[A] a2','[A] b1','[A] b2','[A] 0作品总集篇','[B] a1','[B] a2'],
            ['[A] 星海1','[A] 星海2','星海总集篇','[B] 星空1','[B] 星空2'],
            ['[A] 星海1','[A] 星海2','[B] 星海1','[B] 星海2','星海总集篇'],
        ]
        for expected in cases:
            keys=reading_keys(expected[::-1])
            self.assertEqual(sorted(expected[::-1], key=keys.get), expected)
            self.assertEqual(sorted(expected, key=keys.get, reverse=True), expected[::-1])
        lone=['[A] 星海总集篇','[B] 星海1','[B] 星海2','无关作品','Z']
        self.assertEqual(sorted(lone,key=reading_keys(lone).get), sorted(lone,key=name_key))

    def test_infer_bonus_only_from_consistent_numbered_subtitles(self):
        extra = "[小林] 星海 岛上的一天 [中国翻译]"
        main = ["[小林] 星海", "[画室 (小林)] 星海2～归 航～",
                "[甲汉化组] [画室 (小林)] 星海2～归航～ (原作)",
                "[小林] 星海3〜归航！〜", "[小林] 星海４～归航～ [DL版]"]
        tail = ["[小林] 星海终章", "[小林] 星海后日谈", extra, "[小林] 星海特典", "[小林] 星海总集篇"]
        titles = main + tail
        keys = reading_keys(titles)
        self.assertEqual(sorted(titles[::-1], key=keys.get), titles)
        self.assertEqual(keys[extra][2][0], 4)
        self.assertEqual(keys[main[0]][2][0], 1)
        # Duplicate editions, differing or missing subtitles, and other authors
        # cannot provide a third confirming chapter. Never cache a context decision.
        for other in ["", "[小林] 星海4～春日～", "[小林] 星海4", "[甲] 星海4～归航～"]:
            subset = main[:-1] + [extra, other]
            self.assertEqual(reading_keys(subset)[extra][2][0], 1)
        same = "[小林] 星海 归航！"
        self.assertEqual(reading_keys(main+[same])[same][2][0], 1)

    def test_compilations_follow_their_series_and_specials(self):
        for suffix in ["总集篇", "总集编 [买动漫] [全彩]", "總集篇 (オリジナル)",
                       "総集編（フルカラー）", "合集", "合订本", "合本版"]:
            expected = ["a第2话", "a第2话番外", "a第3话", "a终章", "a后日谈",
                        "[AI Generated] a番外：旅途", "a特典", "a"+suffix, "b第1话", "b合集"]
            keys = reading_keys(expected)
            self.assertEqual(sorted(expected[::-1], key=keys.get), expected)
            self.assertEqual(sorted(expected, key=keys.get, reverse=True), expected[::-1])
        numbered = ["星海1", "星海3", "星海外传", "星海总集篇2", "星海总集篇10"]
        self.assertEqual(sorted(numbered[::-1],key=reading_keys(numbered).get), numbered)

    def test_credits_subtitles_and_duplicate_editions(self):
        titles = [
            "[甲汉化组] [画室 (小林)] 星海4～夏日～",
            "[A个人汉化] [画室 (小林)] 星海2 ～春天～",
            "[A个人汉化](同人志) [画室 (小林)] 星海３〜初夏！〜",
            "[丙汉化] [画室 (小林)] 星海5～秋天～ [中国翻译] [DL版]",
            "[画室 (小林)] 星海6～冬天～ [DL版]",
            "[画室 (小林)] 星海2～春天～ (原作)",
            "[小林] 星海 另一个故事 [中国翻译]",
        ]
        keys = reading_keys(titles)
        ordered = sorted(titles, key=keys.get)
        self.assertEqual([titles.index(t) for t in ordered], [6, 1, 5, 2, 0, 3, 4])
        self.assertEqual(sorted(titles, key=keys.get, reverse=True), ordered[::-1])
        self.assertEqual(len({k[1] for k in keys.values()}), 1)
        self.assertNotEqual(ordered, sorted(titles, key=name_key))

    def test_credits_do_not_merge_unrelated_titles_or_ranges(self):
        names = ["[甲] 星海2～春～", "[乙] 星海3～夏～", "[甲] 星海传4～秋～",
                 "[甲] 星海 其他作品", "[甲] 星海1～3", "[甲] 星海2～春～ [DL版]"]
        self.assertEqual(sorted(names, key=reading_keys(names).get), sorted(names, key=name_key))
        names += ["[甲] 星海3～夏～", "[乙] 星海 新篇", "[甲] 星海传 新篇"]
        keys = reading_keys(names)
        self.assertEqual([i for i, t in enumerate(names) if keys[t][2]], [0, 3, 5, 6])
        # A visible subset must not inherit a previous series match.
        self.assertFalse(reading_keys(names[2:4])[names[3]][2])

    def test_unnumbered_books_chapters_scoped_parts_and_tags(self):
        cases = [
            ["abc", "abc第2话", "abc 3"],
            ["[松] 星海13 (オリジナル)", "[松] 归途-星海13番外编- [中国翻译]", "[松] 星海14 (オリジナル)"],
            ["星海 第1卷", "星海 第2卷", "星海 番外", "星海 总集篇 第1卷", "星海 总集篇 第2卷"],
            ["[甲漢化組] 天空序章〜起点〜", "天空2～前編～", "[乙汉化] 天空2～後編～", "天空第3话～远方～ [DL版]"],
            ["abc 序章", "abc", "abc第1话", "abc第2话 前编", "abc第2话 后编", "abc 3", "abc 第四话", "abc 5", "abc10", "abc 最终话", "abc 后日谈", "abc 番外"],
            ["前編", "中篇", "后编"],
            ["甲 前编", "甲 后编", "乙（上）", "乙（中）", "乙（下）"],
            ["序章", "第1卷 序章", "第1卷 第2话", "第1卷 终章", "第2卷 序章", "第2卷 第3话", "第2卷 第3话 番外", "第2卷 第4话", "终章"],
            ["ABC prologue", "abc１", "abc 2.5", "abc 第十一话", "abc Epilogue", "abc 番外 第2话", "abc 番外10"],
            ["序章：启程", "第1话：初见", "[汉化] 第２話 前編", "第2話（中篇）", "第2话：後編", "第3话 [中文]", "最終回", "後記", "特別篇"],
            ["[A] 星海序章", "[A] 星海2前编", "[A] 星海2后编", "[A] 星海3", "[A] 星海终章", "[B] 星海序章", "[B] 星海终章"],
        ]
        for expected in cases:
            with self.subTest(expected=expected):
                source = list(reversed(expected))
                keys = reading_keys(source)
                self.assertEqual(sorted(source, key=keys.get), expected)
                self.assertEqual(sorted(expected, key=keys.get, reverse=True), source)

    def test_unknown_titles_and_long_numbers_use_natural_order(self):
        titles = ["海上", "海", "序章的秘密", "雨中", "在路上", "雨", "weekend", "夏", "夏99999999999999999999", "夏100000000000000000000", "安阿", "鞍阿", ""]
        titles.extend(['夏'+'9'*5000, '夏'+'1'+'0'*5000])
        self.assertEqual(sorted(titles, key=reading_keys(titles).get), sorted(titles, key=name_key))
        self.assertEqual(reading_keys([]), {})

    def test_menu_groups_reversal_and_return_to_name(self):
        view = SimpleNamespace(window=Mock(), sort_button=Mock(), busy=False, sort_mode='name',
                               sort_descending=False, render=Mock(), sort_facts={})
        view.sort_button.winfo_rooty.return_value = 10
        view.sort_button.winfo_height.return_value = 20
        items = [(title, dict(title=title, format='collection' if title.startswith('夹') else 'images',
                              favorite=title.startswith('星'))) for title in
                 ['abc 3', '星 后编', 'abc第2话', '夹10', 'abc', '星 前编', '夹2', 'abc 3']]
        original = repr(items)
        with patch('ui_library.tk.Menu') as factory:
            def select(label):
                factory.return_value.add_command.reset_mock()
                sort_menu(view)
                choices = {c.kwargs['label']: c.kwargs['command']
                           for c in factory.return_value.add_command.call_args_list}
                choices[label]()
                return [key for key, _ in sorted_items(view, items)]
            asc = ['夹2', '夹10', '星 前编', '星 后编', 'abc', 'abc第2话', 'abc 3', 'abc 3']
            self.assertEqual(select('阅读顺序'), asc)
            self.assertEqual(select('阅读顺序  ↑'), ['夹10', '夹2', '星 后编', '星 前编', 'abc 3', 'abc 3', 'abc第2话', 'abc'])
            self.assertEqual(select('阅读顺序  ↓'), asc)
            self.assertEqual(select('名称'), ['夹2', '夹10', '星 后编', '星 前编', 'abc', 'abc 3', 'abc 3', 'abc第2话'])
        self.assertEqual(repr(items), original)
