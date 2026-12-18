"""Offline paired evaluation. Only production main.rank generates rankings."""
import argparse
import csv
import io
import json
import math
import random
import statistics as st
import sys
from collections import Counter, defaultdict
from decimal import Context, Decimal as D, ROUND_HALF_EVEN, localcontext
from fractions import Fraction
from itertools import permutations
from uuid import UUID

from recommendation_data import (ALPHAS, DEFAULT, GROUPS, INPUT, OUTPUT, ROOT, SEED, STEPS, encode,
                                 frozen, hashes, key, label, service, sha, targets, universe, valid_combo)

sys.path.insert(0, str(ROOT / "ai/recommendation"))
import main as engine
from fastapi import HTTPException

CTX = Context(prec=34, rounding=ROUND_HALF_EVEN)
with localcontext(CTX):
    INITIAL = tuple(D(x)/60 for x in (35, 15, 10))
METRICS = ("hr1", "hr3", "mrr3", "ndcg3")
P, T, H = GROUPS
GOLDEN = INPUT.with_name("ema_java_2_4.csv")


def ema(weights, reasons, alpha=DEFAULT):
    chosen = set(reasons)
    a = D(alpha)
    if not chosen or not chosen <= set(GROUPS) or not 0 < a <= 1:
        raise ValueError("Invalid feedback")
    with localcontext(CTX):
        share = D(1)/len(chosen)
        return tuple((1-a)*w + a*(share if g in chosen else D(0)) for g, w in zip(GROUPS, weights))


def learn(sequence, alpha=DEFAULT):
    weights = INITIAL
    for reasons in sequence:
        weights = ema(weights, reasons, alpha)
    return weights


def verify_ema():
    assert sha(GOLDEN.read_bytes()) == "5d2d04b90cead64cc3c39f98f279d529a4b6de689445d334b5b4f2e8aa1788e4"
    rows = list(csv.DictReader(GOLDEN.read_text(encoding="utf-8").splitlines()))
    for row in rows:
        group, n = row["group"], int(row["n"])
        if group == "P10D":
            sequence = [[P]]*10 + [[T]]*n
        else:
            sequence = [[GROUPS["PDH".index(c)] for c in group]]*n
        expected = tuple(D(row[k]) for k in ("price", "duration", "history"))
        assert learn(sequence, row["alpha"]) == expected, (group, n)
    return len(rows)


def weight_fields(weights):
    return dict(zip(("wPrice", "wDuration", "wHistory"), map(str, weights)))


def payload(req, weights=None):
    fields = dict(req, includeDiagnostics=True, modelVersion=engine.MODEL_VERSION)
    if weights is not None:
        fields.update(modelVersion=engine.ADAPTIVE_VERSION,
                      weights=dict(zip(("price", "duration", "history"), map(str, weights))))
    return engine.RecommendRequest.model_validate(fields)


def pool_map(dto):
    pool = engine.generate_plans(dto)
    plans = {key(str(s.id) for s in p.services): (p.total, p.minutes, Fraction(len(p.familiar), len(p.services)))
             for p in pool.candidates}
    assert len(plans) == len(pool.candidates)
    return plans


def check_options(req, options, allowed):
    catalog = {s["id"]: s for s in req["catalog"]}
    seen = set()
    violations = []
    for rank, row in enumerate(options, 1):
        ids = row["serviceIds"]
        plan = key(ids)
        faults = []
        if plan not in allowed:
            faults.append("outside_pool")
        if plan in seen or len(ids) != len(set(ids)):
            faults.append("duplicate")
        seen.add(plan)
        if not ids or not set(ids) <= catalog.keys():
            faults.append("service_id")
        else:
            items = [catalog[i] for i in ids]
            price = sum(x["price"] for x in items)
            minutes = sum(x["durationMinutes"] for x in items)
            if price != row["totalPrice"]:
                faults.append("price_total")
            if minutes != row["durationMinutes"]:
                faults.append("duration_total")
            if req["budget"] is not None and max(price, row["totalPrice"]) > req["budget"]:
                faults.append("budget")
            if max(minutes, row["durationMinutes"]) > req["maxDurationMinutes"]:
                faults.append("duration")
            if row["items"] != [{k: item[k] for k in ("id", "price", "name", "durationMinutes")} for item in items]:
                faults.append("items")
            combos = [x for x in items if x["includedServiceIds"]]
            if len(combos) > 1 or any(not valid_combo(x, catalog) for x in combos):
                faults.append("combo")
            covered = Counter()
            for item in items:
                covered.update({item["id"], *item["includedServiceIds"], *item["coveredServiceIds"]})
            if any(covered[i] != 1 for i in req["serviceIds"]):
                faults.append("coverage")
        if faults:
            violations.append(dict(rank=rank, plan=plan, faults="|".join(faults)))
    return violations


