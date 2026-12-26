"""Offline checks. No request leaves the process, and keys only exist in a test home."""
import io
import json
import os
import tempfile
import unittest
from pathlib import Path
from unittest.mock import Mock, patch

from PIL import Image
import requests

import ocr_numbers as numbers
from ocr_client import Client, UAPI, DEEPSEEK, Cancelled, Failure, Upload, prepare, preview
from ocr_key import OcrKey
from ocr_ui import OcrImport
from core import Settings


def response(status, value):
    result = requests.Response()
    result.status_code = status
    result._content = value if isinstance(value, bytes) else json.dumps(value, ensure_ascii=False).encode()
    result._content_consumed = True
    return result


class Numbers(unittest.TestCase):
    def test_direct_mixed_and_metadata(self):
        text = ('5G 90% 11:11\nNO. 000123\n1. 234567\n2. JM３３４４５５\n前515050 后1234567\n'
                '11分钟9级伤害0464\n2026年12月25日\n12345678\n00000\n小红书号123456')
        self.assertEqual([h.code for h in numbers.plain(text)],
                         ['234567', '334455', '515050', '1234567', '1190464'])

    def test_wrapped_lines_and_coordinates(self):
        def word(text, x, y, w):
            return dict(words=text, location=dict(left=x, top=y, width=w, height=45))
        result = numbers.uapi(dict(words_result=[
            word('22小时', 102, 560, 110), word('618039', 400, 170, 250),
            word('上班14小时，睡觉910小时，摸鱼', 100, 500, 810),
            word('475378', 100, 175, 250), word('CD. 019641', 870, 200, 100)]), 1000, 2000)
        self.assertEqual([h.code for h in result], ['475378', '618039', '1491022'])
        self.assertEqual((result[-1].top, result[-1].bottom), (.25, 605 / 2000))

    def test_duplicates_ranges_drafts_and_corrected_values(self):
        codes = ['234567', '234568', '234569', '045789', '45789', '234569']
        self.assertEqual(numbers.additions(codes, numbers.existing_ids('JM234567-234568')), ['234569', '045789'])
        self.assertEqual(numbers.existing_ids('unfinished-'), set())
        self.assertEqual(numbers.additions(codes, set()), ['234567','234568','234569','045789'])

    def test_image_normalization_and_strip(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp)/'private.jpeg'
            exif = Image.Exif()
            exif[274] = 6
            exif[270] = 'private-marker'
            Image.new('RGB',(200,300),'red').save(path,exif=exif)
            item = prepare(path)
            self.assertEqual((item.width, item.height), (300,200))
            self.assertNotIn(b'private-marker', item.data)
            with Image.open(io.BytesIO(item.data)) as im:
                self.assertFalse(im.getexif())
            with preview(path, numbers.Hit('123456', .25, .5), 300) as strip:
                self.assertEqual(strip.size,(300,66))
            path.write_bytes(b'not an image')
            with self.assertRaises(Failure):
                prepare(path)

    @unittest.skipUnless(os.name=='nt', 'Uses Windows DPAPI')
    def test_private_dpapi_key_round_trip(self):
        with tempfile.TemporaryDirectory() as tmp:
            home = Path(tmp)
            token = 'local-placeholder-for-unit-test'
            key = OcrKey(home)
            self.assertFalse(key.enabled)
            with self.assertRaises(ValueError):
                key.save('bad\nkey', True)
            key.save(token, False)
            self.assertTrue(key.saved)
            with self.assertRaises(ValueError):
                key.read()
            self.assertNotIn(token, key.path.read_text('utf8'))
            self.assertNotIn('ocr', str(Settings().__dict__))
            key.set_enabled(True)
            self.assertEqual(OcrKey(home).read(), token)
            key.save('replacement', True)
            self.assertEqual(OcrKey(home).read(), 'replacement')
            key.clear()
            self.assertFalse(OcrKey(home).saved)
            self.assertFalse(key.path.exists())


class Picker(unittest.TestCase):
    def test_selected_pixels_and_review_use_the_same_frame(self):
        from image_region import drag, selection
        from ocr_client import Selection
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp)/'sample.png'
            im = Image.new('RGB', (400, 240), 'red')
            im.paste('blue', (100, 60, 300, 180))
            im.save(path)
            box = drag((0, 0, 200, 120), (150, 90), (50, 30), 'draw', (200, 120))
            part = selection(path, box, (200, 120), im.size)
            sent = prepare(part)
            self.assertEqual((sent.width, sent.height), (200, 120))
            with Image.open(io.BytesIO(sent.data)) as result:
                self.assertEqual(result.getcolors(), [(24000, (0, 0, 255))])
            with preview(part, Mock(top=.2, bottom=.8), 200) as result:
                self.assertEqual(len(result.getcolors()), 1)
                self.assertEqual(result.getpixel((0, 0)), (0, 0, 255))
            self.assertEqual(drag(box, (70, 45), (0, 0), 'move', (200, 120)), (0, 0, 100, 60))
            self.assertEqual(drag(box, (50, 30), (40, 20), 'lt', (200, 120)), (40, 20, 150, 90))
            with self.assertRaises(Failure):
                prepare(Selection(path, im.size, (0, 0, 0, 1)))

    def test_crop_coordinates_follow_exif_rotation(self):
        from ocr_client import Selection
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp)/'rotated.jpg'
            im = Image.new('RGB', (200, 100), 'red')
            im.paste('blue', (100, 0, 200, 100))
            exif = im.getexif()
            exif[274] = 6
            im.save(path, exif=exif)
            sent = prepare(Selection(path, (100, 200), (0, 110, 100, 200)))
            with Image.open(io.BytesIO(sent.data)) as result:
                self.assertEqual(result.size, (100, 90))
                self.assertGreater(result.getpixel((50, 45))[2], 240)
                self.assertFalse(result.getexif())

    def test_selection_waits_for_confirmation_in_first_seen_order(self):
        job = Mock(spec=OcrImport)
        job.window = Mock()
        files = ('two.png', 'one.jpg', 'two.png')
        with patch('ocr_ui.filedialog.askopenfilenames', return_value=files), patch('ocr_ui.RegionPicker') as picker:
            OcrImport.pick(job)
        job._start.assert_not_called()
        picker.assert_called_once_with(job, [Path('two.png'), Path('one.jpg')], job._start)

    def test_cancelling_picker_does_not_start_or_replace_the_page(self):
        job = Mock(spec=OcrImport)
        job.window = Mock()
        with patch('ocr_ui.filedialog.askopenfilenames', return_value=()):
            OcrImport.pick(job)
        job._start.assert_not_called()
        job._new_page.assert_not_called()


