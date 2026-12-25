"""User-scoped Windows DPAPI storage, separate from the settings copied to each task."""
from __future__ import annotations

import base64
import ctypes
import json
import re
from ctypes import wintypes
from pathlib import Path

from core import atomic_json


class _Blob(ctypes.Structure):
    _fields_ = [('size', wintypes.DWORD), ('data', ctypes.c_void_p)]


def _crypt(value: bytes, *, decrypt=False) -> bytes:
    source = ctypes.create_string_buffer(value)
    src = _Blob(len(value), ctypes.addressof(source))
    dest = _Blob()
    crypt = ctypes.WinDLL('crypt32', use_last_error=True)
    free = ctypes.WinDLL('kernel32').LocalFree
    free.argtypes = [ctypes.c_void_p]
    free.restype = ctypes.c_void_p
    call = crypt.CryptUnprotectData if decrypt else crypt.CryptProtectData
    call.argtypes = [ctypes.POINTER(_Blob), ctypes.c_void_p, ctypes.c_void_p, ctypes.c_void_p,
                     ctypes.c_void_p, wintypes.DWORD, ctypes.POINTER(_Blob)]
    call.restype = wintypes.BOOL
    try:
        # CRYPTPROTECT_UI_FORBIDDEN, no machine-wide flag.
        if not call(ctypes.byref(src), None, None, None, None, 1, ctypes.byref(dest)):
            raise ctypes.WinError(ctypes.get_last_error())
        return ctypes.string_at(dest.data, dest.size)
    finally:
        ctypes.memset(src.data, 0, src.size)
        if dest.data:
            ctypes.memset(dest.data, 0, dest.size)
            free(dest.data)


def valid_key(token):
    return isinstance(token, str) and bool(re.fullmatch(r'[!-~]{1,512}', token))


class OcrKey:
    def __init__(self, home: Path):
        self.path = home / 'ocr-private.json'
        self._sealed = ''
        self.enabled = False
        try:
            data = json.loads(self.path.read_text('utf-8'))
            if isinstance(data, dict) and isinstance(data.get('dpapi'), str):
                self._sealed = data['dpapi']
                self.enabled = self.saved and data.get('enabled') is True
        except (OSError, ValueError):
            pass

    @property
    def saved(self):
        return bool(self._sealed)

    def _write(self, sealed, enabled):
        atomic_json(self.path, {'dpapi': sealed, 'enabled': enabled})
        self._sealed, self.enabled = sealed, enabled

    def save(self, token, enabled):
        if not valid_key(token):
            raise ValueError('请填写有效的 DeepSeek API Key')
        sealed = base64.b64encode(_crypt(token.encode('ascii'))).decode('ascii')
        self._write(sealed, bool(enabled))

    def set_enabled(self, enabled):
        if not self.saved:
            raise ValueError('请先保存密钥')
        self._write(self._sealed, bool(enabled))

    def read(self):
        if not self.enabled:
            raise ValueError('备用未启用')
        raw = base64.b64decode(self._sealed, validate=True)
        token = _crypt(raw, decrypt=True).decode('ascii')
        if not valid_key(token):
            raise ValueError('请重新保存密钥')
        return token

    def clear(self):
        self.path.unlink(missing_ok=True)
        self._sealed = ''
        self.enabled = False