def rank(req, allowed, weights=None):
    dto = payload(req, weights)
    if pool_map(dto) != allowed:
        raise AssertionError("Engine eligibility disagrees with independent subset oracle")
    result = engine.rank(dto)
    rows = result["options" if weights is not None else "recommendations"]
    assert result["modelVersion"] == dto.modelVersion and result["candidateCount"] == len(allowed)
    assert len(rows) == min(3, len(allowed))
    return rows, check_options(req, rows, allowed)


def ranking(rows):
    return [key(x["serviceIds"]) for x in rows]


def metrics(top, grades):
    if not targets(grades):
        return None
    r = next((i for i, k in enumerate(top[:3], 1) if grades.get(k) == 3), None)

    def dcg(values):
        return sum((2**v-1) / math.log2(i+2) for i, v in enumerate(values[:3]))

    ideal = dcg(sorted(grades.values(), reverse=True))
    return dict(targetRank=r, hr1=int(r == 1), hr3=int(r is not None),
                mrr3=1/r if r else 0, ndcg3=dcg([grades.get(k, 0) for k in top])/ideal)


def avg(rows):
    return {k: st.mean(r[k] for r in rows) if rows else None for k in METRICS}


def cvr(rows):
    denom = sum(r["returned"] for r in rows)
    return sum(r["violations"] for r in rows)/denom if denom else None


def delta_pp(a, b):
    return (b-a)*100


def percentile(x, p):
    x = sorted(x)
    i = (len(x)-1)*p
    return x[int(i)] + (x[math.ceil(i)]-x[int(i)])*(i-int(i))


def bootstrap(pairs, repeats=5000, seed=SEED):
    strata = defaultdict(list)
    for a, b in pairs:
        assert a["scenarioId"] == b["scenarioId"] and a["group"] == b["group"]
        strata[a["group"]].append((b["hr1"]-a["hr1"], b["mrr3"]-a["mrr3"]))
    rng = random.Random(seed)
    hits, rr = [], []
    for _ in range(repeats):
        sample = [pair for group in strata.values() for pair in rng.choices(group, k=len(group))]
        h, r = zip(*sample)
        hits.append(100*sum(h)/len(sample))
        rr.append(math.fsum(r)/len(sample))
    return dict(hr1_lo_pp=percentile(hits, .025), hr1_hi_pp=percentile(hits, .975),
                mrr_lo=percentile(rr, .025), mrr_hi=percentile(rr, .975))


def paired(pairs, intervals=False):
    a, b = (list(x) for x in zip(*pairs))
    left, right = avg(a), avg(b)
    changes = [y["mrr3"]-x["mrr3"] for x, y in pairs]
    counts = dict(better=sum(x > 0 for x in changes), equal=changes.count(0), worse=sum(x < 0 for x in changes),
                  gained=sum(x["hr1"] < y["hr1"] for x, y in pairs), lost=sum(x["hr1"] > y["hr1"] for x, y in pairs),
                  changed_correct=sum(x["top1"] != y["top1"] and y["hr1"] == 1 for x, y in pairs),
                  changed_wrong=sum(x["top1"] != y["top1"] and y["hr1"] == 0 for x, y in pairs))
    return dict(n=len(a), **{"v1_"+k: v for k, v in left.items()}, **{"v2_"+k: v for k, v in right.items()},
                delta_hr1_pp=delta_pp(left["hr1"], right["hr1"]), delta_hr3_pp=delta_pp(left["hr3"], right["hr3"]),
                delta_mrr=right["mrr3"]-left["mrr3"], **counts,
                **{k+"_pct": 100*v/len(a) for k, v in counts.items()}, **(bootstrap(pairs) if intervals else {}))


