"""Offline catalog audit. Run from this PetCare checkout with Python 3.11+ and JDK 21."""
import csv
import itertools as it
import json
import os
from pathlib import Path
from decimal import Decimal
from math import ceil
import statistics as st
import subprocess
import sys
import tempfile
import time
import xml.etree.ElementTree as ET
from uuid import uuid5, NAMESPACE_URL

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
BACKEND = ROOT / "services/backend"
sys.path.insert(0, str(ROOT / "ai/recommendation"))
import main as engine
import adaptive
from fastapi.encoders import jsonable_encoder

REPEATS = 21
PROFILES = ["cold", "price", "time", "familiar", "balanced"]
CATALOG = json.loads((HERE / "catalog-a.json").read_text(encoding="utf8"))
with (HERE.parent / "catalog-proposal.csv").open(encoding="utf-8-sig") as f:
    proposal = [r for r in csv.DictReader(f) if r["decision"] in ("ADD", "MODIFY")]
ids = {f"S{int(s['id'][-2:]):02}": s["id"] for s in CATALOG if s["id"].startswith("ca4e1000")}
ids.update({r["ref"]: str(uuid5(NAMESPACE_URL, "petcare/4.1/" + r["code"])) for r in proposal})
refs = {v: k for k, v in ids.items()}
new = [dict(id=ids[r["ref"]], name=r["ui_name"], is_active=True, requires_veterinarian=False,
            base_price=int(r["price_vnd"]), duration_minutes=int(r["minutes"]),
            components=[ids[k] for k in r["components_or_target"].split()] if r["ref"].startswith("C") else [])
       for r in proposal]
expanded = CATALOG + new
# Real S06 and S16 retain all children. Only their three competing packages are enabled here.
isolated = [s for s in expanded if not s["components"] or refs[s["id"]] in ("S06", "S16", "C02")]


def bridge(tmp):
    cp = os.environ.get("PETCARE_AUDIT_CP")
    if not cp:
        xml = next((BACKEND / "target/surefire-reports").glob("TEST-*RecommendationContractTest.xml"))
        cp = ET.parse(xml).find(".//property[@name='java.class.path']").get("value")
    home = os.environ.get("JAVA_HOME", "")
    exe = lambda tool: str(Path(home) / "bin" / tool) if home else tool
    base = BACKEND / "src/main/java/com/petcare/platform"
    sources = ["ai/domain/RecommendationPreference", "ai/service/PreferenceCalculator",
               "ai/service/RecommendationValidator", "ai/service/RecommendationClient",
               "ai/service/RecommendationService", "ai/service/BookingChatSelection",
               "ai/service/BookingChatLanguage", "ai/service/ClinicFaq", "ai/dto/Recommendation",
               "servicecatalog/domain/CareService", "common/domain/BaseEntity"]
    lombok = next(p for p in cp.split(os.pathsep) if Path(p).name.startswith("lombok-"))
    subprocess.run([exe("javac"), "-encoding", "UTF-8", "--release", "21", "-cp", cp, "-processorpath",
                    lombok, "-d", tmp, str(HERE/"CatalogAudit.java"), *[str(base/(x+".java")) for x in sources]], check=True)
    def call(action, data=()):
        result = subprocess.run([exe("java"), "-Dfile.encoding=UTF-8", "-cp", tmp + os.pathsep + cp,
                                 "com.petcare.platform.ai.service.CatalogAudit", action],
                                input="".join(json.dumps(x)+"\n" for x in data),
                                stdout=subprocess.PIPE, encoding="utf8", check=True)
        return [json.loads(line) for line in result.stdout.splitlines()]
    return call


# All history is synthetic, including cold start (no feedback does not imply no prior visit).
# Common cases are distinct sets of existing standalone IDs. Empty history is explicit.
COMMON = """01|400|120|01
09|200|90|15
04|200|90|04
10|200|90|10
01 04|400|120|06
01 10|400|120|01 10
01 09|400|120|16
01 10 09|400|120|
01 04 09|350|105|01 04 09
14|500|180|08
11|300|120|11
05|300|120|05
02|500|180|02
12|350|120|15
13|150|60|13
09 10|250|90|09 10
04 09|300|120|15
09 13|200|75|09 13
09 14|450|150|14
10 11|300|120|15
10 13|250|90|10 13
10 14|350|120|14
11 12|300|120|11
01 11|400|120|16
01 12|400|120|01 12
01 13|400|120|13
01 14|500|165|01 14
01 02|550|180|07
02 04|400|120|02
02 09|450|150|06
02 14|600|180|08
01 09 13|400|120|01 09 13
01 10 14|550|150|14 06
09 10 11 12|350|105|15
01 09 10 11 12|500|135|16
01 02 09 10|600|180|07
01 02 09 10 14|750|210|08
01 09 10 13 14|600|150|01 10 14
01 02 09 10 11 14|750|210|08
05 04 09 13|400|150|15 13"""
LIMITS = """01 09 10|240|60|
01 09 10|199|120|06
01 09 10|400|45|
09 13|95|30|13
01|0|210|
02 14|340|90|02"""
EXCLUSIVE = """L01|300|90|
L02|300|90|01
L06|200|60|02
L08|200|60|09
L09|250|90|11
L10|200|60|10
L11|350|120|14
L12|350|120|01
L01 L09|250|75|
L06 L08|200|45|02
L09 L10 10|200|60|10
01 L11|400|120|01
01 L12|400|120|01
L06 L08 09|250|60|09
L09 L10 04|250|90|04
L11 14|450|150|14"""
# Deliberately probe semantic overlap separately from the paired measures.
RISK = """04 10|250|120|
05 11|300|120|
01 L09|450|150|
L02 10|550|180|
L01 09|450|150|"""


