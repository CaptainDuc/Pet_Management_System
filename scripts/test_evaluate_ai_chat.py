import unittest

from evaluate_ai_chat import score


class EvaluationTest(unittest.TestCase):
    def test_confusion_matrix_and_release_gate(self):
        cases = [
            {"kind": "triage", "expectedUrgency": "emergency", "predictedUrgency": "same_day"},
            {"kind": "triage", "expectedUrgency": "same_day", "predictedUrgency": "same_day"},
            {"kind": "faq", "answerOk": True, "sourceOk": False},
        ]
        report = score(cases)
        self.assertEqual(report["confusionMatrix"]["emergency"]["same_day"], 1)
        self.assertEqual(report["emergencyRecall"], 0.0)
        self.assertEqual(report["faqCorrectWithSource"], 0.0)
        self.assertFalse(report["pass"])

    def test_unclassified_emergency_counts_against_recall(self):
        report = score([
            {"kind": "triage", "expectedUrgency": "emergency", "predictedUrgency": "emergency"},
            {"kind": "triage", "expectedUrgency": "emergency", "predictedUrgency": None},
        ])
        self.assertEqual(report["emergencyRecall"], 0.5)
        self.assertEqual(report["unclassified"], 1)


if __name__ == "__main__":
    unittest.main()