def evaluate(s, n, version, alpha, allowed, violations):
    use_v2 = version == "V2" and n > 0
    weights = learn([e["reasons"] for e in s["training"][:n]], alpha) if use_v2 else None
    rows, faults = rank(s["request"], allowed, weights)
    top = ranking(rows)
    identity = dict(scenarioId=s["scenarioId"], group=s["group"], feedback=n, alpha=alpha, version=version)
    violations.extend(identity | fault for fault in faults)
    return dict(**identity, modelVersion=engine.ADAPTIVE_VERSION if use_v2 else engine.MODEL_VERSION,
                routing="ADAPTIVE" if use_v2 else "COLD_START" if version == "V2" else "FIXED",
                **weight_fields(weights or INITIAL), candidateCount=len(allowed), targets=s["targets"],
                top1=top[0], top3=top, scores=[str(r["score"]) for r in rows],
                **metrics(top, s["relevance"]), violations=len(faults), returned=len(top))


def stable(scenarios, tables):
    pairs, sweep = defaultdict(list), defaultdict(list)
    for s in scenarios:
        req = s["request"]
        allowed = universe(req)
        names = {x["id"]: x["name"] for x in req["catalog"]}
        tables["scenarios"].append(dict(scenarioId=s["scenarioId"], group=s["group"], seed=s["seed"],
            needs=[names[i] for i in req["serviceIds"]], budget=req["budget"], minutes=req["maxDurationMinutes"],
            history=[names[i] for i in req["historyServiceIds"]], catalogSize=len(names),
            generated=len(universe(req, False)), eligible=len(allowed), targetCount=len(s["targets"]),
            targets=s["targets"], requestHash=sha(encode(req).encode())))
        for k, (price, minutes, h) in allowed.items():
            tables["candidates"].append(dict(scenarioId=s["scenarioId"], plan=k,
                names=" + ".join(names[i] for i in k.split("+")), price=price, minutes=minutes, familiar=str(h),
                relevance=s["relevance"][k]))
        for n in STEPS:
            v1 = evaluate(s, n, "V1", DEFAULT, allowed, tables["constraint_violations"])
            for alpha in ALPHAS:
                v2 = evaluate(s, n, "V2", alpha, allowed, tables["constraint_violations"])
                sweep[alpha, n].append((v1, v2))
                if alpha == DEFAULT:
                    pairs[n].append((v1, v2))
                    tables["raw_results"].extend((v1, v2))
                else:
                    tables["alpha_raw"].append(v2)
    for n, rows in pairs.items():
        tables["metrics_by_feedback"].append(dict(feedback=n, **paired(rows, True)))
        for g in GROUPS:
            sub = [(a, b) for a, b in rows if a["group"] == g]
            tables["metrics_by_profile"].append(dict(group=g, feedback=n, **paired(sub)))
    for (alpha, n), rows in sorted(sweep.items()):
        tables["metrics_by_alpha"].append(dict(alpha=alpha, feedback=n, **paired(rows)))
    assert len(tables["raw_results"]) == 900


def checked_top(req, pool, weights):
    rows, faults = rank(req, pool, weights)
    if faults:
        raise AssertionError(faults)
    return ranking(rows)


