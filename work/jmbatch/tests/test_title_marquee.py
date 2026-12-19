"""Exercise clipped title animation and the card interactions underneath it."""
import tkinter as tk
import unittest
from display_view import DisplayView


class TitleMarqueeTest(unittest.TestCase):
    def setUp(self):
        self.root=tk.Tk();self.root.geometry('420x400')
        self.errors=[];self.root.report_callback_exception=lambda *args:self.errors.append(args)
        self.view=DisplayView(self.root,kind='library',columns=tuple('abcd'),selectmode='extended')
        self.view.pack(fill='both',expand=True)
        for i in range(40):
            self.view.insert('', 'end',iid=str(i),values=('',str(i),'短标题' if i==1 else '完整的长标题\nwith a long ending 终点','ZIP'))
        self.view.set_mode('tiles');self.root.update()

    def tearDown(self):
        self.root.destroy()
        self.assertFalse(self.errors,self.errors)

    def test_single_line_long_title_moves_short_title_stays_and_refresh_keeps_phase(self):
        long=self.view.title_views['0'];short=self.view.title_views['1']
        self.assertNotIn('\n',long.itemcget(long.text_item,'text'))
        self.assertIn('终点',long.itemcget(long.text_item,'text'))
        self.assertGreater(long.overflow,0);self.assertEqual(short.overflow,0)
        long.animate(long.started+1.5);short.animate(short.started+1.5)
        self.assertLess(long.coords(long.text_item)[0],0)
        left, _, right, _ = short.bbox(short.text_item)
        self.assertAlmostEqual((left + right) / 2, short.winfo_width() / 2, delta=1)
        long.animate(long.started+1+long.overflow/30+.5)
        self.assertAlmostEqual(long.coords(long.text_item)[0],1-long.overflow)
        started=long.started
        self.view.item('0',values=('★','0','完整的长标题\nwith a long ending 终点','ZIP'));self.root.update()
        self.assertIs(long,self.view.title_views['0']);self.assertEqual(long.started,started)
        self.assertEqual(long.winfo_width(),self.view.cover_width)
        self.assertEqual(long.winfo_height(),self.view.tile_font.metrics('linespace'))

    def test_folder_and_comic_titles_recenter_after_resize(self):
        title = '海边的书店与灯塔'
        self.view.item('0', values=('', '12 册', title, '收藏夹'))
        self.view.item('1', values=('★', '990006', title, 'ZIP'))
        for width, scrolling in [(720, False), (340, True), (840, False)]:
            self.root.geometry(f'{width}x400')
            self.root.update()
            for key in ('0', '1'):
                label = self.view.title_views[key]
                self.assertEqual(label.overflow > 0, scrolling)
                label.animate(label.started)
                if scrolling:
                    self.assertEqual(label.coords(label.text_item)[0], 1)
                    label.animate(label.started + 1.5)
                    self.assertLess(label.coords(label.text_item)[0], 1)
                else:
                    left, _, right, _ = label.bbox(label.text_item)
                    self.assertAlmostEqual((left + right) / 2, self.view.cover_width / 2, delta=1)

    def test_title_pointer_events_keep_parent_coordinates_and_scroll(self):
        title=self.view.title_views['1'];events=[]
        self.view.canvas.bind('<ButtonPress-1>',lambda e:events.append(('press',self.view.identify_at(e.x,e.y))),add='+')
        self.view.canvas.bind('<ButtonRelease-1>',lambda e:events.append(('release',self.view.identify_at(e.x,e.y))),add='+')
        title.event_generate('<ButtonPress-1>',x=4,y=4,time=1000);self.root.update()
        title.event_generate('<ButtonRelease-1>',x=4,y=4,time=1100);self.root.update()
        self.assertEqual(events,[('press','1'),('release','1')])
        self.assertEqual(self.view.selection(),('1',))
        before=self.view.canvas.yview()
        title.event_generate('<MouseWheel>',x=4,y=4,delta=-120,time=1500);self.root.update()
        self.assertGreater(self.view.canvas.yview()[0],before[0])

    def test_offscreen_titles_and_animation_are_cleaned_up(self):
        old=self.view.title_views['0'];self.assertIsNotNone(self.view.marquee_timer)
        self.view.yview_moveto(.8);self.root.update()
        self.assertFalse(old.winfo_exists())
        self.assertEqual(set(self.view.title_views),set(self.view.visible_keys()))
        self.view.set_mode('list');self.root.update()
        self.assertFalse(self.view.title_views);self.assertIsNone(self.view.marquee_timer)
        self.view.set_mode('tiles');self.root.update()
        self.assertTrue(self.view.title_views);self.assertIsNotNone(self.view.marquee_timer)
