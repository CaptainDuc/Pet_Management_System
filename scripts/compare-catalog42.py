"""Replay the frozen 4.1 inputs against the catalog exported by CatalogExpansionIT."""
import csv
import json
import statistics as st
import sys
import tempfile
from decimal import Decimal
from itertools import combinations
from math import ceil
from pathlib import Path

from pydantic import ValidationError

ROOT = Path(__file__).resolve().parents[1]
DOCS = ROOT / "docs/service-catalog"
sys.path.insert(0, str(DOCS / "experiment"))
import simulate as baseline

with (DOCS / "comparison-results.csv").open(encoding="utf-8-sig") as source:
    archive = [row for row in csv.DictReader(source) if row["group"] in ("common", "risk")]
target = ROOT / "services/backend/target"
catalog = json.loads((target / "catalog42.json").read_text(encoding="utf8"))
trace = json.loads((target / "catalog42-trace.json").read_text(encoding="utf8"),parse_float=Decimal)
assert len(catalog)==30
# The runtime IDs differ from the 4.1 virtual UUIDs. Join on the reviewed seed map.
live = {s["id"]:s for s in catalog}
ids = {ref:f"ca4e1000-0000-4000-8000-{n:012}" for n,ref in enumerate(
    [f"S{i:02}" for i in range(1,17)] + ["L01","L02","L06","L08","L09","L10","L11","L12"]
    + [f"C{i:02}" for i in range(1,8)],1)}
for r in baseline.proposal:
    item=live[ids[r["ref"]]]
    assert (item["name"],item["price"],item["durationMinutes"])==(r["ui_name"],int(r["price_vnd"]),int(r["minutes"]))
    if r["ref"].startswith("C"):
        assert set(item["includedServiceIds"])=={ids[t] for t in r["components_or_target"].split()}
# In-memory label adapter used by the imported measurement helpers.
baseline.refs.update({v:k for k,v in ids.items()})


def conditions(row):
    decode=lambda txt: [ids[n] for n in txt.split("+") if n]
    return decode(row["needs"]),int(row["budget"]),int(row["max_minutes"]),decode(row["history"])


def conflicts(plan):
    work=[]
    denied=set()
    for label in plan.split("+"):
        item=live[ids[label]]
        work.extend(item["includedServiceIds"] or [item["id"]])
        denied.update(item["conflictingServiceIds"])
    return len(set(work))!=len(work) or bool(set(work) & denied)


def checked(row):
    work=[s for s in row["plans"].split("|") if s]
    flagged=[s for s in work if conflicts(s)]
    row["work_conflicts"]=len(flagged)
    row["conflict_plans"]="|".join(flagged)
    row["status"]="OK"
    if row["dataset"]=="C":
        assert not flagged
    if row["group"]=="risk":
        previous=set(filter(None,row["semantic_review"].split("|")))
        assert set(flagged)==previous, (previous,flagged)
    return row


def verify_chat(row):
    actual = [r for r in trace["results"] if r["model_version"]==row["model"]]
    assert len(actual)==3
    ranked = row["fresh_all"].split("|")
    for rank, (r, plan) in enumerate(zip(actual, ranked),1):
        items, price, minutes, score = plan.split("/")
        assert r["generated_rank"]==rank
        assert r["candidate_count"]==len(ranked)
        assert set(r["items"].strip("{}").split(","))=={ids[key] for key in items.split("+")}
        assert (r["total_price"],r["duration_minutes"],r["score"])==(Decimal(price),int(minutes),Decimal(score))
        assert r["min_price"]==min(Decimal(p.split("/")[1]) for p in ranked)
        assert r["min_duration"]==min(int(p.split("/")[2]) for p in ranked)
        assert r["selected"]==(items=="C02")
    if row["profile"]=="one_short":
        assert trace["profile"]["feedback_count"]==1
        for key in ("price","duration","history"):
            assert abs(trace["profile"]["w_"+key]-Decimal(row["w_time" if key=="duration" else "w_"+key])) < Decimal("1e-9")


def main():
    result=[checked(row) for row in archive]
    wire=[]
    with tempfile.TemporaryDirectory(prefix="catalog42-") as tmp:
        java=baseline.bridge(tmp)
        weights,=java("profiles")
        for row in archive:
            if row["dataset"]!="B": continue
            p=row["profile"]
            assert weights[p]==[row["w_price"],row["w_time"],row["w_history"]]
            try:
                current=baseline.measure(row["group"],row["case"],"C",p,conditions(row),{"C":catalog},weights,wire)
            except ValidationError as error:
                assert row["group"]=="risk" and conflicts(row["needs"]) and "trùng công việc" in str(error)
                current=dict.fromkeys(row,"")
                for field in ("case","group","profile","needs","history","budget","max_minutes","model","w_price","w_time","w_history"):
                    current[field]=row[field]
                current.update(status="INPUT_CONFLICT",dataset="C",candidates=0,work_conflicts=0)
            else:
                checked(current)
            if row["group"]=="risk":
                removed=set(row["plans"].split("|"))-set(current["plans"].split("|"))
                assert set(row["conflict_plans"].split("|")) <= removed
                current["removed_plans"]="|".join(sorted(removed))
            result.append(current)
        case=next(r for r in archive if r["case"]=="common-08" and r["profile"]=="cold")
        for minutes in (60,75,90):
            adjusted=[dict(s,durationMinutes=minutes) if s["id"]==ids["C02"] else s for s in catalog]
            for p in ("cold","one_short"):
                current=baseline.measure("fresh",f"fresh-{minutes}","C",p,conditions(case),{"C":adjusted},weights,wire)
                if minutes==60:
                    verify_chat(current)
                print(minutes,p,current["fresh_all"])
                result.append(checked(current))
        assert java("check",wire)==[len(wire)]
        print("Verified through Java",len(wire))
    with (DOCS/"comparison-after-implementation.csv").open("w",encoding="utf-8-sig",newline="") as csvfile:
        writer=csv.DictWriter(csvfile,fieldnames=[*result[0].keys(),"removed_plans"])
        writer.writeheader()
        writer.writerows(result)
    for ds in "ABC":
        common=[r for r in result if r["dataset"]==ds and r["group"]=="common"]
        assert len(common)==200
        print("Dataset",ds)
        # Use the 4.1 definitions without rewriting its files.
        counts=[int(r["candidates"]) for r in common]
        times=sorted(int(t)/1e6 for r in common for t in r["samples_ns"].split("|"))
        changes=[a["top1"]!=b["top1"] for a,b in combinations(common,2)
                 if a["case"]==b["case"] and a["top1"] and b["top1"]]
        print(len(common),sum(counts),st.mean(counts),sum(n>=3 for n in counts),counts.count(1),counts.count(0),
              sum(changes),len(changes),st.mean(float(r["diversity"]) for r in common if r["diversity"]!=""),
              sum(int(r["violations"]) for r in common),sum(r["work_conflicts"] for r in common),
              *(times[ceil(len(times)*q)-1] for q in (.5,.95)))
        for r in result:
            if r["dataset"]==ds and r["group"]=="risk":print(r["case"],r["status"],r["candidates"],r["conflict_plans"])


if __name__=="__main__":
    main()