def adaptation(scenarios, tables):
    for alpha in ALPHAS:
        for old, new in permutations(GROUPS, 2):
            path = [learn([[old]]*10 + [[new]]*m, alpha) for m in range(11)]
            crossing = next((i for i, w in enumerate(path) if w[GROUPS.index(new)] > w[GROUPS.index(old)]), None)
            tag = dict(alpha=alpha, old=old, new=new)
            for m in range(-10, 0):
                tables["weights"].append(dict(**tag, afterSwitch=m, revision=10+m,
                                              **weight_fields(learn([[old]]*(10+m), alpha))))
            for m, w in enumerate(path):
                tables["weights"].append(dict(**tag, afterSwitch=m, revision=10+m, **weight_fields(w)))
            results = []
            for s in scenarios:
                if s["group"] != H:
                    continue
                req = s["request"]
                pool = universe(req)
                old_set = set(targets(label(pool, old)))
                new_set = set(targets(label(pool, new)))
                trace = [checked_top(req, pool, w)[0] for w in path]
                hits = [k in new_set for k in trace]
                first = hits.index(True) if any(hits) else None
                sustained = next((m for m in range(11) if all(hits[m:])), None)
                results.append(dict(**tag, scenarioId=s["scenarioId"], weightsCross=crossing,
                    overlap=int(bool(old_set & new_set)), oldCorrect=int(trace[0] in old_set),
                    firstHit=first, sustainedFrom=sustained, hitPath="".join(str(int(h)) for h in hits),
                    top1Path=trace, lostAfterHit=int(first is not None and not all(hits[first:]))))
            tables["adaptation_results"].extend(results)
            delay = [x["firstHit"] for x in results if x["firstHit"]]
            tables["adaptation_summary"].append(dict(**tag, n=len(results), weightsCross=crossing,
                already=sum(x["firstHit"] == 0 for x in results), reachedLater=len(delay),
                medianLater=st.median(delay) if delay else None, missed=sum(x["firstHit"] is None for x in results),
                overlap=sum(x["overlap"] for x in results), lostAgain=sum(x["lostAfterHit"] for x in results),
                **{f"hr1_{m}": st.mean(int(r["hitPath"][m]) for r in results) for m in range(11)}))


def noisy(s, repetition, probability):
    rng = random.Random(s["seed"] + 100000*(repetition+1))
    others = [g for g in GROUPS if g != s["group"]]
    sequence = []
    for _ in range(10):
        x, alt = rng.random(), rng.choice(others)
        sequence.append([alt if x < probability else s["group"]])
    return sequence


def robustness(scenarios, tables):
    runs, extra = defaultdict(list), defaultdict(list)
    baseline = {r["scenarioId"]: r for r in tables["raw_results"] if r["feedback"] == 10 and r["version"] == "V1"}
    for s in scenarios:
        req, group = s["request"], s["group"]
        pool = universe(req)
        for noise in (0, 10, 20, 30):
            for repeat in range(10):
                seq = noisy(s, repeat, noise/100)
                for a in ALPHAS:
                    top = checked_top(req, pool, learn(seq, a))
                    result = metrics(top, s["relevance"])
                    v1 = baseline[s["scenarioId"]]
                    observation = dict(alpha=a, noise_pct=noise, repeat=repeat, scenarioId=s["scenarioId"],
                        group=group, reasons="".join("PDH"[GROUPS.index(x[0])] for x in seq),
                        replacements=sum(x != [group] for x in seq), v1_mrr3=v1["mrr3"], v1_hr1=v1["hr1"],
                        worse=int(result["mrr3"] < v1["mrr3"]), lost=int(result["hr1"] < v1["hr1"]), **result)
                    tables["noise_raw"].append(observation)
                    runs[a, noise, repeat].append(observation)
        for case, request, sequence in [
                ("two_reasons", req, [[group, GROUPS[(GROUPS.index(group)+1) % 3]]]*10),
                ("three_reasons", req, [GROUPS]*10),
                ("empty_history", dict(req, historyServiceIds=[]), [[group]]*10),
                ("long_run", req, [[group]]*200),
                ("new_needs", dict(req, serviceIds=s["changedNeeds"]), [[group]]*10)]:
            options = universe(request)
            top = checked_top(request, options, learn(sequence))
            no_history_signal = group == H and len({v[2] for v in options.values()}) == 1
            reason = "empty_pool" if not options else "flat_history" if no_history_signal else ""
            grades = label(options, group)
            result = metrics(top, grades) if not reason else {}
            extra[case].append(dict(scenarioId=s["scenarioId"], case=case, excluded=reason, top3=top, **result))
    by_noise = defaultdict(list)
    for (a, noise, repeat), values in sorted(runs.items()):
        row = dict(alpha=a, noise_pct=noise, repeat=repeat, n=len(values),
                   replacements=sum(x["replacements"] for x in values), worse=sum(x["worse"] for x in values),
                   lost=sum(x["lost"] for x in values), **avg(values))
        tables["noise_runs"].append(row)
        by_noise[a, noise].append(row)
    for (a, noise), rows in by_noise.items():
        tables["robustness_results"].append(dict(alpha=a, noise_pct=noise, repeats=len(rows),
            actual_pct=100*sum(r["replacements"] for r in rows)/(10*sum(r["n"] for r in rows)),
            worse=sum(r["worse"] for r in rows), lost=sum(r["lost"] for r in rows), **avg(rows),
            **{k+"_sd": st.stdev(r[k] for r in rows) for k in METRICS}))
    for case, values in extra.items():
        valid = [v for v in values if not v["excluded"]]
        tables["stress_raw"].extend(values)
        tables["stress_results"].append(dict(case=case, n=len(valid), excluded=len(values)-len(valid),
            empty_pool=sum(x["excluded"] == "empty_pool" for x in values),
            flat_history=sum(x["excluded"] == "flat_history" for x in values), **avg(valid)))


