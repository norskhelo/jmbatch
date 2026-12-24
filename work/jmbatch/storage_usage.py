"""Measure the files managed by JM Batch, including exports on other volumes."""
import os
import re
import shutil
import stat
import sys
from dataclasses import dataclass, field, replace
from pathlib import Path

from download_display import format_size

_EXPORT_NAME = re.compile(r'JM([0-9]{1,10})-(.+)-[0-9a-f]{8}(?P<extension>\.(?:zip|pdf))?', re.I)


@dataclass
class BookUsage:
    title: str
    number: str
    format: str
    size: int = -1  # Unreadable books follow all measured books, including empty ones.
    path: str = ''
    library_key: str = ''

    @classmethod
    def from_path(cls, path, title='', number='', kind=''):
        match = _EXPORT_NAME.fullmatch(path.name)
        if match:
            title = title or match[2]
            number = number or match[1]
        else:
            number = number or (path.stem if path.stem.isdecimal() else '')
        return cls(title.strip() or path.stem, str(number), kind or path.suffix[1:].lower() or 'images',
                   path=str(path))

    @property
    def info(self):
        size = format_size(self.size) if self.size >= 0 else '无法读取'
        return f'{self.number} · {size}' if self.number else size


@dataclass
class StorageUsage:
    capacity: int = 0
    on_volume: int = 0
    all_locations: int = 0
    partial: bool = False
    books: list = field(default_factory=list)
    available: int = -1
    cache_bytes: int = 0

    @property
    def book_bytes(self):
        return sum(book.size for book in self.books if book.size >= 0)

    @property
    def percent(self):
        return min(100.0, 100.0 * self.on_volume / self.capacity) if self.capacity else 0.0

    @property
    def percent_text(self):
        return '<0.1%' if 0 < self.percent < 0.1 else f'{self.percent:.1f}%'

    def notes(self):
        lines = [] if self.capacity else ['保存盘容量暂时无法读取']
        if not self.capacity or self.all_locations != self.on_volume:
            lines.append(f'各位置合计 {format_size(self.all_locations)}')
        if self.partial:
            lines.append('部分位置无法读取，仅显示已统计的占用')
        return '\n'.join(lines)

    def describe(self):
        if not self.capacity:
            return self.notes()
        text = f'保存盘 {format_size(self.on_volume)} / {format_size(self.capacity)} · {self.percent_text}'
        return (text + '\n' + self.notes()).rstrip()


def managed_paths(engine, output, cancelled=None, books=None):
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
                path = Path(task.result)
                paths.add(path)
                if books is not None and task.status == 'done':
                    books[path] = BookUsage.from_path(path, task.title, task.album_id, task.settings['format'])
        for key, book in engine.library.select():
            path = Path(book['path'])
            paths.add(path)
            if books is not None:
                item = BookUsage.from_path(path, book['title'], book['id'], book['format'])
                item.library_key = key
                books[path] = item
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
                            path = Path(entry.path)
                            paths.add(path)
                            if books is not None and path not in books:
                                books[path] = BookUsage.from_path(path, kind='images' if folder else '')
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


def measure(output, paths, cancelled, partial=False, books=None):
    if cancelled.is_set():
        raise InterruptedError()
    usage = StorageUsage(partial=partial)
    volume = None
    if output:
        folder = Path(output).expanduser().absolute()
        # A new download folder may not have been created yet.
        for candidate in (folder, *folder.parents):
            try:
                volume = candidate.stat().st_dev
                disk = shutil.disk_usage(candidate)
                usage.capacity, usage.available = disk.total, disk.free
                break
            except FileNotFoundError:
                continue
            except OSError:
                break
    seen = set()
    books = books or {}
    # Count book roots before containing app directories. The same file must only
    # contribute once, even if the catalogue, a task and a scan all found it.
    for root in sorted(paths, key=lambda path: (path not in books, -len(path.parts), path)):
        start = usage.all_locations
        found = incomplete = False
        pending = [root]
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
                    found = True
                    pending.extend(path.iterdir())
                elif stat.S_ISREG(info.st_mode):
                    found = True
                    usage.all_locations += info.st_size
                    if info.st_dev == volume:
                        usage.on_volume += info.st_size
            except FileNotFoundError:
                continue  # Deleted comics and cleaned caches occupy no space.
            except OSError:
                usage.partial = incomplete = True
        if root in books and (found or incomplete):
            size = -1 if incomplete else usage.all_locations - start
            usage.books.append(replace(books[root], size=size))
        elif root.name == '.jmbatch-work':
            usage.cache_bytes += usage.all_locations - start
    usage.books.sort(key=lambda book: (-book.size, book.title.casefold(), book.number))
    return usage
