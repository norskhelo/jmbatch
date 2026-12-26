"""Synthetic coverage for the library's local R8.4 rules."""
import unittest

import reading_r83
import reading_r84 as engine
from name_sort import name_key


class R84(unittest.TestCase):
    def assess(self,books,parts,slot=None,values=None):
        for members in (None,books):
            keys=engine.reading_keys(books,collection_titles=members)
            self.assertEqual(set(keys),set(books))
            self.assertEqual(keys,engine.reading_keys(reversed(books),collection_titles=members))
            self.assertEqual([keys[t][3]for t in books],[name_key(t)for t in books])
            groups={}
            for i,t in enumerate(books):
                if keys[t][1]:groups.setdefault(keys[t][1],[]).append(i)
            self.assertEqual(sorted(g for g in groups.values()if len(g)>1),parts)
            if slot is not None:
                self.assertEqual([keys[t][2][slot]for t in books],values)
                self.assertEqual([keys[t][2][slot]for t in sorted(books,key=keys.get)],sorted(values))

    def test_publisher_boundaries(self):
        self.assess(['发布社——《水色天空③》','发布社——20號《春日音符①》',
                     '发布社——3號《水色天空①》','印刷社——《水色天空②》'],[[0,2]])
        self.assess(['出版社——《不同的甲》','出版社——《不同的乙》'],[])
    def test_same_code_different_works(self):
        self.assess(['[原作者] [S017] 路边的花园 主角-甲','[原作者] [S017] 路边的花园 主角-乙',
                     '[原作者] [S017] 明天的花园 主角-甲','[另一人] [S017] 路边的花园 主角-丙',
                     '[原作者] [S016] 路边的花园 主角-甲'],[[0,1]])
        self.assess(['[作者甲] [S003] 作品甲③Ⅱ','[作者甲] [S003] 作品甲③'],[[0,1]],6,[2,0])
    def test_code_only(self):
        self.assess(['[小山]【星社】N002 - 山色','[小山]【星社】N003 - 平原'],[])
    def test_fraction(self):
        titles=['[山峰] Night Walk 6 (Sky)','夜晚步行 4 [山峰] Night Walk 4 (Sky)',
                '[山峰] Night Walk 3.5 | 夜晚步行 3.5 (Sky)','[山峰] Night Walk 2',
                '[山峰] Night Walk 5 (Sky)','[山峰] Night Walk 5.5 (Sky)']
        self.assess(titles,[list(range(6))],3,[6,4,3.5,2,5,5.5])
        self.assess(['[星] 云朵之歌 第4话','[星] 云朵之歌 第3.5话','[山] 云朵之歌 第5话'],[[0,1]])
    def test_fraction_conflict(self):
        for t in [['[山] Night Walk 2 (Earth)','[山] Night Walk 3.5 (Snow)'],
                  ['[山] Night Walk 2 (Earth)','[山] Night Walk 3.5 | 色彩旅程 4.5 (Earth)'],
                  ['[山] Night Walk 2 | 深夜漫步 2','[山] Night Walk 3.5 | 深夜时分 3.5']]:
            self.assertFalse(engine.prepare(t)[1])
    def test_roman(self):
        self.assess(['[月光] 奇妙之旅 vol. Ⅳ','[月光] 奇妙之旅 vol. Ⅱ'],[[0,1]],1,[4,2])
        self.assess(['[月光] 奇妙之旅 IV','[月光] 奇妙之旅 III'],[[0,1]],1,[4,3])
        self.assess(['[月光] 奇妙之旅 III','[月光] 奇妙之旅 IIX'],[])
        self.assess(['[月光] 奇妙之旅 II (冬季)','[月光] 奇妙之旅 III (夏季)'],[])
        self.assess(['[月光] 奇妙之旅 II','[月色] 奇妙之旅 III'],[])
    def test_counter(self):
        for a,b in [('第2射','第5射'),('第2夜','第5夜'),('二輪目「时光」','五輪目「飞翔」')]:
            self.assess(['[旅途] 云端漫步 '+a,'[旅途] 云端漫步 '+b],[[0,1]],3,[2,5])
        self.assess(['[旅途] 云端漫步 第2射','[旅途] 云端漫步 第5夜'],[])
    def test_bookends(self):
        self.assess(['[作者] 云边的风序論','[作者] 云边的风 結論'],[[0,1]],0,[0,2])
    def test_volume_and_chapter(self):
        books=['[天空] 路上的微风 3 完','[天空] 路上的微风 第14话','[天空] 路上的微风 第15话',
               '[天空] 路上的微风 3 第16话']
        for scope in (None,books):
            keys=engine.reading_keys(books,collection_titles=scope)
            self.assertTrue(keys[books[1]][1])
            self.assertEqual(keys[books[1]][1],keys[books[-1]][1])
            self.assertEqual(keys[books[-1]][2][3],16)
        # A sequel with its own chapter sequence must retain that number.
        sequel=books[1:]+['[天空] 路上的微风 3 第17话']
        self.assess(sequel,[[0,1],[2,3]])
        self.assertNotIn(books[-1],engine.prepare(books[1:])[1])
    def test_subtitle(self):
        self.assess(['[青山] 图书馆的奇迹 2 暴雨','[青山] 图书馆的奇迹 3 潮汐'],[[0,1]],3,[2,3])
        names=['[青山] 天空之城 冬日彩虹 04 上','[青山] 天空之城 冬日彩虹 05 下']
        self.assertFalse(engine.prepare(names)[1])
    def test_counters_are_not_descriptions(self):
        self.assess(['[小镇] 春风吹过的街 3 今は雪の中','[小镇] 春风吹过的街 4 暮色'],[[0,1]],3,[3,4])
        self.assertFalse(engine.prepare(['[作者] 大海边的维纳斯 4 上','[作者] 大海边的维纳斯 5 下'])[1])
        self.assess(['[旅行社] 旅行的故事 2 个人','[旅行社] 旅行的故事 3 步计划'],[])
        self.assess(['[工作室] [S013] 云端日历2020','[工作室] [S013] 云端日历2021'],[])
        self.assess(['星河——《纸上的云》','星河——《空中的雨》'],[])
    def test_guardless(self):
        self.assertEqual({},engine.reading_keys([]))
        for t in ('[甲] 一行字 IV','[甲] 星尘 第7夜','[甲] 夜晚的花朵 5.5 (Another)'):
            self.assertEqual(engine.reading_keys([t]),reading_r83.reading_keys([t]))
if __name__=='__main__':unittest.main()
