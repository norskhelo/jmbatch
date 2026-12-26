"""Offline metadata fixtures. No private images or network access required."""
import io
import json
import tempfile
import unittest
from dataclasses import replace
from email.utils import formatdate
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import Mock, patch

import requests
from PIL import Image

import image_search as search
from image_matches import (Match, Result, by_title, parse_results, queries, lookup_plan,
                           resolve_catalog)
from ocr_numbers import additions, existing_ids

A = '(例大祭8) [シャングリラ (コドウ)] 魔女の蒐集便Extra (東方Project) [中国翻訳] [ページ欠落]'
B = '新サクラ大戦 設定資料集'
C = '[株式会社サイバーコネクトツー] 「Solatorobo それからCODAへ」完全設定資料集 Vol.1 -BlueSky- 電子版①'


def hit(score, *segments):
    return dict(score=score, path_segments=list(segments))


def jm(code, title='作品名', page=88888, kind='album'):
    return dict(source_key='jmcomic', external_id=code, source_url=f'https://18comic.vip/{kind}/{code}/',
                page_no=page, metadata=dict(source=dict(key='jmcomic', id=code), title=dict(primary=title)))


def eh(title):
    return dict(source_key='ehentai', external_id='45678',
                metadata=dict(title=dict(japanese_or_alias=title, primary='A different name')))


def parse(*hits):
    return parse_results(dict(status='ok', results=list(hits)))


def catalog(code, *ids):
    return SimpleNamespace(id=code, name='目录标题', episode_list=[(x,i+1,'') for i,x in enumerate(ids)])


