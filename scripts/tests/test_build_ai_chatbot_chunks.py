import sys
import unittest
from pathlib import Path


ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "scripts"))

from build_ai_chatbot_chunks import build_chunks, load_catalog  # noqa: E402


class CatalogTest(unittest.TestCase):
    def test_curated_demo_catalog_has_fifty_sourced_entries(self):
        entries, sources = load_catalog(
            ROOT / "docs" / "ai-chatbot-demo-catalog.psv",
            ROOT / "docs" / "ai-chatbot-demo-sources.json",
        )
        self.assertEqual(len(entries), 50)
        self.assertEqual(sum(e["category"] == "clinic_faq" for e in entries), 10)
        self.assertEqual(sum(e["category"] == "pet_care" for e in entries), 40)
        self.assertEqual(len({e["id"] for e in entries}), 50)
        self.assertTrue(all(e["source"] in sources for e in entries))

        chunks = build_chunks(entries, sources)
        self.assertEqual(len(chunks), 50)
        self.assertTrue(all(c["metadata"]["source_file"] for c in chunks))
        self.assertTrue(all(c["metadata"]["category"] in {"clinic_faq", "pet_care"} for c in chunks))
        care = [c for c in chunks if c["metadata"]["category"] == "pet_care"]
        self.assertTrue(all(c["metadata"]["source_file"].startswith("https://") for c in care))


if __name__ == "__main__":
    unittest.main()