def decode(line):
    needs, cap, minutes, history = line.split("|")
    def labels(s):
        return [ids["S"+i if i.isdigit() else i] for i in s.split()]
    return labels(needs), 1000*int(cap), int(minutes), labels(history)


def scenarios():
    for group, lines, sets in [("common", COMMON, "AB"), ("limits", LIMITS, "AB"), ("new", EXCLUSIVE, "B"),
                                ("risk", RISK, "B")]:
        for i, line in enumerate(lines.splitlines(), 1):
            for pi, profile in enumerate(["cold"] if group=="risk" else PROFILES):
                for ds in sets[::(-1 if (i+pi)%2 else 1)]:
                    yield group, f"{group}-{i:02}", ds, profile, decode(line)
    for ds in ("I","A","B"):
        for p in ("cold","one_short"):
            yield "fresh", "fresh-01", ds, p, decode("01 09 10|400|120|")


def key(items):
    return "+".join(sorted(refs[str(i)] for i in items))


def validate(plan, payload, index):
    items = [s.id for s in plan.services]
    covered = set()
    for i in items:
        item = index[i]
        assert all(j in index and not index[j].includedServiceIds for j in item.includedServiceIds)
        coverage = {i} | item.includedServiceIds | (item.coveredServiceIds if item.includedServiceIds else set())
        assert not covered.intersection(coverage)
        covered.update(coverage)
    assert set(payload.serviceIds) <= covered
    assert sum(bool(s.includedServiceIds) for s in plan.services) <= 1
    assert 1 <= len(set(items)) == len(items) <= 6
    assert sum(index[i].price for i in items) == plan.total <= payload.budget
    assert sum(index[i].durationMinutes for i in items) == plan.minutes <= payload.maxDurationMinutes
    labels = {refs[str(i)] for i in items}
    for s in plan.services:
        labels.update(refs[str(i)] for i in s.includedServiceIds)
    # Additional advisory checks, not used for filtering.
    return (len(labels & {"S01", "L01", "L02"}) > 1
            or any(pair <= {refs[str(i)] for i in items} for pair in ({"S04","S10"},{"S05","S11"})))

