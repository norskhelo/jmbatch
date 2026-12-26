import unittest

from ui_settings import _section_positions, _section_step


class SettingsNavigationTests(unittest.TestCase):
    def test_short_sections_have_distinct_reachable_stops(self):
        # Measured Tk headings at 600 x 880. None of the final three can reach the top.
        headings = [20, 715, 925, 1004]
        for limit in (266, 467, 46, 3):
            with self.subTest(limit=limit):
                stops = _section_positions(headings, limit)
                self.assertEqual(stops[0], 0)
                self.assertEqual(stops[-1], limit)
                step = _section_step(limit, len(headings))
                self.assertGreater(step, 0)
                for start, end in zip(stops, stops[1:]):
                    self.assertGreaterEqual(end - start, step)

    def test_reachable_headings_keep_the_top_margin(self):
        self.assertEqual(_section_positions([20, 420, 670, 890], 910), [0, 400, 650, 870])

    def test_all_content_visible(self):
        self.assertEqual(_section_positions([20, 715, 925, 1004], 0), [0, 0, 0, 0])
