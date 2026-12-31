import unittest

import bench


class BenchmarkParsingTest(unittest.TestCase):
    def test_frame_columns_can_change_between_windows(self):
        data = """---PROFILEDATA---
Flags,IntendedVsync,Vsync,FrameCompleted
0,1000000,2000000,18000000
---PROFILEDATA---
---PROFILEDATA---
Flags,FrameTimelineVsyncId,IntendedVsync,FrameCompleted,DisplayPresentTime,
0,55,2000000,22000000,24000000,
1,55,2000000,99000000,99000000,
0,56,2000000,9223372036854775807,0,
0,57,2000000,
---PROFILEDATA---"""
        self.assertEqual(bench.parse_framestats(data), [17, 20])

    def test_cumulative_count_survives_frame_history_wrap(self):
        self.assertEqual(bench.framestat_frame_count("Total frames rendered: 326"), 326)

    def test_pss_formats(self):
        self.assertEqual(bench.parse_pss_mb("  TOTAL PSS: 153600  TOTAL RSS: 198144"), 150)
        self.assertEqual(bench.parse_pss_mb(" TOTAL 102400 0 0"), 100)
        self.assertIsNone(bench.parse_pss_mb("No process"))