def measure(group, case, ds, profile, conditions, catalogs, weights, wire):
    needs, budget, minutes, history = conditions
    adaptive_mode = profile != "cold"
    w = weights[profile]
    doc = dict(catalog=catalogs[ds],serviceIds=needs,historyServiceIds=history,budget=budget,
               maxDurationMinutes=minutes,includeDiagnostics=True,modelVersion=engine.MODEL_VERSION)
    if adaptive_mode:
        doc.update(modelVersion=engine.ADAPTIVE_VERSION,weights=dict(zip(("price","duration","history"),w)))
    payload = engine.RecommendRequest(**doc)
    pool = engine.generate_plans(payload)
    out = engine.rank(payload)
    options = out["options" if adaptive_mode else "recommendations"]
    wire.append((doc,json.dumps(jsonable_encoder(out),ensure_ascii=False)))
    assert len(pool.candidates) == out["candidateCount"]
    if group == "common":
        assert pool.candidates
    assert len(options)==min(3,len(pool.candidates))
    flags = []
    candidates = {}
    for plan in pool.candidates:
        k = key(s.id for s in plan.services)
        assert k not in candidates
        if validate(plan, payload, pool.catalog):
            flags.append(k)
        candidates[k] = plan
    top = [key(o["serviceIds"]) for o in options]
    assert set(top) <= candidates.keys()
    if group=="fresh":
        # Top 3 comes from rank(). Reconstruct the remaining V1 display scores with the production
        # rounding helper and the SAME global minima. V2 exposes its entire ordered list.
        if adaptive_mode:
            ranked = adaptive.rank_adaptive([adaptive.Candidate(tuple(s.id for s in p.services),
                  p.total,p.minutes) for p in pool.candidates],payload.weights.internal(),payload.historyServiceIds)
            scores = {key(r.candidate.service_ids): r.score for r in ranked.ranked}
        else:
            mp = out["diagnostics"]["minPrice"]
            mt = out["diagnostics"]["minDurationMinutes"]
            def score(p):
                return engine.rounded(40+engine.rounded(35*mp/p.total)+engine.rounded(Decimal(15*mt)/p.minutes)
                                      +engine.rounded(Decimal(10*len(p.familiar))/len(p.services)))
            ordered = sorted(pool.candidates, key=lambda p: (-score(p),p.total,p.minutes,[str(s.id) for s in p.services]))
            scores = {key(s.id for s in p.services):score(p) for p in ordered}
        assert top == list(scores)[:3]
        assert all(float(scores[k])==float(o["score"]) for k,o in zip(top,options))
        detail = "|".join(f"{k}/{candidates[k].total}/{candidates[k].minutes}/{v:.2f}" for k,v in scores.items())
    else:
        detail = ""
    diversity = [1-len(set(a["serviceIds"]) & set(b["serviceIds"]))/len(set(a["serviceIds"]) | set(b["serviceIds"]))
                 for a,b in it.combinations(options,2)]
    best = options[0] if options else {}
    times = []
    for _ in range(REPEATS):
        start = time.perf_counter_ns()
        engine.rank(engine.RecommendRequest(**doc))
        times.append(time.perf_counter_ns()-start)
    return dict(group=group,case=case,dataset=ds,profile=profile,needs=key(needs),budget=budget,
        max_minutes=minutes,history=key(history),model=doc["modelVersion"],w_price=w[0],w_time=w[1],w_history=w[2],
        baseline_price=pool.baseline,baseline_minutes=pool.baseline_minutes,
        candidates=len(candidates),plans="|".join(sorted(candidates)),top1=top[0] if top else "",top3="|".join(top),
        scores="|".join(f"{o['score']:.2f}" for o in options),top_price=best.get("totalPrice",""),
        top_minutes=best.get("durationMinutes",""),saved_vnd=best.get("savings",""),
        delta_vnd=pool.baseline-best["totalPrice"] if best else "",
        delta_minutes=pool.baseline_minutes-best["durationMinutes"] if best else "",
        diversity=round(st.mean(diversity),9) if diversity else "",violations=0,semantic_review="|".join(flags),
        fresh_all=detail,samples_ns="|".join(map(str,times)))


def summarize(data):
    for group, sets in (("common","AB"),("limits","AB"),("new","B")):
        for ds in sets:
            rows=[r for r in data if r["group"]==group and r["dataset"]==ds]
            for profile in ["all"]+(PROFILES if group!="limits" else []):
                part=[r for r in rows if profile=="all" or r["profile"]==profile]
                n=[r["candidates"] for r in part]
                valid=[r for r in part if r["top1"]]
                changes=[a["top1"]!=b["top1"] for a,b in it.combinations(valid,2) if a["case"]==b["case"]]
                times=sorted(int(t)/1e6 for r in part for t in r["samples_ns"].split("|"))
                quant=lambda q:round(times[ceil(len(times)*q)-1],4)
                def avg(f):
                    values=[float(r[f]) for r in valid if r[f]!=""]
                    return round(st.mean(values),4) if values else "NA"
                print(group,ds,profile,len(part),sum(n),round(st.mean(n),3),st.median(n),
                      sum(k>=3 for k in n),n.count(1),n.count(0),f"{sum(changes)}/{len(changes)}",
                      sum(r["diversity"]!="" for r in valid),avg("diversity"),avg("saved_vnd"),
                      avg("delta_vnd"),avg("delta_minutes"),quant(.5),quant(.95),
                      "review",sum(bool(r["semantic_review"]) for r in part))


def main():
    with tempfile.TemporaryDirectory(prefix="petcare-catalog-") as tmp:
        call = bridge(tmp)
        weights, = call("profiles")
        print(weights)
        views = dict(zip("ABI",call("inspect",[CATALOG,expanded,isolated]),strict=True))
        catalogs = {ds: v["catalog"] for ds,v in views.items()}
        for ds in "AB":
            print(ds,len(catalogs[ds]),views[ds]["chat"])
            by_id={s["id"]:s for s in catalogs[ds]}
            for s in by_id.values():
                assert s["durationMinutes"]%15==0
                assert all(not by_id[i]["includedServiceIds"] for i in s["includedServiceIds"])
        wire=[]
        rows=[measure(*case,catalogs,weights,wire) for case in scenarios()]
        assert call("check",wire)==[len(rows)]
        print("Java validated",len(rows))
        for row in rows:
            if row["group"] in ("risk","fresh"):
                print(row["dataset"],row["profile"],row["needs"],row["fresh_all"] or row["semantic_review"])
        summarize(rows)
        output = HERE.parent / "comparison-results.csv"
        with output.open("w",newline="",encoding="utf-8-sig") as f:
            writer=csv.DictWriter(f,fieldnames=rows[0].keys())
            writer.writeheader()
            writer.writerows(rows)


if __name__=="__main__":
    main()
