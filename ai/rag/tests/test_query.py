import sys
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import MagicMock, patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import main  # noqa: E402


class QuerySafetyTest(unittest.TestCase):
    def test_species_search_includes_shared_clinic_faq(self):
        conn = MagicMock()
        cursor = conn.cursor.return_value.__enter__.return_value
        cursor.description = []
        cursor.fetchall.return_value = []
        main._run_search(conn, "[0.1]", {"species_values": ["dog"], "category": "clinic_faq"}, 3)
        sql, params = cursor.execute.call_args.args
        self.assertIn("species IS NULL OR species = ANY(%s)", sql)
        self.assertEqual(params[1:3], [["dog"], "clinic_faq"])

    def test_no_retrieved_document_never_asks_llm_to_guess(self):
        with patch.object(main, "_search", return_value=([], SimpleNamespace(model="test"), "question")):
            with patch.object(main, "_ask_groq") as llm:
                result = main.query_rag(main.QueryRequest(question="Lịch tiêm của PetCare?"))
        self.assertEqual(result["sources"], [])
        self.assertIn("Chưa có tài liệu", result["answer"])
        llm.assert_not_called()

    def test_weak_faq_match_does_not_ask_llm_or_claim_source(self):
        row = {"score": 0.01, "source_file": "unrelated.md", "category": "clinic_faq"}
        with patch.object(main, "_search", return_value=([row], SimpleNamespace(model="test"), "question")):
            with patch.object(main, "_ask_groq") as llm:
                result = main.query_rag(main.QueryRequest(question="Lịch tiêm của PetCare?", category="clinic_faq"))
        self.assertEqual(result["sources"], [])
        self.assertIn("Chưa có tài liệu", result["answer"])
        llm.assert_not_called()


if __name__ == "__main__":
    unittest.main()
