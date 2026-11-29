import json
import unittest
from collections import Counter
from pathlib import Path

from evaluate_ai_chat import score


class EvaluationTest(unittest.TestCase):
    def test_demo_corpus_and_rag_chunk_have_explicit_provenance(self):
        root = Path(__file__).resolve().parents[1]
        cases = [json.loads(line) for line in (root / "docs/ai-evaluation-cases-demo.jsonl")
                 .read_text(encoding="utf-8").splitlines()]
        labels = Counter(case.get("expectedUrgency", "faq") for case in cases)
        self.assertEqual(labels, {"emergency": 20, "same_day": 20, "home_monitor": 20, "faq": 30})
        self.assertEqual(len({case["id"] for case in cases}), 90)
        self.assertTrue(all(case["labelOrigin"] == "ai_authored_demo" for case in cases))
        chunks = json.loads((root / "ai/rag/clinic_faq_demo_chunks.json").read_text(encoding="utf-8"))
        self.assertEqual(chunks[0]["metadata"]["category"], "clinic_faq")
        self.assertEqual(chunks[0]["metadata"]["source_file"], "clinic-vaccination-demo-v1.md")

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
