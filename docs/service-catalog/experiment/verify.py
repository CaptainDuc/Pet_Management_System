"""Check the saved evidence offline, without changing it. Run Python without -O."""
import csv
from collections import Counter
from itertools import combinations
from pathlib import Path
import tempfile
import simulate as sim

with (Path(__file__).resolve().parent.parent/"comparison-results.csv").open(encoding="utf-8-sig") as f:
    rows = list(csv.DictReader(f))
assert len(rows) == len(list(sim.scenarios()))
catalog = {sim.refs[s["id"]]:s for s in sim.expanded if s["is_active"]}
assert len(catalog)==len({s["name"] for s in catalog.values()})
children = {k:{sim.refs[c] for c in s["components"]} for k,s in catalog.items()}
assert all(not children[c] for parts in children.values() for c in parts)


def cost(plan):
    return tuple(sum(catalog[k][field] for k in plan.split("+")) for field in ("base_price","duration_minutes"))


def frontier(row):
    points = set(map(cost,row["plans"].split("|")))
    return {c for c in points if not any(o!=c and o[0]<=c[0] and o[1]<=c[1] for o in points)}


def check(row):
    plans = row["plans"].split("|") if row["plans"] else []
    top = row["top3"].split("|") if row["top3"] else []
    assert len(set(plans))==len(plans)==int(row["candidates"])
    assert len(set(top))==len(top)==min(len(plans),3) and set(top)<=set(plans)
    assert len(row["samples_ns"].split("|"))==sim.REPEATS and int(row["violations"])==0
    assert cost(row["needs"])==(int(row["baseline_price"]),int(row["baseline_minutes"]))
    if top:
        p,t=cost(top[0])
        assert top[0]==row["top1"] and p==int(row["top_price"]) and t==int(row["top_minutes"])
        assert int(row["delta_vnd"])==int(row["baseline_price"])-p
        assert int(row["saved_vnd"])==max(0,int(row["delta_vnd"]))
        assert int(row["delta_minutes"])==int(row["baseline_minutes"])-t
    for plan in plans:
        items = plan.split("+")
        assert len(items)==len(set(items))<=6 and sum(bool(children[k]) for k in items)<=1
        if row["dataset"]=="A":
            assert all(k.startswith("S") for k in items)
        cover=set()
        for k in items:
            scope = {k} | children[k]
            if "S10" in children[k]: scope.add("S04")
            if "S11" in children[k]: scope.add("S05")
            assert not cover.intersection(scope)
            cover.update(scope)
        assert set(row["needs"].split("+"))<=cover
        p,t=cost(plan)
        assert p<=int(row["budget"]) and t<=int(row["max_minutes"])


for row in rows:
    check(row)
    for field in ("candidates","saved_vnd","delta_vnd","delta_minutes","diversity"):
        if row[field]!="":
            row[field]=float(row[field]) if field=="diversity" else int(row[field])
sim.summarize(rows)
paired={(r["case"],r["profile"],r["dataset"]):r for r in rows if r["group"] in ("common","limits")}
for (case,profile,d),x in paired.items():
    if d!="A": continue
    y=paired[case,profile,"B"]
    for field in ("needs","history","max_minutes","budget","model","w_price","w_time","w_history"):
        assert x[field]==y[field]
    assert set(filter(None,x["plans"].split("|")))<=set(y["plans"].split("|"))
ab=[(x,paired[c,p,"B"]) for (c,p,d),x in paired.items() if d=="A" and c.startswith("common")]
assert len(set(x["needs"] for x,y in ab))>=30 and all(x["top1"] and y["top1"] for x,y in ab)
print("More choices / changed price-time frontier",
      sum(x["candidates"]<y["candidates"] for x,y in ab if x["profile"]=="cold"),
      sum(frontier(x)!=frontier(y) for x,y in ab if x["profile"]=="cold"))
print("Changed top 1",Counter(y["profile"] for x,y in ab if x["top1"]!=y["top1"]))
for group in ("common","new"):
    print("New packages in first place",group,Counter(k for r in rows if r["dataset"]=="B" and r["group"]==group
                                                         for k in r["top1"].split("+") if k.startswith("C")))
for ds in "AB":
    print("Different winners",ds,[(p,q,sum(paired[c,p,ds]["top1"]!=paired[c,q,ds]["top1"]
        for c,k,d in paired if d==ds and k=="cold" and c.startswith("common")))
        for p,q in combinations(sim.PROFILES,2)])

# Secondary sensitivity check. Vary only the package duration in memory, keep all other plans.
with tempfile.TemporaryDirectory(prefix="petcare-sensitivity-") as tmp:
    call=sim.bridge(tmp)
    weights,=call("profiles")
    cat=call("inspect",[sim.expanded])[0]["catalog"]
    wire=[]
    for minutes in [60,75,90]:
        modified=[dict(item,durationMinutes=minutes) if item["id"]==sim.ids["C02"] else item for item in cat]
        for profile in ["cold","one_short"]:
            test=sim.measure("fresh","sensitivity","B",profile,sim.decode("01 09 10|400|120|"),
                             {"B":modified},weights,wire)
            if minutes==60:
                previous=next(r for r in rows if r["group"]=="fresh" and r["dataset"]=="B" and r["profile"]==profile)
                assert test["fresh_all"]==previous["fresh_all"]
            print(minutes,profile,test["candidates"],test["fresh_all"].split("|")[:3])
    assert call("check",wire)==[len(wire)]
print("Verified",len(rows),"rows",sum(r["candidates"] for r in rows),"plans",len(wire),"sensitivity calls")