class Matching(unittest.TestCase):
    def test_pixiv_is_display_only_and_direct_jm_wins(self):
        art = dict(eh('雨后小路'), source_key='pixiv', external_id='777777')
        for score in (50, 91.25):
            result = parse(hit(score, art), hit(99, dict(art, source_key='danbooru')), hit(50, eh(B)))
            self.assertEqual((result.source, result.score, result.illustration),
                             ('pixiv', score, 'A different name'))
            self.assertFalse(result.matches or result.titles or lookup_plan(result))
        self.assertEqual(parse(hit(49.99, art)), Result())
        self.assertEqual(parse(hit(65, art), hit(65.01, eh(B))).source, 'ehentai')
        self.assertTrue(parse(hit(99, art), hit(45, jm('1452133'))).matches)
        self.assertEqual(parse(hit(82, {'source_key':'pixiv'})).source, 'pixiv')
        self.assertEqual(parse(hit(99, dict(art, metadata={'source': {'key':'nhentai'}}))), Result())

    def test_sources_score_order_duplicates_and_query_limit(self):
        for source in ('ehentai','nhentai','panda','manhuacat'):
            item = dict(eh('测试作品 第3卷'), source_key=source)
            self.assertEqual(parse(hit(50,item)).source, source)
            self.assertEqual(parse(hit(49.99,item)), Result())
        high = dict(eh('[作者] 春日小路 第3卷 [汉化]'), source_key='nhentai')
        high['metadata']['title']['primary']='Spring Lane 3 | 春日小径 第3卷 [Chinese]'
        result = parse(hit(52.97,eh('春日小路 第3卷')), hit(51,dict(eh('秋日书房'),source_key='manhuacat')),
                       hit(55.92,high), hit(54,dict(eh('春日小路 第4卷'),source_key='panda')))
        self.assertEqual(result.source,'nhentai')
        self.assertIn('春日小径 第3卷 [Chinese]',result.titles)
        self.assertEqual([h.source for h in result.alternatives],['panda','manhuacat'])
        self.assertEqual(list(lookup_plan(result)),['+春日小路 +第3卷','+春日小路 +第4卷','秋日书房'])
        self.assertFalse(result.matches)
        self.assertEqual(parse(hit(96,dict(eh('JM123456'),source_key='zerochan'))),Result())

    def test_translated_copies_keep_bare_volume_numbers(self):
        nh = dict(eh('[作者] 悪天候の日記 3 [翻译]'), source_key='nhentai')
        nh['metadata']['title']['primary'] = 'Storm Diary 3 | 恶劣天气日记 3'
        result = parse(hit(55.92, nh), hit(52.97, dict(eh('惡天候の日記 3'), source_key='panda')))
        self.assertEqual(result.alternatives, ())
        self.assertEqual(result.source, 'nhentai')
        self.assertEqual(list(lookup_plan(result)), ['+悪天候の日記 +3','+惡天候の日記 +3','+恶劣天气日记 +3'])
        rows = [('11111','惡天候の日記 30'), ('22222','惡天候の日記 3'), ('33333','Storm Diary 30')]
        self.assertEqual([m.code for m in by_title(result, rows)], ['22222'])

    def test_interior_hits_and_title_variants(self):
        fixtures = [
            ('マリサギ', 'マリサギ', '69760', '(C83) [みずたたき] マリサギ (東方)'),
            ('サボタージュ紅魔館 Sabotage Scarlet Devil Mansion', 'サボタージュ紅魔館', '70895',
             '【CE家族社】(C84) [石切場] サボタージュ紅魔館 (東方)'),
            ('ウチの神姫の戦闘の場合', 'ウチの神姫の戰鬥の場合', '69584', 'ウチの神姫の戰鬥の場合'),
            ('月花葬', '月花葬', '72121', '【喵玉漢化】(C80) [ふすま吃茶] 月花葬 (東方)'),
        ]
        for title, query, code, name in fixtures:
            clue = parse(hit(50, eh(title)))
            self.assertIn(query, list(queries(clue.titles)))
            self.assertEqual([m.code for m in by_title(clue, [(code, name), ('12345', '別の作品')])], [code])
        self.assertEqual(parse(hit(54.33, eh('ふたりでいこうよ'))).score, 54.33)
        self.assertTrue(parse(hit(54.49, eh('マリサギ')), hit(45, jm('69760'))).matches)
        self.assertFalse(by_title(parse(hit(55, eh(fixtures[1][0]))), [('12345', 'サボタージュ紅魔館 第2巻')]))
        self.assertFalse(by_title(parse(hit(55, eh('月花葬'))), [('12345', '【第二卷】月花葬')]))

    def test_scan_all_paths_deduplicate_keep_best_and_prefer_jm(self):
        result = parse(hit(72, jm('496944')), hit(73.98, jm('127099')),
                       hit(90.14, eh(B), jm('496944')), hit(33, jm('100001')))
        self.assertEqual([(m.code,m.score) for m in result.matches], [('496944',90.14),('127099',73.98)])
        self.assertEqual(result.titles, ())

    def test_never_extract_digits_from_untrusted_fields(self):
        conflict = dict(jm('12345'), external_id='55555')
        wrong = dict(jm('12345'), source_key='pixiv')
        self.assertEqual(parse(hit(91, conflict, wrong, jm('00000'), jm('hello','JM99999'), jm('123.2'),
                                   jm('12345',kind='page'),dict(page_no=55555))).matches, ())

    def test_no_low_confidence_title_or_jm(self):
        self.assertEqual(parse(hit(49.99, eh(C)), hit(44.99, jm('12345'))), Result())
        self.assertEqual(parse(hit(25.2, jm('237291'))), Result())

    def test_title_beats_folded_candidates(self):
        result = parse(hit(82.39, eh(B)), hit(15.23, jm('183108')), hit(14.81,jm('509306')))
        self.assertEqual(result.titles[0], B)
        self.assertEqual(result.matches, ())

    def test_bad_payloads_and_partial(self):
        for data in (None, {}, {'results':{}}, {'results':[None]}, {'status':'error','results':[]},
                     {'results':[hit('nan',jm('12345'))]}):
            with self.assertRaises(ValueError):
                parse_results(data)
        self.assertTrue(parse_results({'partial':True,'results':[]}).partial)

    def test_three_public_titles(self):
        for title, query, code, name in [
            (A,'魔女の蒐集便Extra','70278','[漢化][シャングリラ] 東方再錄集2 - 魔女の蒐集便Extra (東方Project)(非エロ)'),
            (B,'+新サクラ大戦 +設定資料集','180183','新サクラ大戰 設定資料集'),
            (C,'+Solatorobo +完全設定資料集 +電子版①','292971',C.replace('会社','會社')),
        ]:
            with self.subTest(code=code):
                clue = parse(hit(78,eh(title)))
                self.assertEqual(next(queries(clue.titles)),query)
                self.assertEqual([m.code for m in by_title(clue,[(code,name),('22222','不相干的标题')])],[code])

    def test_do_not_confuse_edition_or_volume(self):
        clue = parse(hit(77.85, eh(C)))
        self.assertEqual(by_title(clue,[('292970',C.replace('①','②')),('292973',C.replace('Vol.1','Vol.2'))]),())
        self.assertEqual(by_title(clue,[('292970','A different name')]),())

    def test_query_limit_and_no_numeric_search(self):
        self.assertEqual(list(queries(('JM123456','123456'))),[])
        terms = list(queries((B,'Another long name')))
        self.assertEqual(len(terms),3)
        self.assertEqual(len(set(terms)),3)

    def test_chapter_hit_maps_to_first_by_order_not_input_or_lowest_number(self):
        hit2 = parse(hit(90, jm('1452134',kind='photo'))).matches[0]
        book = catalog('1452134','1452133','1452134','1333333')
        book.episode_list.reverse()
        resolved, members = resolve_catalog(hit2,book)
        self.assertEqual((resolved.code, resolved.origin, resolved.chapters), ('1452133','1452134',3))
        self.assertEqual((resolved.chapter,resolved.chapter_id),(2,'1452134'))
        self.assertIn('1452134',members)
        self.assertEqual(additions([resolved.code],existing_ids('1452130-1452133')),[])

    def test_book_code_chapter_url_and_page_number_are_distinct(self):
        segment=jm('127099', page=11)
        segment.update(chapter_no='9',chapter_url='https://18comic.vip/photo/131012')
        segment['metadata']['facts']={'chapter':'9'}
        lower=dict(segment,chapter_no='2',chapter_url='https://18comic.vip/photo/127429',
                   metadata={'source':segment['metadata']['source']})
        candidate=parse(hit(63,lower),hit(73.99,segment)).matches[0]
        book=catalog('127099','127099','127429','128000','128001','128002','128003','128004','128005','131012')
        resolved,_=resolve_catalog(candidate,book)
        self.assertEqual((resolved.code,resolved.chapter,resolved.chapter_id),('127099',9,'131012'))

    def test_no_first_chapter_guess_from_album_id_or_title(self):
        book=catalog('12345','12345','54321')
        raw=parse(hit(80,jm('12345',page=2))).matches[0]
        resolved,_=resolve_catalog(raw,book)
        self.assertEqual((resolved.chapter,resolved.chapter_id),(0,''))
        resolved,_=resolve_catalog(Match('54321','同名作品',88),book,from_title=True)
        self.assertEqual((resolved.code,resolved.chapter),('12345',0))

    def test_unknown_chapter_when_contradictory_or_outside_catalog(self):
        book=catalog('12345','12345','54321')
        segment=jm('12345')
        segment.update(chapter_no='2',chapter_url='https://18comic.vip/photo/54321')
        segment['metadata']['facts']={'chapter':'1'}
        raw=parse(hit(91,segment)).matches[0]
        self.assertEqual(resolve_catalog(raw,book)[0].chapter,0)
        for num, ref in [(1,'54321'),(3,''),(2,'99999')]:
            resolved,_=resolve_catalog(Match('12345','标题',75,chapter=num,chapter_id=ref),book)
            self.assertEqual((resolved.code,resolved.chapter,resolved.chapter_id),('12345',0,''))

    def test_catalog_checked_links_and_numbers_alone(self):
        book=catalog('12345','12345','54321')
        for extra in ({'chapter_no':'2'},{'chapter_url':'https://18comic.vip/photo/54321/'},
                      {'metadata':{'facts':{'chapter':'2'}}}):
            raw=parse(hit(80,dict(jm('12345'),**extra))).matches[0]
            resolved,_=resolve_catalog(raw,book)
            self.assertEqual((resolved.chapter,resolved.chapter_id),(2,'54321'))

    def test_refuse_unrelated_or_broken_catalog(self):
        book = Match('12000','作品',83)
        for data in (catalog('12000'),catalog('12000','31000'),catalog('90000','12000'),
                     catalog('12000','12000','12000'),catalog('12000','','12000')):
            self.assertIsNone(resolve_catalog(book,data))

    def test_lookup_merges_same_book_but_not_different_editions(self):
        api = Mock()
        api.get_album_detail.side_effect = [catalog('1452134','1452133','1452134'),catalog('49999','49999')]
        verified = []
        search.Search(None)._catalogs(api, [Match('1452134','',93),Match('1452133','',87),
                                            Match('49999','',76)], verified)
        self.assertEqual([m.code for m in verified],['1452133','49999'])
        self.assertEqual(api.get_album_detail.call_count,2)


