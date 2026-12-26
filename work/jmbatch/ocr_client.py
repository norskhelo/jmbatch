"""Serial, cancellable OCR requests. Each batch starts with anonymous UAPI."""
from __future__ import annotations

import io
import json
import math
import threading
from contextlib import closing
from dataclasses import dataclass

import requests
from PIL import Image, ImageOps

import ocr_numbers
from ocr_key import valid_key

UAPI = 'https://uapis.cn/api/v1/image/ocr'
DEEPSEEK = 'https://api.deepseek.com/v1/tools/ocr'
MAX_BYTES = 10_000_000
FORMATS = ('JPEG', 'PNG', 'WEBP', 'BMP', 'GIF', 'TIFF')


class Failure(Exception):
    def __init__(self, message, switch=False):
        super().__init__(message)
        self.switch = switch


class Cancelled(Exception):
    pass


@dataclass(frozen=True)
class Upload:
    data: bytes
    format: str
    width: int
    height: int


@dataclass(frozen=True)
class Selection:
    path: object
    size: tuple[int, int]
    box: tuple[int, int, int, int]


def _pixels(path):
    selection = path if isinstance(path, Selection) else None
    try:
        with Image.open(selection.path if selection else path, formats=FORMATS) as source:
            w, h = source.size
            if w * h > 50_000_000:
                raise Failure('图片太大，请裁剪后重试')
            factor = max(1, math.sqrt(w * h / 6_000_000), max(w, h) / 16384)
            if factor > 1:
                source.thumbnail((max(1, int(w / factor)), max(1, int(h / factor))))
            image = ImageOps.exif_transpose(source)
            if selection:
                left, top, right, bottom = selection.box
                if (image.size != selection.size or not 0 <= left < right <= image.width
                        or not 0 <= top < bottom <= image.height):
                    raise Failure('图片或选区已变化，请重新选图')
                image = image.crop(selection.box)
            if image.has_transparency_data:
                rgba = image.convert('RGBA')
                image = Image.new('RGB', rgba.size, 'white')
                image.paste(rgba, mask=rgba.getchannel('A'))
            elif image.mode != 'RGB':
                image = image.convert('RGB')
            image.info.clear()
            return image
    except (OSError, ValueError, SyntaxError, Image.DecompressionBombError, MemoryError):
        raise Failure('无法读取图片，请裁剪或更换图片') from None


def prepare(path) -> Upload:
    # Never send the source file, its name, metadata, or extra animation frames.
    with _pixels(path) as image:
        for fmt, quality in [('png', None), ('jpeg', 95), ('jpeg', 88)]:
            out = io.BytesIO()
            image.save(out, format=fmt, **({'quality': quality} if quality else {}))
            if out.tell() <= MAX_BYTES:
                return Upload(out.getvalue(), fmt, image.width, image.height)
    raise Failure('图片太大，请裁剪后重试')


def preview(path, hit, width):
    with _pixels(path) as image:
        margin = max(3, round((hit.bottom - hit.top) * image.height * .16))
        top = max(0, int(hit.top * image.height) - margin)
        end = min(image.height, math.ceil(hit.bottom * image.height) + margin)
        strip = image.crop((0, top, image.width, end))
        strip.thumbnail((width, 8192), Image.Resampling.LANCZOS)
        return strip


def _deepseek(data):
    pages = data['pages']
    if not pages:
        raise Failure('DeepSeek 未返回结果')
    hits, warning = [], ''
    for page in pages:
        finish = page.get('finish_reason', 'stop')
        if finish == 'length':
            warning = 'DeepSeek 只返回了部分文字，请核对'
        elif finish != 'stop':
            raise Failure('DeepSeek 未完成识别')
        hits.extend(ocr_numbers.plain(page['text']))
    return hits, warning


class Client:
    def __init__(self, read_key=None):
        self.read_key = read_key
        self.quota_used = False
        self.cancelled = threading.Event()

    def check(self):
        if self.cancelled.is_set():
            raise Cancelled()

    def recognize(self, image, progress):
        self.check()
        reason = 'UAPI 本月免费额度已用完'
        if not self.quota_used:
            progress('UAPI')
            try:
                return self._request(image)
            except Failure as error:
                if not error.switch:
                    raise
                reason = str(error)
        self.check()
        if self.read_key is None:
            raise Failure(reason)
        try:
            token = self.read_key()
            if not valid_key(token):
                raise ValueError()
        except (OSError, ValueError):
            self.read_key = None
            raise Failure(reason + '，请重新配置 DeepSeek 密钥') from None
        self.check()
        progress('DeepSeek')
        try:
            return self._request(image, token)
        except Failure as error:
            raise Failure(f'{reason}。{error}') from None

    def _error(self, status, body, backup):
        provider = 'DeepSeek' if backup else 'UAPI'
        if status == 413:
            return Failure('图片太大，请裁剪后重试')
        if status in (400, 415, 422):
            return Failure(provider + ' 无法读取此图片')
        if backup and status in (401, 402, 403):
            self.read_key = None
            return Failure('DeepSeek 余额不足' if status == 402 else 'DeepSeek 密钥无效或无权限')
        if not backup and (status == 402 or b'VISITOR_MONTHLY_QUOTA_EXHAUSTED' in body):
            self.quota_used = True
            return Failure('UAPI 本月免费额度已用完', True)
        if status == 429:
            return Failure(provider + ' 请求频繁，请稍后再试', True)
        return Failure(provider + ' 暂时不可用', status >= 500 or status in (200, 401, 403, 408))

    def _request(self, image, token=None):
        backup = token is not None
        name = 'DeepSeek' if backup else 'UAPI'
        fields = {'purpose': 'text_recognition'} if backup else {'need_location': 'true', 'enable_cls': 'false'}
        headers = {'Authorization': 'Bearer ' + token} if backup else {}
        files = {'file': ('image.' + image.format, image.data, 'image/' + image.format)}
        try:
            # Send exactly one prepared POST. Bypass session redirect preparation,
            # cookie persistence and ambient .netrc credentials on both providers.
            request = requests.Request('POST', DEEPSEEK if backup else UAPI,
                                       data=fields, files=files, headers=headers).prepare()
            with closing(requests.adapters.HTTPAdapter(max_retries=0)) as adapter:
                self.check()
                with adapter.send(request, stream=True, verify=True, timeout=(12, 185 if backup else 35)) as response:
                    status = response.status_code
                    if 300 <= status < 400 or status in (400, 413, 415, 422):
                        raise self._error(status, b'', backup)
                    body = bytearray()
                    for chunk in response.iter_content(8192):
                        self.check()
                        if len(body) + len(chunk) > 4 * 1024 * 1024:
                            raise Failure('识别内容过多，请分图重试')
                        body.extend(chunk)
            self.check()
            if status != 200:
                raise self._error(status, body, backup)
            data = json.loads(body)
            if 'error' in data or data.get('success', True) is False:
                raise self._error(status, body, backup)
            if backup:
                return _deepseek(data)
            return ocr_numbers.uapi(data, image.width, image.height), ''
        except requests.RequestException:
            raise Failure('无法连接 ' + name, True) from None
        except (ValueError, TypeError, KeyError, AttributeError, OverflowError, RecursionError):
            raise Failure(name + ' 返回格式异常', True) from None
