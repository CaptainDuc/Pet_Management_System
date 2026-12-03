"""Validate the demo Q&A catalog and build pgvector input without copying source pages."""

import argparse
import csv
import json
from collections import Counter
from pathlib import Path
from urllib.parse import urlparse


ROOT = Path(__file__).resolve().parents[1]
CATALOG = ROOT / "docs" / "ai-chatbot-demo-catalog.psv"
SOURCES = ROOT / "docs" / "ai-chatbot-demo-sources.json"
RAG_DIR = ROOT / "ai" / "rag"
FIELDS = ("id", "category", "species", "question", "answer", "source")


def load_catalog(catalog_path=CATALOG, sources_path=SOURCES):
    source_document = json.loads(Path(sources_path).read_text(encoding="utf-8"))
    sources = source_document["sources"]
    with Path(catalog_path).open(encoding="utf-8", newline="") as handle:
        reader = csv.DictReader(handle, delimiter="|")
        if tuple(reader.fieldnames or ()) != FIELDS:
            raise ValueError(f"Catalog columns must be {FIELDS}")
        entries = list(reader)

    ids = set()
    for entry in entries:
        if None in entry or any(not entry[field].strip() for field in FIELDS):
            raise ValueError(f"Incomplete catalog row: {entry}")
        if entry["id"] in ids:
            raise ValueError(f"Duplicate catalog ID: {entry['id']}")
        ids.add(entry["id"])
        if entry["category"] not in {"clinic_faq", "pet_care"}:
            raise ValueError(f"Invalid category: {entry['category']}")
        if entry["species"] not in {"dog", "cat", "both"}:
            raise ValueError(f"Invalid species: {entry['species']}")
        source = sources.get(entry["source"])
        if not source:
            raise ValueError(f"Unknown source: {entry['source']}")
        if entry["category"] == "pet_care":
            url = source.get("url", "")
            if urlparse(url).scheme != "https" or not urlparse(url).netloc:
                raise ValueError(f"Public care source needs an HTTPS URL: {entry['source']}")
    return entries, sources


def build_chunks(entries, sources):
    chunks = []
    for entry in entries:
        source = sources[entry["source"]]
        content = f"Câu hỏi: {entry['question']}\nTrả lời tham khảo: {entry['answer']}"
        chunks.append({
            "id": "chatbot_demo_v1_" + entry["id"],
            "content": content,
            "metadata": {
                "category": entry["category"],
                "source_file": source.get("url") or source["sourceFile"],
                "species": entry["species"],
                "Header_1": source["title"],
                "char_count": len(content),
            },
        })
    return chunks


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out-dir", type=Path, default=RAG_DIR)
    args = parser.parse_args()
    entries, sources = load_catalog()
    counts = Counter(entry["category"] for entry in entries)
    if len(entries) != 50 or counts != {"clinic_faq": 10, "pet_care": 40}:
        raise SystemExit(f"Expected 10 clinic and 40 public care entries; got {dict(counts)}")
    chunks = build_chunks(entries, sources)
    args.out_dir.mkdir(parents=True, exist_ok=True)
    for category, filename in (
        ("clinic_faq", "clinic_faq_expanded_demo_chunks.json"),
        ("pet_care", "public_care_demo_chunks.json"),
    ):
        selected = [chunk for chunk in chunks if chunk["metadata"]["category"] == category]
        (args.out_dir / filename).write_text(
            json.dumps(selected, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
        )
        print(f"{filename}: {len(selected)} chunks")


if __name__ == "__main__":
    main()