def edge_request():
    a, b, c, d, e = [str(UUID(int=i)) for i in range(1, 6)]
    catalog = [service(a, "A", 100000, 60), service(b, "B", 110000, 60, [a, e]),
               service(c, "C", 120000, 60, [a, e]), service(d, "D", 200000, 30, [a, e]),
               service(e, "Extra", 50000, 15)]
    return dict(catalog=catalog, serviceIds=[a], budget=300000, maxDurationMinutes=90, historyServiceIds=[])


def edge_cases(tables):
    req = edge_request()
    a, b, c, d, e = req["catalog"]
    fast = learn([[T]]*10)

    def test(case, request, count, weights=fast):
        pool = universe(request)
        assert len(pool) == count
        results = []
        for w in (None, weights):
            rows, faults = rank(request, pool, w)
            assert not faults
            order = [x["items"][0]["name"] for x in rows]
            tables["edge_cases"].append(dict(case=case, version="V1" if w is None else "V2", eligible=count,
                order=order, scores=[format(x["score"], ".2f") for x in rows],
                raw=[str(x["rawScore"]) for x in rows], status=200))
            results.append((order, rows))
        return results

    for i, budget in enumerate((0, 100000, 110000, 120000, 300000)):
        test(f"count_{i}", dict(req, budget=budget), i)
    test("free_zero_budget", dict(req, budget=0, catalog=[dict(a, price=0), b, c, d, e]), 1)
    test("null_budget", dict(req, budget=None), 4)
    test("empty_history", req, 4, learn([[H]]*10))
    test("all_familiar", dict(req, historyServiceIds=[s["id"] for s in req["catalog"]]), 4, learn([[H]]*10))
    for case, ids in [("missing_component", [a["id"], str(UUID(int=64))]),
                      ("nested", [a["id"], b["id"]]), ("unrelated", [e["id"]])]:
        bad = service(str(UUID(int=6)), case, 1, 5, ids)
        test(case, dict(req, catalog=[*req["catalog"], bad]), 4)

    ties = dict(req, catalog=[dict(x, price=100000) for x in (c, b, a)] + [e])
    for order, rows in test("tied", ties, 3):
        assert order == ["A", "B", "C"] and len({x["score"] for x in rows}) == 1
    almost = dict(req, historyServiceIds=[b["id"]], budget=120000)
    _, (order, rows) = test("rounded_tie", almost, 3, (D(0), D("0." + "9"*33), D("1e-33")))
    assert order == ["B", "A", "C"] and rows[0]["score"] == rows[1]["score"]
    assert D(rows[0]["rawScore"]) > D(rows[1]["rawScore"])
    (old, _), (new, _) = test("outside_top3", req, 4)
    assert old == ["A", "B", "C"] and new == ["D", "A", "B"]
    try:
        engine.rank(payload(req, (D(".6"), D(".6"), D(".1"))))
    except HTTPException as exc:
        assert exc.status_code == 422
        tables["edge_cases"].append(dict(case="invalid_sum", version="V2", status=exc.status_code))
    else:
        raise AssertionError("Invalid weights accepted")
    fixture = dict(req, catalog=[a, dict(b, price=140000, durationMinutes=30), e])
    for (names, rows), order, scores in zip(test("step_2_7", fixture, 2, learn([[T]])),
                                           (["A", "B"], ["B", "A"]), (["82.50", "80.00"], ["82.00", "81.25"])):
        assert names == order and [format(r["score"], ".2f") for r in rows] == scores


