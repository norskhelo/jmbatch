"""Pixel checks for center cropping and the actual library's cached list covers."""
import io
import tempfile
import threading
import time
import tkinter as tk
import unittest
import zipfile
from pathlib import Path
from types import SimpleNamespace
from PIL import Image, ImageTk
from covers import fit_cover
from cover_cache import CoverCache
from collection_covers import load_collection_cover
from library import Library
from library_ui import LibraryWindow


def landscape():
    image=Image.new('RGB',(240,96),'red')
    image.paste('green',(72,0,168,96))
    image.paste('blue',(168,0,240,96))
    return image


class CoverPresentationTests(unittest.TestCase):
    def test_scrolling_drops_waiting_jobs_and_only_fills_the_stopped_viewport(self):
        with tempfile.TemporaryDirectory() as folder:
            library = Library(Path(folder))
            library.collections = {f'collection:{i}': f'Folder {i:03}' for i in range(100)}
            root = tk.Tk()
            root.withdraw()
            gate = threading.Event()
            calls = []
            def load(path, fmt):
                calls.append(path)
                gate.wait(5)
                return landscape()
            def pump(until):
                deadline = time.monotonic() + 5
                while not until() and time.monotonic() < deadline:
                    root.update()
                    time.sleep(.005)
                self.assertTrue(until())
            try:
                app = SimpleNamespace(root=root, engine=SimpleNamespace(library=library, tasks=[]))
                ui = LibraryWindow(app)
                ui.cover_worker.loader = load
                pump(lambda: bool(calls))
                self.assertGreater(ui.cover_worker.jobs.qsize(), 0)
                ui.tree.yview_moveto(.35)
                root.update_idletasks()
                self.assertTrue(ui.cover_worker.jobs.empty())
                gate.set()
                # Several changes span more than one normal polling period.
                for n in range(6):
                    ui.tree.yview_moveto(.4 + n*.08)
                    root.update()
                    time.sleep(.025)
                self.assertEqual(len(calls), 1)
                final = set(ui.tree.visible_keys())
                pump(lambda: final <= ui.cover_images.keys())
                self.assertEqual(len(calls), 1 + len(final))
                first = next(iter(final))
                retained = ui.cover_images[first]
                ui.tree.yview_moveto(0)
                root.update_idletasks()
                ui.tree.yview_moveto(.8)
                root.update_idletasks()
                self.assertIs(ui.cover_images[first], retained)
            finally:
                gate.set()
                root.destroy()

    def test_every_slot_fills_proportionally_from_center_and_preserves_source(self):
        for size in ((240,96),(48,192),(72,96)):
            image=landscape() if size[0]>size[1] else Image.new('RGB',size,'green')
            original=image.tobytes()
            for slot in ((54,72),(72,96),(56,70),(227,303)):
                result=fit_cover(image,slot)
                self.assertEqual(result.size,slot)
                self.assertEqual(result.getpixel((slot[0]//2,slot[1]//2)),(0,128,0))
                self.assertEqual(image.tobytes(),original)

    def test_collection_cells_fill_without_covering_neighbors_or_gaps(self):
        colors = [(0,128,0), (0,0,255), (255,0,0), (255,255,0)]
        sources = [landscape()] + [Image.new('RGB', (48,192), c) for c in colors[1:]]
        before = [source.tobytes() for source in sources]
        for count, expected in enumerate(((0,0,0,0),(0,1,0,1),(0,1,0,2),(0,1,2,3)), 1):
            preview = load_collection_cover([(i,'image') for i in range(count)], lambda n,fmt:sources[n])
            for y in (0,47,48,95):
                for x in (0,35,36,71):
                    slot = (y >= 48)*2 + (x >= 36)
                    self.assertEqual(preview.getpixel((x,y)),colors[expected[slot]])
        self.assertEqual([source.tobytes() for source in sources],before)

    def test_collection_uses_available_covers_and_empty_placeholder(self):
        items = [(i,'image') for i in range(4)]
        preview = load_collection_cover(items, lambda i,_: landscape() if i == 2 else None)
        self.assertEqual(preview.getpixel((1,1)), (0,128,0))
        self.assertEqual(preview.getpixel((70,94)), (0,128,0))
        empty = load_collection_cover(items, lambda *_: None)
        self.assertNotEqual(empty.getpixel((36,48)), empty.getpixel((0,0)))

    def test_library_list_uses_existing_uncropped_disk_cache(self):
        with tempfile.TemporaryDirectory() as folder:
            home=Path(folder);path=home/'first.zip'
            data=io.BytesIO();landscape().save(data,format='PNG')
            with zipfile.ZipFile(path,'w') as archive:archive.writestr('00001.png',data.getvalue())
            cache=CoverCache(home);raw=cache.load(path,'zip')
            self.assertGreater(raw.width/raw.height,2)
            cached=cache.file(path,'zip').read_bytes()
            library=Library(home);key=library.key(path)
            library.entries[key]=dict(path=str(path),root=str(home),id='1',title='Landscape',format='zip',favorite=False)
            root=tk.Tk();root.withdraw()
            try:
                app=SimpleNamespace(root=root,engine=SimpleNamespace(library=library,tasks=[]),read_comic=lambda key:None)
                ui=LibraryWindow(app)
                until=time.monotonic()+5
                while (key not in ui.cover_images or ui.cover_images[key] is ui.cover_placeholder) and time.monotonic()<until:
                    root.update();time.sleep(.01)
                image=ImageTk.getimage(ui.cover_images[key])
                self.assertEqual(image.size,(72,96))
                for xy in ((4,4),(36,48),(67,91)):
                    self.assertEqual(image.getpixel(xy)[:3],(0,128,0))
                self.assertEqual(cache.file(path,'zip').read_bytes(),cached)
            finally:
                root.destroy()

    def test_membership_updates_only_the_affected_mosaic(self):
        with tempfile.TemporaryDirectory() as folder:
            home = Path(folder)
            library = Library(home)
            a = library.create_collection("A")
            b = library.create_collection("B")
            for i, (destination, color) in enumerate(((a, "red"), (b, "blue"), ("", "lime"))):
                path = home / f"{i}.zip"
                data = io.BytesIO()
                Image.new("RGB", (72, 96), color).save(data, format="PNG")
                with zipfile.ZipFile(path, "w") as archive:
                    archive.writestr("00001.png", data.getvalue())
                key = library.key(path)
                library.entries[key] = dict(path=str(path), root=str(home), id=str(i), title=str(i),
                                            collection=destination, format="zip", favorite=False,
                                            page_count=1, chapter_count=1)
            root = tk.Tk()
            root.withdraw()
            try:
                ui = LibraryWindow(SimpleNamespace(root=root, engine=SimpleNamespace(library=library, tasks=[])))
                def wait_for_covers():
                    until = time.monotonic() + 5
                    while not {a, b} <= ui.cover_images.keys() and time.monotonic() < until:
                        root.update()
                        time.sleep(.005)
                    self.assertTrue({a, b} <= ui.cover_images.keys())
                wait_for_covers()
                retained = ui.cover_images[b]
                self.assertEqual(ImageTk.getimage(ui.cover_images[a]).getpixel((5, 48))[:3], (255, 0, 0))
                library.move_to_collection([key], a)
                ui.render()
                wait_for_covers()
                self.assertIs(ui.cover_images[b], retained)
                self.assertEqual(ImageTk.getimage(ui.cover_images[a]).getpixel((5, 48))[:3], (0, 255, 0))
                self.assertEqual(ImageTk.getimage(ui.cover_images[a]).getpixel((65, 48))[:3], (255, 0, 0))
                target = CoverCache(home).file(a, "collection")
                self.assertTrue(target.exists())
                library.delete_collection(a)
                self.assertFalse(target.exists())
            finally:
                root.destroy()
