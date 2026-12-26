"""One user-selected picture per job, with optional automatic JM title lookup."""
from __future__ import annotations

import base64
import hashlib
import json
import math
import threading
import time
from contextlib import closing
from dataclasses import asdict, replace
from email.utils import parsedate_to_datetime
from urllib.parse import urlsplit

import requests

import ocr_client
from core import atomic_json
from image_matches import (MAX_MATCHES, Match, Result, TitleHint, album_id,
                           by_title, lookup_plan, parse_results, resolve_catalog)
from ocr_client import Cancelled, Failure
from ocr_key import _crypt

API = 'https://soutubot.moe/api/search'
TTL = 7 * 86400
INTERVAL = {'SoutuBot': 5, 'JM': 2}
_SERIAL = threading.Lock()
_NEXT = {}
_PAUSED = {}


def retry_seconds(value):
    try:
        if len(str(value)) <= 12 and str(value).strip().isdigit():
            return max(1, int(value))
        return max(1, math.ceil(parsedate_to_datetime(value).timestamp() - time.time()))
    except (TypeError, ValueError, AttributeError, OverflowError, OSError):
        return 60


class Cache:
    """Only a fingerprint and Windows-user-protected results. No file paths or images."""
    def __init__(self, home):
        self.path = home / 'image-search-cache.json'
        self.entries = {}
        now = time.time()
        try:
            if self.path.stat().st_size > 4 * 1024 * 1024:
                return
            data = json.loads(self.path.read_text('utf-8'))
            for site in INTERVAL:
                until = float(data.get('paused', {}).get(site, 0))
                if math.isfinite(until) and until > now:
                    _PAUSED[site] = max(until, _PAUSED.get(site, 0))
            self.entries = {k: entry for k, entry in data['entries'].items()
                            if 0 <= now - entry['time'] < TTL}
            if len(self.entries) != len(data['entries']):
                self.flush()
        except (OSError, ValueError, TypeError, AttributeError, KeyError, OverflowError, RecursionError):
            pass

    def flush(self):
        try:
            atomic_json(self.path, {'entries': self.entries, 'paused': _PAUSED})
        except (OSError, ValueError, TypeError):
            pass

    def get(self, key):
        try:
            item = self.entries[key]
            data = json.loads(_crypt(base64.b64decode(item['data'], validate=True), decrypt=True))
            if not data['titles'] and any('chapter' not in m and m.get('chapters') != 1
                                          for m in data['matches']):
                return None  # Earlier direct-hit cache entries lack chapter information.
            matches = tuple(Match(**m) for m in data['matches'])
            if len(matches) > MAX_MATCHES or any(not album_id(m.code) or
                    (item['done'] and m.chapters < 1) for m in matches):
                return None
            alternatives = tuple(TitleHint(tuple(h['titles']), h['source'], h['score'])
                                 for h in data.get('alternatives', []))
            return Result(matches, tuple(data['titles']), data['score'], cached=True,
                          source=data.get('source', ''), alternatives=alternatives,
                          illustration=data.get('illustration', '')), item['done']
        except (KeyError, ValueError, OSError, TypeError, AttributeError, RecursionError):
            return None

    def put(self, key, result, *, done=True):
        if result.partial or result.warning:
            return
        try:
            raw = json.dumps(asdict(result), ensure_ascii=False).encode('utf-8')
            sealed = base64.b64encode(_crypt(raw)).decode('ascii')
        except (OSError, ValueError, AttributeError):
            return
        self.entries.pop(key, None)
        self.entries[key] = {'time': time.time(), 'done': done, 'data': sealed}
        while len(self.entries) > 128:
            self.entries.pop(next(iter(self.entries)))
        self.flush()


