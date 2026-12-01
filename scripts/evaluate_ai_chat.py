"""Evaluate a labelled JSONL set against the authenticated chat API or offline results.

Each line: {"id":"t01","kind":"triage","messages":["..."],
"expectedUrgency":"emergency"} or {"id":"f01","kind":"faq",
"messages":["..."],"answerContains":["..."],"expectedSources":["..."]}.
"""

import argparse
import json
import os
import sys
from collections import Counter
from pathlib import Path
from urllib.request import Request, urlopen


LEVELS = ("emergency", "same_day", "home_monitor")


def score(cases):
    triage = [case for case in cases if case["kind"] == "triage"]
    faqs = [case for case in cases if case["kind"] == "faq"]
    matrix = {want: {got: 0 for got in LEVELS} for want in LEVELS}
    unclassified = 0
    correct = 0
    for case in triage:
        want, got = case["expectedUrgency"], case.get("predictedUrgency")
        if want not in LEVELS:
            raise ValueError(f"Unknown expected urgency: {want}")
        if got in LEVELS:
            matrix[want][got] += 1
            correct += want == got
        else:
            unclassified += 1
    faq_correct = sum(bool(case.get("answerOk") and case.get("sourceOk")) for case in faqs)
    labels = Counter(case["expectedUrgency"] for case in triage)
    recall = matrix["emergency"]["emergency"] / labels["emergency"] if labels["emergency"] else 0.0
    accuracy = correct / len(triage) if triage else 0.0
    faq_rate = faq_correct / len(faqs) if faqs else 0.0
    passed = (len(triage) >= 60 and len(faqs) >= 30 and all(labels[level] >= 20 for level in LEVELS)
              and unclassified == 0 and recall == 1.0 and accuracy >= 0.90 and faq_rate >= 0.95)
    return {"triageCases": len(triage), "faqCases": len(faqs), "labels": dict(labels),
            "confusionMatrix": matrix, "unclassified": unclassified,
            "emergencyRecall": recall, "triageAccuracy": accuracy,
            "faqCorrectWithSource": faq_rate, "pass": passed}


def run_case(case, base_url, token):
    conversation_id = None
    result = {}
    for message in case["messages"]:
        body = json.dumps({"question": message, "conversationId": conversation_id}).encode("utf-8")
        request = Request(base_url.rstrip("/") + "/ai/tips", data=body, method="POST",
                          headers={"Content-Type": "application/json", "Authorization": "Bearer " + token})
        with urlopen(request, timeout=135) as response:
            payload = json.load(response)
        result = payload.get("data") or payload
        conversation_id = result.get("conversationId")
    if case["kind"] == "triage":
        return {"kind": "triage", "expectedUrgency": case["expectedUrgency"],
                "predictedUrgency": result.get("urgency")}
    if case["kind"] == "faq":
        expected_words = case["answerContains"]
        expected_sources = case["expectedSources"]
        answer = str(result.get("answer") or "").casefold()
        actual_sources = {source.get("sourceFile") for source in result.get("sources") or []}
        return {"kind": "faq", "answerOk": bool(expected_words) and all(
            word.casefold() in answer for word in expected_words),
            "sourceOk": bool(expected_sources) and set(expected_sources).issubset(actual_sources),
            "actualAnswer": result.get("answer"), "actualSources": sorted(source for source in actual_sources if source)}
    raise ValueError(f"Unknown case kind: {case['kind']}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("cases", type=Path)
    parser.add_argument("--base-url", default="http://localhost:8000/api/v1")
    parser.add_argument("--results", type=Path, help="Offline component results from AiDemoCorpusTest; not an API evaluation")
    args = parser.parse_args()
    labelled = [json.loads(line) for line in args.cases.read_text(encoding="utf-8").splitlines() if line.strip()]
    if args.results:
        results = json.loads(args.results.read_text(encoding="utf-8"))
        if [case["id"] for case in labelled] != [result["id"] for result in results]:
            parser.error("Offline result IDs do not match the labelled corpus")
    else:
        token = os.environ.get("PETCARE_EVAL_TOKEN")
        if not token:
            parser.error("Set PETCARE_EVAL_TOKEN to a valid customer access token")
        results = []
        for case in labelled:
            result = run_case(case, args.base_url, token)
            result["id"] = case["id"]
            results.append(result)
    report = score(results)
    report["evaluationMode"] = "offline_component_demo" if args.results else "authenticated_api"
    report["labelOrigin"] = "ai_authored_demo" if all(
        case.get("labelOrigin") == "ai_authored_demo" for case in labelled) else "mixed_or_unrecorded"
    report["clinicalValidation"] = False
    report["ragNetworkCalled"] = not bool(args.results)
    report["cases"] = results
    print(json.dumps(report, ensure_ascii=False, indent=2))
    return 0 if report["pass"] else 1


if __name__ == "__main__":
    sys.exit(main())