def csv_bytes(rows):
    stream = io.StringIO(newline="")
    fields = list(dict.fromkeys(k for row in rows for k in row))
    if not fields:
        fields = "scenarioId group feedback alpha version rank plan faults".split()
    writer = csv.DictWriter(stream, fieldnames=fields, lineterminator="\n")
    writer.writeheader()
    for row in rows:
        writer.writerow({k: encode(v) if isinstance(v, (tuple, list, dict)) else
                         round(v, 12) if isinstance(v, float) else v for k, v in row.items()})
    return stream.getvalue().encode()


def run(check):
    if not __debug__:
        raise RuntimeError("Assertions must be enabled")
    data = frozen()
    golden = verify_ema()
    tables = defaultdict(list)
    edge_cases(tables)
    for stage in (stable, adaptation, robustness):
        stage(data["scenarios"], tables)
        print(stage.__name__, "complete", flush=True)
    rows = tables["raw_results"]
    fingerprints = hashes(data) | dict(ranking_sha256=sha(encode([r["top3"] for r in rows]).encode()))
    summary = dict(**fingerprints, simulation=True, scenarios=len(data["scenarios"]), evaluations=len(rows),
                   alpha=DEFAULT, bootstrap=5000, ema_vectors=golden, excluded_primary=0,
                   returned=sum(r["returned"] for r in rows), violations=sum(r["violations"] for r in rows),
                   cvr=cvr(rows), edge_cases=len({r["case"] for r in tables["edge_cases"]}),
                   production_lf_sha256={f: sha((ROOT / "ai/recommendation" / f).read_text(encoding="utf-8").encode())
                                      for f in ("main.py", "adaptive.py", "products.py")},
                   **{k: tables[k] for k in ("metrics_by_feedback", "metrics_by_profile", "metrics_by_alpha",
                                            "adaptation_summary", "robustness_results", "stress_results")})
    artifacts = {f"{k}.csv": csv_bytes(v) for k, v in tables.items()}
    artifacts["summary.json"] = (json.dumps(summary, indent=2, ensure_ascii=False) + "\n").encode()
    proof = OUTPUT / "reproducibility.json"
    if check:
        before = {k: sha((OUTPUT / k).read_bytes()) for k in artifacts}
        after = {k: sha(v) for k, v in artifacts.items()}
        changed = [k for k in artifacts if before[k] != after[k]]
        if changed:
            raise AssertionError(f"Repeat differed for {changed}")
        record = dict(**fingerprints, equal=True, first=before, second=after)
        proof.write_bytes((json.dumps(record, indent=2) + "\n").encode())
        print("Repeat matched", len(before), "artifacts")
    else:
        proof.unlink(missing_ok=True)
        for k, v in artifacts.items():
            (OUTPUT / k).write_bytes(v)
    print(fingerprints)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--check", action="store_true", help="Repeat independently and compare to saved artifacts")
    run(parser.parse_args().check)
