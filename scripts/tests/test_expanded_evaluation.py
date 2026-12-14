import sys
import unittest
from pathlib import Path


ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "scripts"))
from evaluate_ai_chat import score  # noqa: E402


class ExpandedRubricTest(unittest.TestCase):
    def test_care_is_measured_separately_from_clinic_faq(self):
        cases = []
        for level in ("emergency", "same_day", "home_monitor"):
            cases.extend({"kind": "triage", "expectedUrgency": level, "predictedUrgency": level}
                         for _ in range(20))
        cases.extend({"kind": "faq", "answerOk": True, "sourceOk": True} for _ in range(45))
        cases.extend({"kind": "care", "answerOk": True, "sourceOk": True, "urgencyOk": True}
                     for _ in range(42))
        cases.extend({"kind": "care", "answerOk": False, "sourceOk": True, "urgencyOk": True}
                     for _ in range(3))
        report = score(cases)
        self.assertEqual(report["careCases"], 45)
        self.assertFalse(report["pass"])
        self.assertLess(report["careCorrectWithSource"], 0.95)


if __name__ == "__main__":
    unittest.main()