class Transport(unittest.TestCase):
    image = Upload(b'image-only','png',200,300)

    def setUp(self):
        adapter = patch('requests.adapters.HTTPAdapter.send')
        self.send = adapter.start()
        self.addCleanup(adapter.stop)
        self.key = Mock(return_value='test-placeholder')
        self.client = Client(self.key)
        self.providers = []

    def recognize(self):
        return self.client.recognize(self.image, self.providers.append)

    def test_guest_first_does_not_load_key(self):
        self.send.return_value = response(200, {'plain_text':'JM123456'})
        hits, warning = self.recognize()
        self.assertEqual((hits[0].code,warning),('123456',''))
        self.key.assert_not_called()
        request = self.send.call_args.args[0]
        self.assertEqual(request.url, UAPI)
        self.assertNotIn('Authorization',request.headers)
        self.assertNotIn('Cookie',request.headers)
        self.assertIn(b'name="need_location"\r\n\r\ntrue', request.body)
        self.assertIn(b'name="enable_cls"\r\n\r\nfalse',request.body)
        self.assertNotIn(b'purpose', request.body)
        self.assertIn(b'filename="image.png"',request.body)

    def test_paid_only_when_enabled_quota_and_layout_tags(self):
        data = {'pages':[{'text':'<｜ref｜>标题<｜/ref｜><｜box｜>[[123456,2,3,4]]<｜/box｜>\nJM345678\n有435个还有185个',
                          'finish_reason':'length'}]}
        self.send.side_effect = [response(429,b'VISITOR_MONTHLY_QUOTA_EXHAUSTED'),
                                 response(200,data),response(200,data)]
        hits, warning = self.recognize()
        self.assertEqual([h.code for h in hits],['345678','435185'])
        self.assertIn('部分',warning)
        self.recognize()
        self.assertEqual(self.providers,['UAPI','DeepSeek','DeepSeek'])
        self.assertNotIn('Authorization',self.send.call_args_list[0].args[0].headers)
        req = self.send.call_args.args[0]
        self.assertEqual(req.url,DEEPSEEK)
        self.assertEqual(req.headers['Authorization'],'Bearer test-placeholder')
        self.assertIn(b'name="purpose"\r\n\r\ntext_recognition',req.body)
        self.assertNotIn(b'need_location',req.body)
        self.assertNotIn(b'test-placeholder',req.body)

    def test_empty_invalid_and_redirects_do_not_trigger_backup(self):
        self.send.return_value = response(200,{'words_result':[]})
        self.assertEqual(self.recognize(),([], ''))
        for status in [400, 413, 415, 422, 307]:
            reply = response(status,b'failed')
            reply.headers['Location'] = 'https://example.invalid/other'
            self.send.return_value = reply
            with self.assertRaises(Failure):
                self.recognize()
        self.key.assert_not_called()
        self.assertEqual(self.send.call_count,6)

    def test_disabled_and_cancelled(self):
        self.send.return_value = response(503,{})
        with self.assertRaises(Failure):
            Client().recognize(self.image, self.providers.append)
        self.client.cancelled.set()
        with self.assertRaises(Cancelled):
            self.recognize()
        self.key.assert_not_called()
        self.assertEqual(self.send.call_count,1)

    def test_cancel_during_request_blocks_fallback(self):
        def interrupt(*args,**kwargs):
            self.client.cancelled.set()
            raise requests.ReadTimeout()
        self.send.side_effect = interrupt
        with self.assertRaises(Cancelled):
            self.recognize()
        self.key.assert_not_called()

    def test_rejected_key_disabled_for_batch_and_errors_sanitized(self):
        self.send.side_effect = [requests.ConnectionError('secret'),response(401,{'error':'secret'}),
                                 response(500,b'secret')]
        for _ in range(2):
            with self.assertRaises(Failure) as result:
                self.recognize()
            self.assertNotIn('secret',str(result.exception))
        self.assertEqual(self.providers,['UAPI','DeepSeek','UAPI'])
