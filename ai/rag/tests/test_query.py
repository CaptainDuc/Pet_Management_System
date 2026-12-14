import json
import os
import sys
import unittest
from contextlib import nullcontext
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import MagicMock, patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import main  # noqa: E402


class QuerySafetyTest(unittest.TestCase):
    def test_routine_questions_and_aliases_return_only_matching_sourced_records(self):
        docs = json.loads((Path(main.__file__).parent / "public_care_demo_chunks.json").read_text(encoding="utf-8"))
        rows = [dict(d["metadata"], chunk_id=d["id"], content=d["content"]) for d in docs] + main.ROUTINE
        self.assertEqual(len({row["chunk_id"] for row in rows}), len(rows))
        with patch.object(main, "_load_public_care_catalog", return_value=rows), \
                patch.object(main, "GROQ_API_KEY", ""), patch.object(main, "_post_json") as model:
            for row in rows:
                aliases = row.get("aliases", main.PUBLIC_ALIASES.get(row["chunk_id"], []))
                for alias in aliases:
                    result = main.query_rag(main.QueryRequest(question=main._question_key(alias), category="pet_care"))
                    self.assertEqual(result["provider"], "catalog_alias", alias)
                    self.assertIsNone(result["model"])
                    self.assertIsNone(result["confidence"])
                    self.assertEqual(result["sources"][0]["chunkId"], row["chunk_id"])
                    self.assertEqual(result["sources"][0]["sourceUrl"], row["source_file"])
                    self.assertIn(result["answer"], row["content"])
            for row in main.ROUTINE:
                question = row["content"].splitlines()[0].removeprefix("Câu hỏi: ")
                self.assertEqual(main._select_public_care(question, rows)[2], "catalog_exact")
                other = "cat" if row["species"] == "dog" else "dog"
                self.assertIsNone(main._select_public_care(question, rows, other))
            model.assert_not_called()

    def test_truncated_answers_and_document_ids_are_discarded(self):
        partial = {"choices": [{"finish_reason": "length", "message": {"content": "care_1"}}]}
        row = dict(chunk_id="care_1", source_file="https://example.org/storage",
                   content="Câu hỏi: Giữ lại túi không?\nTrả lời tham khảo: Xem bao bì.")
        with patch.object(main, "GROQ_API_KEY", "test"), patch.object(main, "_post_json", return_value=partial):
            self.assertIsNone(main._select_public_care("Câu hỏi khác", [row]))
            self.assertIsNone(main._translate_for_search("Câu hỏi khác"))
            with self.assertRaises(RuntimeError):
                main._ask_groq("Câu hỏi khác", "Đoạn trích")

    def test_catalog_questions_match_without_a_model_and_keep_the_original_source(self):
        docs = json.loads((Path(main.__file__).parent / "public_care_demo_chunks.json").read_text(encoding="utf-8"))
        rows = [dict(d["metadata"], chunk_id=d["id"], content=d["content"]) for d in docs]
        # Opt in to verifying the deployed index against the repository fixture.
        source = (nullcontext() if os.getenv("PETCARE_TEST_RAG_CATALOG") == "1" else
                  patch.object(main, "_load_public_care_catalog", return_value=rows))
        with source, patch.object(main, "GROQ_API_KEY", ""), patch.object(main, "_post_json") as model:
            self.assertTrue(rows)
            for row in rows:
                question, answer = row["content"].split("\nTrả lời tham khảo: ")
                query = question.removeprefix("Câu hỏi: ").upper().rstrip("?") + " !"
                for text in (query, main._question_key(query)):
                    result = main.query_rag(main.QueryRequest(question=text, category="pet_care"))
                    self.assertEqual(result["provider"], "catalog_exact", text)
                    self.assertEqual(result["answer"], answer)
                    self.assertEqual(result["sources"][0]["sourceUrl"], row["source_file"])
                    self.assertEqual(result["sources"][0]["chunkId"], row["chunk_id"])
            model.assert_not_called()

    def test_species_filter_and_unaccented_lookup(self):
        self.assertEqual(main._detect_species("Làm sao cắt móng cho bé?", "DOG"), "dog")
        self.assertEqual(main._detect_species("Chải lông cho mèo", "dog"), "cat")
        self.assertIsNone(main._detect_species("Can dogs and cats share a bowl?", "dog"))
        self.assertIsNone(main._detect_species("catalog", None))
        self.assertEqual(main._detect_species("cat mong cho be", "DOG"), "dog")
        self.assertEqual(main._detect_species("cat tia long cho meo", "dog"), "cat")
        self.assertEqual(main._detect_species("my cat is thirsty", "dog"), "cat")
        cat = dict(chunk_id="cat", species="cat", source_file="https://example.org/cat",
                   content="Câu hỏi: Chăm sóc bé thế nào?\nTrả lời tham khảo: A")
        dog = dict(cat, chunk_id="dog", species="dog", source_file="https://example.org/dog")
        rows = [cat, dog]
        with patch.object(main, "GROQ_API_KEY", "test"), patch.object(main, "_post_json") as model:
            self.assertEqual(main._select_public_care("cham soc be the nao", rows, "dog")[0], dog)
            model.assert_not_called()
            model.return_value = {"choices": [{"message": {"content": "cat"}}]}
            self.assertIsNone(main._select_public_care("Một câu hỏi khác", rows, "dog"))
            self.assertNotIn("cat |", model.call_args.args[2]["messages"][0]["content"])

    def test_only_documents_in_the_final_context_are_cited(self):
        rows = [dict(chunk_id="blank", content=" ", score=0.99),
                dict(chunk_id="too_long", content="x" * 200, score=0.95),
                dict(chunk_id="kept", content="short", score=0.72)]
        with patch.object(main, "MAX_CONTEXT_CHARS", 100), \
                patch.object(main, "_search", return_value=(rows, SimpleNamespace(model="test"), "test")), \
                patch.object(main, "_ask_groq", return_value=("Đã tra cứu.", "test")) as model:
            result = main.query_rag(main.QueryRequest(question="test"))
            self.assertEqual([s["chunkId"] for s in result["sources"]], ["kept"])
            self.assertEqual(result["confidence"], 0.72)
            self.assertTrue(model.call_args.args[1].startswith("[1]"))
            self.assertNotIn("xxx", model.call_args.args[1])

    def test_model_abstention_does_not_force_a_second_answer(self):
        rows = [dict(chunk_id="test", content="A document", score=0.95)]
        with patch.object(main, "_search", return_value=(rows, SimpleNamespace(model="test"), "test")), \
                patch.object(main, "_ask_groq", return_value=("Không có thông tin.", "test")) as model:
            result = main.query_rag(main.QueryRequest(question="test", category="clinic_faq"))
            self.assertEqual(result["sources"], [])
            model.assert_called_once()

    def test_invalid_links_and_provider_errors_do_not_reach_clients(self):
        for url in ["https:///incomplete", "https://me:pass@example.org", "http://example.org", "https://a b",
                    "https://example.org:abc", "https://example.org:99999", "https://example.org:\x00", "https://a\\b"]:
            self.assertIsNone(main._public_link(url))
        with patch.object(main, "_load_public_care_catalog", side_effect=RuntimeError("test-secret")):
            with self.assertRaises(main.HTTPException) as error:
                main.query_rag(main.QueryRequest(question="test", category="pet_care"))
            self.assertEqual(error.exception.status_code, 502)
            self.assertNotIn("test-secret", error.exception.detail)

    def test_mismatched_index_stops_before_requesting_a_vector(self):
        config = SimpleNamespace(provider="gemini", model="gemini-embedding-001", dim=768)
        meta = {"embedding_provider": config.provider, "embedding_model": config.model, "embedding_dim": "768"}
        self.assertTrue(main._matches_index(config, meta))
        for key in meta:
            with self.subTest(key=key), patch.object(main, "DATABASE_URL", "test"), \
                    patch.object(main, "EmbeddingConfig") as factory, patch.object(main.psycopg, "connect"), \
                    patch.object(main, "_embedding_meta", return_value={**meta, key: "other"}), \
                    patch.object(main, "embed_texts") as embed:
                factory.return_value.require_key.return_value = config
                with self.assertRaisesRegex(RuntimeError, "chỉ mục"):
                    main._search("test", None, None, 1)
                embed.assert_not_called()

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

    def test_weak_public_care_match_does_not_ask_llm(self):
        row = {"score": 0.01, "source_file": "https://example.org/unrelated", "category": "pet_care"}
        with patch.object(main, "_load_public_care_catalog", return_value=[row]):
            with patch.object(main, "_ask_groq") as llm:
                result = main.query_rag(main.QueryRequest(question="Mèo uống nước ra sao?", category="pet_care"))
        self.assertEqual(result["sources"], [])
        llm.assert_not_called()

    def test_public_care_source_has_clickable_url(self):
        url = "https://example.org/cat-water"
        row = {"score": 0.9, "source_file": url, "category": "pet_care", "chunk_id": "care_01",
               "content": "Câu hỏi: Mèo uống nước ra sao?\nTrả lời tham khảo: Luôn có nước sạch cho mèo.",
               "header_1": "Cat care", "species": "cat"}
        with patch.object(main, "_load_public_care_catalog", return_value=[row]):
            with patch.object(main, "GROQ_API_KEY", "test"):
                with patch.object(main, "_post_json", return_value={"choices": [{"message": {"content": "care_01"}}]}):
                    result = main.query_rag(main.QueryRequest(question="Mèo uống nước ra sao?", category="pet_care"))
        self.assertEqual(result["sources"][0]["sourceUrl"], url)
        self.assertEqual(result["answer"], "Luôn có nước sạch cho mèo.")


if __name__ == "__main__":
    unittest.main()
