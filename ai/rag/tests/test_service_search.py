import os
import sys
import unittest
from contextlib import nullcontext
from pathlib import Path
from unittest.mock import patch
from uuid import uuid4

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import service_search as index
from fastapi import HTTPException


class ServiceIndexTest(unittest.TestCase):
    def test_private_even_if_key_not_configured(self):
        with patch.dict(os.environ, {"INTERNAL_API_KEY": ""}), self.assertRaises(HTTPException):
            index.authorize("")
        with patch.dict(os.environ, {"INTERNAL_API_KEY": "valid"}):
            with self.assertRaises(HTTPException):
                index.authorize("wrong")
            index.authorize("valid")

    @unittest.skipUnless(os.getenv("TEST_PGVECTOR") == "1", "requires local PostgreSQL with vector")
    def test_lifecycle_in_session_local_table(self):
        with index.connect() as db:
            # Shadow the permanent index for every operation in this test.
            db.execute("""CREATE TEMP TABLE service_embeddings (
                service_id uuid PRIMARY KEY, content_hash text, model text,
                embedding vector, updated_at timestamptz DEFAULT now())""")
            with patch.object(index, "connect", return_value=nullcontext(db)), patch.object(index, "vectors") as embed:
                first, second = uuid4(), uuid4()
                docs = {first: "Tắm", second: "Cắt móng"}
                embed.return_value = ["[1,0]", "[0,1]"]
                self.assertEqual(index.sync(docs)["pending"], 0)
                index.sync(docs)
                embed.assert_called_once()
                embed.return_value = ["[0,1]"]
                self.assertEqual(index.search(index.Query(question="móng", limit=1))[0]["id"], second)
                embed.side_effect = TimeoutError
                self.assertEqual(index.sync({first: "Chải"})["pending"], 1)
                self.assertNotIn(second, index.status())
                embed.side_effect = None
                self.assertEqual(index.sync({first: "Chải"})["pending"], 0)
                self.assertEqual(index.status(), {first: index.digest("Chải")})
                index.sync({})
                self.assertEqual(index.status(), {})
