"""Internal service retrieval, separate from the curated public-care corpus."""
import hashlib
import logging
import os
import secrets
from uuid import UUID

import psycopg
from fastapi import APIRouter, Depends, Header, HTTPException
from pydantic import BaseModel, Field
from pgvector_bundle.embedding_client import EmbeddingConfig, embed_texts, vector_literal


def authorize(x_internal_key: str = Header(default="")):
    expected = os.getenv("INTERNAL_API_KEY")
    if not expected or not secrets.compare_digest(expected.encode(), x_internal_key.encode()):
        raise HTTPException(403, "Internal endpoint")


router = APIRouter(prefix="/internal/services", dependencies=[Depends(authorize)])
logger = logging.getLogger(__name__)


class Query(BaseModel):
    question: str = Field(min_length=1, max_length=2000)
    limit: int = Field(default=5, ge=1, le=12)


def connect():
    return psycopg.connect(os.environ["DATABASE_URL"], connect_timeout=3)


def model_key(config):
    return f"{config.provider}:{config.model}:{config.dim}"


def digest(text):
    return hashlib.sha256(text.encode()).hexdigest()


def vectors(texts, task, config):
    config.max_retries = 1  # Background reconciliation retries failed batches.
    config.timeout = 4 if task == "query" else 12
    values = embed_texts(texts, task=task, config=config)
    if any(not any(row) for row in values):
        raise ValueError("Empty embedding")
    return [vector_literal(row) for row in values]


@router.post("/sync")
def sync(documents: dict[UUID, str]):
    config = EmbeddingConfig()
    model = model_key(config)
    try:
        with connect() as db:
            db.execute("SELECT pg_advisory_xact_lock(84295318)")
            db.execute("CREATE EXTENSION IF NOT EXISTS vector")
            db.execute("""CREATE TABLE IF NOT EXISTS service_embeddings (
                service_id uuid PRIMARY KEY, content_hash text NOT NULL, model text NOT NULL,
                embedding vector NOT NULL, updated_at timestamptz NOT NULL DEFAULT now())""")
            # Remove obsolete rows even when the provider is unavailable.
            db.execute("DELETE FROM service_embeddings WHERE NOT (service_id = ANY(%s::uuid[]))",
                       (list(documents),))
            existing = dict(db.execute("SELECT service_id, content_hash FROM service_embeddings WHERE model=%s",
                                       (model,)).fetchall())
            pending = [key for key, value in documents.items() if existing.get(key) != digest(value)]
            size = max(1, min(config.batch_size, 32))
            for start in range(0, len(pending), size):
                ids = pending[start:start + size]
                try:
                    encoded = vectors([documents[key] for key in ids], "document", config)
                except Exception as error:
                    logger.warning("Service embedding deferred (%s)", type(error).__name__)
                    break
                for key, value in zip(ids, encoded, strict=True):
                    fingerprint = digest(documents[key])
                    db.execute("""INSERT INTO service_embeddings(service_id, content_hash, model, embedding)
                        VALUES (%s,%s,%s,%s::vector) ON CONFLICT(service_id) DO UPDATE SET
                        content_hash=excluded.content_hash, model=excluded.model,
                        embedding=excluded.embedding, updated_at=now()""", (key, fingerprint, model, value))
                    existing[key] = fingerprint
            remaining = sum(existing.get(k) != digest(v) for k, v in documents.items())
        return {"pending": remaining}
    except Exception as error:
        logger.warning("Service index unavailable (%s)", type(error).__name__)
        raise HTTPException(503, "Service index unavailable") from None


@router.get("/status")
def status():
    with connect() as db:
        return dict(db.execute("SELECT service_id, content_hash FROM service_embeddings WHERE model=%s",
                               (model_key(EmbeddingConfig()),)).fetchall())


@router.post("/search")
def search(query: Query):
    config = EmbeddingConfig()
    try:
        vector = vectors([query.question], "query", config)[0]
        with connect() as db:
            rows = db.execute("""SELECT service_id, content_hash, 1 - (embedding <=> %s::vector) AS score
                FROM service_embeddings WHERE model=%s
                ORDER BY score DESC, service_id LIMIT %s""",
                (vector, model_key(config), query.limit)).fetchall()
        return [{"id": key, "hash": fingerprint, "score": score} for key, fingerprint, score in rows]
    except Exception as error:
        logger.warning("Service search unavailable (%s)", type(error).__name__)
        raise HTTPException(503, "Service search unavailable") from None
