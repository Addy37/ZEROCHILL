import unittest

from measure_shittok_swipes import percentiles, summarize


class SwipeSummaryTest(unittest.TestCase):
    def test_handoffs_censoring_and_missing_frames(self):
        result = summarize("""READY mode=full
motionCommitMs=33
attempt=1 ready=true outcome=retained downMs=61 selectionMs=0 afterSettleMs=-1
attempt=2 ready=true outcome=rendered downMs=124 selectionMs=41 afterSettleMs=-1
attempt=3 ready=false outcome=interrupted downMs=340 selectionMs=190 afterSettleMs=15
attempt=4 ready=false outcome=rendered downMs=601 selectionMs=317 afterSettleMs=44
window frames=120 overBudget=8 p99Ms=>200 droppedMetricReports=3""", 5)
        self.assertEqual(5, result["injected"])
        self.assertEqual(4, result["selections"])
        self.assertEqual(1, result["outcomes"]["interrupted"])
        self.assertEqual(41, result["prepared"]["selectionMs"]["p95"])
        self.assertEqual(0, result["prepared"]["afterSettleMs"]["n"])
        self.assertEqual(44, result["unprepared"]["afterSettleMs"]["p50"])
        self.assertEqual(">200", result["window"]["p99Ms"])

    def test_empty_and_long_series(self):
        self.assertIsNone(summarize("", 20)["window"])
        self.assertEqual({"n": 0}, percentiles([]))
        self.assertEqual({"n": 500, "p50": 250, "p95": 475, "p99": 495}, percentiles(range(1, 501)))


if __name__ == "__main__":
    unittest.main()