def response(status, value=b'', **headers):
    res = requests.Response()
    res.status_code = status
    res.headers.update(headers)
    res._content = value if isinstance(value,bytes) else json.dumps(value).encode()
    res._content_consumed = True
    return res


class Transport(unittest.TestCase):
    def test_pixiv_is_cached_without_jm_requests(self):
        digest = search.hashlib.sha256(search.ocr_client.prepare(self.pic).data).hexdigest()
        self.job.cache.put('titles2-' + digest, Result())
        raw = parse(hit(79,dict(eh('示例插图'),source_key='pixiv')))
        with patch.object(search.Search,'_picture',return_value=raw) as upload, \
                patch.object(search.Search,'_lookup') as lookup:
            self.assertEqual(self.job.run(self.pic,Mock()),raw)
            self.assertEqual(self.job.run(self.pic,Mock()),replace(raw,cached=True))
            upload.assert_called_once()
            lookup.assert_not_called()

    def test_real_lookup_falls_through_and_caches_matching_source(self):
        clue = parse(hit(78,dict(eh('春日书房'),source_key='nhentai')),
                     hit(58,dict(eh('星空书房'),source_key='panda')))
        self.job.cache.put('pending',clue,done=False)
        pending,done = self.job.cache.get('pending')
        self.assertFalse(done)
        self.assertEqual(pending,replace(clue,cached=True))
        def fake_page(client,term,**kwargs):
            rows = [('12345','星空书房')] if term=='星空书房' else []
            return SimpleNamespace(iter_id_title=lambda: iter(rows))
        with patch.object(search.Search,'_picture',return_value=clue) as uploaded, \
                patch('jmcomic.JmApiClient.req_api'), \
                patch('jmcomic.JmApiClient.search_site',autospec=True,side_effect=fake_page) as called, \
                patch('jmcomic.JmApiClient.get_album_detail',return_value=catalog('12345','12345')):
            result=self.job.run(self.pic,Mock())
            self.assertEqual(result.warning,'')
            self.assertEqual([c.args[1] for c in called.call_args_list],['春日书房','星空书房'])
            self.assertEqual((result.matches[0].code,result.source_name,result.score),('12345','Panda',58))
            self.assertEqual(self.job.run(self.pic,Mock()),replace(result,cached=True))
            uploaded.assert_called_once()

    def test_rejected_catalog_allows_next_title_and_filters_repeated_ids(self):
        clue = parse(hit(78,dict(eh('春日书房'),source_key='nhentai')),
                     hit(58,dict(eh('星空书房'),source_key='manhuacat')))
        transport = SimpleNamespace(domain_list=['jm.invalid'], of_api_url=lambda url,domain:'https://'+domain+url,
                                    raise_if_resp_should_retry=lambda reply, _:reply)
        sender = Mock(return_value=response(200,{}))
        def page(client,term,**kwargs):
            self.job._jm_request(transport,sender,'/search')
            rows = [('45678',term)] if term=='春日书房' else [('45678',term),('12345',term)]
            return SimpleNamespace(iter_id_title=lambda:iter(rows))
        def album(client,code):
            self.job._jm_request(transport,sender,'/album?id='+code)
            return catalog('99999','99999') if code=='45678' else catalog('12345','12345')
        with patch.object(self.job,'_picture',return_value=clue), patch.object(self.job,'_wait'), \
                patch('jmcomic.JmApiClient.req_api'), \
                patch('jmcomic.JmApiClient.search_site',autospec=True,side_effect=page), \
                patch('jmcomic.JmApiClient.get_album_detail',autospec=True,side_effect=album):
            result = self.job.run(self.pic,Mock())
        self.assertEqual(result.warning,'')
        self.assertEqual([call.args[0].split('jm.invalid')[1] for call in sender.call_args_list],
                         ['/search','/album?id=45678','/search','/album?id=12345'])
        self.assertEqual((result.source_name,result.score,result.matches[0].code),('漫画猫',58,'12345'))

    def test_catalog_limit_is_shared_across_works(self):
        clue = parse(hit(78,dict(eh('春日书房'),source_key='panda')),
                     hit(58,dict(eh('星空书房'),source_key='nhentai')))
        def page(client,term,**kwargs):
            ids = range(12341,12343) if term=='春日书房' else range(12343,12347)
            return SimpleNamespace(iter_id_title=lambda:((str(i),term) for i in ids))
        with patch.object(self.job,'_picture',return_value=clue), patch('jmcomic.JmApiClient.req_api'), \
                patch('jmcomic.JmApiClient.search_site',autospec=True,side_effect=page), \
                patch('jmcomic.JmApiClient.get_album_detail',return_value=catalog('99999','99999')) as checked:
            result = self.job.run(self.pic,Mock())
        self.assertFalse(result.matches)
        self.assertIn('章节归属',result.warning)
        self.assertEqual([call.args[0] for call in checked.call_args_list],[str(i) for i in range(12341,12346)])

    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.home = Path(tmp.name)
        self.pic = self.home/'private-name.png'
        Image.new('RGB',(24,24),'white').save(self.pic)
        self.job = search.Search(self.home)
        self.job.cache = search.Cache(self.home)
        self.job.progress = Mock()
        for state in (search._NEXT,search._PAUSED):
            context = patch.dict(state,{},clear=True)
            context.start()
            self.addCleanup(context.stop)

    def test_single_anonymous_post_without_paths_or_cookie(self):
        with patch('requests.adapters.HTTPAdapter.send',return_value=response(200,{'results':[]})) as send:
            self.job.run(self.pic,Mock())
        send.assert_called_once()
        req = send.call_args.args[0]
        self.assertEqual((req.method,req.url),('POST','https://soutubot.moe/api/search'))
        self.assertTrue(send.call_args.kwargs['verify'])
        self.assertFalse({'Cookie','Authorization'} & set(req.headers))
        self.assertIn(b'metadata_mode',req.body)
        self.assertIn(b'1.2',req.body)
        self.assertNotIn(b'private-name',req.body)

    def test_no_retry_redirect_or_fallback_on_denial(self):
        for res in (response(403),response(302),response(503),response(200,b'<html>blocked'),
                    response(200,**{'cf-mitigated':'challenge'}), response(200,b'{}')):
            search._NEXT.clear()
            with patch('requests.adapters.HTTPAdapter.send',return_value=res) as send, \
                    patch.object(self.job,'_lookup') as lookup:
                with self.assertRaises(search.Failure):
                    self.job.run(self.pic,Mock())
                send.assert_called_once()
                lookup.assert_not_called()

    def test_throttle_survives_reopening(self):
        with patch('requests.adapters.HTTPAdapter.send',return_value=response(429,**{'Retry-After':'120'})) as send:
            for _ in range(2):
                search._PAUSED.clear()
                with self.assertRaisesRegex(search.Failure,'秒后'):
                    search.Search(self.home).run(self.pic,Mock())
            send.assert_called_once()

    def test_http_date_and_default(self):
        with patch('image_search.time.time',return_value=100):
            self.assertEqual(search.retry_seconds(formatdate(130,usegmt=True)),30)
            self.assertEqual(search.retry_seconds(None),60)

    def test_jm_429_stops_before_next_request(self):
        self.job.catalog = ''
        self.job.attempt = 1
        client = SimpleNamespace(domain_list=['jm.invalid'],of_api_url=lambda url,domain:'https://'+domain+url)
        sender = Mock(return_value=response(429,**{'Retry-After':'300'}))
        for _ in range(2):
            with self.assertRaises(search.Failure):
                self.job._jm_request(client,sender,'/search?q=test')
        sender.assert_called_once()
        self.assertFalse(sender.call_args.kwargs['allow_redirects'])

    def test_block_jm_redirect_and_unexpected_routes(self):
        self.job.catalog = ''
        sender = Mock()
        for route in ('/album?id=12345','/chapter','https://other.invalid/search'):
            with self.assertRaises(search.Failure):
                self.job._jm_request(None,sender,route)
        sender.assert_not_called()

    def test_rate_intervals_and_cancellation(self):
        with patch('image_search.time.monotonic',return_value=100), \
                patch.object(self.job.cancelled,'wait',return_value=True) as wait:
            for site, delay in [('JM',2),('SoutuBot',5)]:
                self.job._wait(site)
                with self.assertRaises(search.Cancelled):
                    self.job._wait(site)
                wait.assert_called_with(delay)
        self.job.cancelled.set()
        with patch('requests.adapters.HTTPAdapter.send') as send:
            with self.assertRaises(search.Cancelled):
                self.job.run(self.pic,Mock())
            send.assert_not_called()

    def test_results_expire_and_do_not_store_plain_title_or_path(self):
        item = Result(matches=(Match('12345','PrivateTitle',88,1,'12345'),))
        with patch('image_search.time.time',return_value=100):
            self.job.cache.put('digest',item)
        raw = self.job.cache.path.read_text('utf-8')
        for part in ('PrivateTitle','private-name','12345"',str(self.home)):
            self.assertNotIn(part,raw)
        with patch('image_search.time.time',return_value=100+search.TTL-1):
            self.assertEqual(search.Cache(self.home).get('digest')[0],replace(item,cached=True))
        with patch('image_search.time.time',return_value=100+search.TTL):
            self.assertIsNone(search.Cache(self.home).get('digest'))

    def test_title_failure_reuses_only_soutu_result_and_success_skips_network(self):
        clue = parse(hit(88,eh(B)))
        book = Match('180183',B,88,1,'180183')
        with patch.object(search.Search,'_picture',return_value=clue) as upload:
            with patch.object(search.Search,'_lookup',side_effect=search.Failure('JM 拒绝访问')):
                result = self.job.run(self.pic,Mock())
                self.assertFalse(result.matches)
                self.assertTrue(result.warning)
            with patch.object(search.Search,'_lookup',side_effect=lambda clue,items:items.append(book)) as lookup:
                self.assertEqual(search.Search(self.home).run(self.pic,Mock()).matches,(book,))
                self.assertTrue(search.Search(self.home).run(self.pic,Mock()).cached)
                lookup.assert_called_once()
            upload.assert_called_once()

    def test_catalog_failure_does_not_expose_raw_chapter(self):
        with patch.object(self.job,'_picture',return_value=parse(hit(80,jm('1452134')))), \
                patch.object(self.job,'_lookup',side_effect=RuntimeError('private-url')):
            result = self.job.run(self.pic,Mock())
            self.assertEqual(result.matches,())
            self.assertNotIn('private-url',result.warning)

    def test_cached_chapter_survives_reopening(self):
        item=Result((Match('127099','示例',73.99,26,'127099',9,'131012'),))
        self.job.cache.put('digest',item)
        cached,done=search.Cache(self.home).get('digest')
        self.assertTrue(done)
        self.assertEqual(cached.matches,item.matches)

    def test_partial_and_corrupt_data_are_not_reused(self):
        self.job.cache.path.write_text('broken',encoding='utf-8')
        self.assertIsNone(search.Cache(self.home).get('x'))
        with patch.object(search.Search,'_picture',return_value=Result(partial=True)) as upload:
            self.job.run(self.pic,Mock())
            self.job.run(self.pic,Mock())
            self.assertEqual(upload.call_count,2)


if __name__ == '__main__':
    unittest.main()