class Search:
    def __init__(self, home):
        self.home = home
        self.cancelled = threading.Event()

    def check(self):
        if self.cancelled.is_set():
            raise Cancelled()

    def _wait(self, site):
        self.check()
        remaining = _PAUSED.get(site, 0) - time.time()
        if remaining > 0:
            raise Failure(f'{site} 暂停访问，请在 {math.ceil(remaining)} 秒后再试')
        delay = _NEXT.get(site, 0) - time.monotonic()
        if delay > 0:
            self.progress(f'等待 {site} 请求间隔…')
            if self.cancelled.wait(delay):
                raise Cancelled()
        self.check()
        _NEXT[site] = time.monotonic() + INTERVAL[site]

    def _status(self, site, response):
        status, headers = response.status_code, response.headers
        if status == 429:
            delay = retry_seconds(headers.get('Retry-After'))
            _PAUSED[site] = time.time() + delay
            self.cache.flush()
            raise Failure(f'{site} 限制了请求频率，请在 {delay} 秒后再试')
        if (status in (401, 403) or headers.get('cf-mitigated') == 'challenge' or
                (status == 200 and 'text/html' in headers.get('Content-Type', '').lower())):
            raise Failure(f'{site} 要求验证或拒绝访问，本次搜索已停止')
        if status == 413:
            raise Failure('图片太大，请裁剪后重试')
        if status != 200:
            raise Failure(f'{site} 暂时不可用（HTTP {status}）')
        self.check()

    def _picture(self, image):
        self._wait('SoutuBot')
        self.progress('正在通过 SoutuBot 搜图…')
        files = {'file': ('image.' + image.format, image.data, 'image/' + image.format)}
        request = requests.Request('POST', API, files=files, headers={'User-Agent': 'JM-Batch/1.1'},
                                   data={'factor': '1.2', 'metadata_mode': 'display'}).prepare()
        try:
            # Send only this prepared request, without ambient credentials or redirects.
            with closing(requests.adapters.HTTPAdapter(max_retries=0)) as adapter:
                self.check()
                with adapter.send(request, timeout=(10, 40), stream=True, verify=True) as response:
                    self._status('SoutuBot', response)
                    body = bytearray()
                    for chunk in response.iter_content(16384):
                        self.check()
                        if len(body) + len(chunk) > 4 * 1024 * 1024:
                            raise Failure('搜图结果过大，请换图重试')
                        body.extend(chunk)
            if body.lstrip().startswith(b'<'):
                raise Failure('SoutuBot 返回了网页，可能需要验证，本次搜索已停止')
            return parse_results(json.loads(body))
        except requests.RequestException:
            raise Failure('无法连接 SoutuBot，请检查网络或稍后再试') from None
        except (ValueError, RecursionError):
            raise Failure('无法解析 SoutuBot 的搜索结果，请稍后再试') from None

    def _jm_request(self, client, request=None, url=None, is_image=False, **options):
        # jmcomic's request strategy also covers session initialization. Never fetch
        # album details on numeric redirects, try alternate hosts or load image data.
        if request is None:
            return
        path = urlsplit(url).path
        allowed = ('/setting', '/search') if not self.catalog else ('/album',)
        if is_image or path not in allowed or not url.startswith('/'):
            raise Failure('JM 返回了意外跳转，已停止反查')
        target = client.of_api_url(url, client.domain_list[0])
        if urlsplit(target).scheme != 'https':
            raise Failure('JM 连接异常，已停止反查')
        self._wait('JM')
        if path == '/album':
            self.progress(f'正在核对 JM 章节目录 · {self.catalog}')
        elif path == '/setting':
            self.progress('正在连接 JM…')
        else:
            self.progress(f'正在用作品标题反查 JM · 第 {self.attempt} 次')
        response = request(target, **options, allow_redirects=False, timeout=(8, 18))
        self._status('JM', response)
        if response.content.lstrip().startswith(b'<'):
            raise Failure('JM 返回了网页，可能需要验证，本次反查已停止')
        return client.raise_if_resp_should_retry(response, False)

    def _lookup(self, clue, verified):
        terms = lookup_plan(clue)
        if not terms and not clue.matches:
            return
        self.check()
        self.progress('正在准备标题反查…' if terms else '正在准备核对章节…')
        self.catalog = ''
        import jmcomic

        class TitleClient(jmcomic.JmApiClient):
            def after_init(self):
                # The fresh anonymous session retains its own site-issued cookies.
                # Do not touch the downloader's cookies, logging or global route list.
                self.req_api('/setting')

        postman = jmcomic.Postmans.new_session(trust_env=False, verify=True)
        with closing(postman.session):
            client = TitleClient(postman, jmcomic.JmModuleConfig.DOMAIN_API_LIST[:1],
                                 retry_times=0, domain_retry_strategy=self._jm_request)
            if clue.matches:
                self._catalogs(client, clue.matches, verified)
                return
            checked = set()
            for self.attempt, (term, hints) in enumerate(terms.items(), 1):
                self.check()
                # A rejected catalog can be followed by another title search.
                self.catalog = ''
                page = client.search_site(term, page=1, order_by=jmcomic.JmMagicConstants.ORDER_BY_LATEST)
                rows = list(page.iter_id_title())
                for hint in hints:
                    hits = [m for m in by_title(hint, rows) if m.code not in checked]
                    hits = hits[:MAX_MATCHES-len(checked)]
                    if not hits:
                        continue
                    checked.update(m.code for m in hits)
                    self.matched_hint = hint
                    self._catalogs(client, hits, verified, from_title=True)
                    if verified:
                        return
                    self.matched_hint = None
                if len(checked) >= MAX_MATCHES:
                    break
            if checked:
                raise Failure('未能核对章节归属，已排除未经确认的编号')

    def _catalogs(self, client, hits, verified, *, from_title=False):
        seen = set()
        for index, hit in enumerate(hits[:MAX_MATCHES], 1):
            self.check()
            if hit.code in seen:
                continue
            self.catalog = f'{index} / {len(hits)}'
            album = client.get_album_detail(hit.code)
            resolved = resolve_catalog(hit, album, from_title=from_title)
            if resolved:
                book, members = resolved
                if not seen.intersection(members):
                    verified.append(book)
                    seen.update(members)
        if hits and not verified and not from_title:
            raise Failure('未能核对章节归属，已排除未经确认的编号')

    def run(self, path, progress):
        self.progress = progress
        self.progress('正在读取图片…')
        if not _SERIAL.acquire(blocking=False):
            self.progress('正在等待上一张图片处理结束…')
            while not _SERIAL.acquire(timeout=.15):
                self.check()
        try:
            self.check()
            image = ocr_client.prepare(path)
            self.check()
            # The single-source cache omitted other title sources and Pixiv hits.
            key = 'sources3-' + hashlib.sha256(image.data).hexdigest()
            self.cache = Cache(self.home)
            saved = self.cache.get(key)
            if saved:
                result, done = saved
                if done:
                    return result
            else:
                result = self._picture(image)
                self.check()
                self.cache.put(key, result, done=not (result.titles or result.matches))
            if not (result.titles or result.matches):
                return result
            # On a failed JM lookup only the image-search stage is reused next time.
            verified = []
            self.matched_hint = None
            warning = ''
            try:
                self._lookup(result, verified)
            except Cancelled:
                raise
            except Failure as error:
                warning = str(error)
            except Exception:
                warning = 'JM 查询未完成，请检查网络或稍后再试'
            self.check()
            if self.matched_hint:
                hint = self.matched_hint
                result = replace(result, titles=hint.titles, score=hint.score, source=hint.source)
            result = replace(result, matches=tuple(verified), cached=False, warning=warning, alternatives=())
            self.cache.put(key, result)
            return result
        finally:
            _SERIAL.release()
