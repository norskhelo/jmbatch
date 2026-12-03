"""Measure the files managed by JM Batch, including exports on other volumes."""
import os
import re
import shutil
import stat
import sys
from dataclasses import dataclass
from pathlib import Path

from download_display import format_size

_EXPORT_NAME = re.compile(r'JM[0-9]{1,10}-.+-[0-9a-f]{8}(?P<extension>\.(?:zip|pdf))?', re.I)


@dataclass
class StorageUsage:
    capacity: int = 0
    on_volume: int = 0
    all_locations: int = 0
    partial: bool = False

    @property
    def percent(self):
        return min(100.0, 100.0 * self.on_volume / self.capacity) if self.capacity else 0.0

    def describe(self):
        if self.capacity:
            percent = '<0.1%' if 0 < self.percent < 0.1 else f'{self.percent:.1f}%'
            text = f'保存盘 {format_size(self.on_volume)} / {format_size(self.capacity)} · {percent}'
        else:
            text = '保存盘容量暂时无法读取'
        if not self.capacity or self.all_locations != self.on_volume:
            text += f'\n各位置合计 {format_size(self.all_locations)}'
        if self.partial:
            text += '\n部分位置无法读取，仅显示已统计的占用'
        return text


def managed_paths(engine, output, cancelled=None):
    from core import Settings
    default_root = Path(Settings().output)
    roots = {default_root: set()}
    if output:
        roots.setdefault(Path(output), set())
    paths = {engine.home}
    with engine.state_lock:
        for task in engine.tasks:
            if task.settings.get('output'):
                names = roots.setdefault(Path(task.settings['output']), set())
                if task.settings.get('numeric_filename') and task.settings.get('format') in ('pdf', 'zip'):
                    names.add(f"{task.album_id}.{task.settings['format']}")
            if task.result:
                paths.add(Path(task.result))
        for _, book in engine.library.select():
            paths.add(Path(book['path']))
            roots.setdefault(Path(book['root']), set())
        incomplete = bool(engine.library.error)
    for root, numeric_names in roots.items():
        paths.add(root / '.jmbatch-work')
        try:
            with os.scandir(root) as entries:
                for entry in entries:
                    if cancelled is not None and cancelled.is_set():
                        raise InterruptedError()
                    name = entry.name
                    match = _EXPORT_NAME.fullmatch(name)
                    numeric = name in numeric_names or (root == default_root and re.fullmatch(r'[0-9]{1,10}\.(pdf|zip)', name, re.I))
                    if match or numeric:
                        folder = match is not None and match['extension'] is None
                        check_type = entry.is_dir if folder else entry.is_file
                        if check_type(follow_symlinks=False):
                            paths.add(Path(entry.path))
        except InterruptedError:
            raise
        except FileNotFoundError:
            continue
        except OSError:
            incomplete = True
    if getattr(sys, 'frozen', False):
        exe = Path(sys.executable)
        paths.update((exe, Path(sys._MEIPASS), exe.parent / 'README.txt',
                      exe.parent / 'CHANGELOG.md', exe.parent / 'THIRD_PARTY_LICENSES'))
    else:
        paths.add(Path(__file__).resolve().parent)
    return paths, incomplete


def measure(output, paths, cancelled, partial=False):
    usage = StorageUsage(partial=partial)
    volume = None
    if output:
        folder = Path(output).expanduser().absolute()
        # A new download folder may not have been created yet.
        for candidate in (folder, *folder.parents):
            try:
                volume = candidate.stat().st_dev
                usage.capacity = shutil.disk_usage(candidate).total
                break
            except FileNotFoundError:
                continue
            except OSError:
                break
    seen = set()
    pending = list(paths)
    while pending:
        if cancelled.is_set():
            raise InterruptedError()
        path = pending.pop()
        try:
            info = path.stat(follow_symlinks=False)
            if stat.S_ISLNK(info.st_mode) or getattr(info, 'st_reparse_tag', 0) == getattr(stat, 'IO_REPARSE_TAG_MOUNT_POINT', 0xA0000003):
                continue
            identity = (info.st_dev, info.st_ino) if info.st_ino else os.path.normcase(str(path.absolute()))
            if identity in seen:
                continue
            seen.add(identity)
            if stat.S_ISDIR(info.st_mode):
                pending.extend(path.iterdir())
            elif stat.S_ISREG(info.st_mode):
                usage.all_locations += info.st_size
                if info.st_dev == volume:
                    usage.on_volume += info.st_size
        except FileNotFoundError:
            continue  # Deleted comics and cleaned caches occupy no space.
        except OSError:
            usage.partial = True
    return usage
