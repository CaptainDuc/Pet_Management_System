"""Pre-register synthetic requests and business labels. No recommendation engine import."""
import hashlib
import json
from fractions import Fraction
from itertools import combinations
from pathlib import Path
from random import Random
from uuid import UUID

ROOT = Path(__file__).resolve().parents[1]
OUTPUT = ROOT / "docs/experiments/adaptive-v2"
INPUT = ROOT / "scripts/data/recommendation_scenarios.json"
PROTOCOL = OUTPUT / "experiment_protocol.md"
LOCK = OUTPUT / "preregistration.json"
SEED = 20261218
GROUPS = ("LOW_PRICE", "SHORT_DURATION", "FAMILIAR_SERVICE")
STEPS = (0, 1, 3, 5, 10)
ALPHAS = ("0.01", "0.05", "0.10", "0.20", "0.50")
DEFAULT = "0.10"
SIZES = (10, 50, 100, 200, 500)
NAMES = ["Tắm dịu nhẹ", "Sấy khô", "Dưỡng mượt", "Cắt móng", "Chải lông", "Vệ sinh tai",
         "Tỉa lông chân", "Ủ mềm", "Tỉa gọn", "Gỡ rối", "Chăm sóc đệm chân", "Vệ sinh mặt"]


def encode(data):
    return json.dumps(data, sort_keys=True, ensure_ascii=False, separators=(",", ":"))


def sha(data):
    return hashlib.sha256(data).hexdigest()


def key(ids):
    return "+".join(sorted(ids))


def service(uid, name, price, minutes, included=()):
    return dict(id=uid, name=name, price=price, durationMinutes=minutes,
                includedServiceIds=sorted(included), coveredServiceIds=sorted(included))


def valid_combo(row, catalog):
    return all(i in catalog and not catalog[i]["includedServiceIds"] for i in row["includedServiceIds"])


def universe(request, limits=True):
    """Independent exhaustive subset oracle. Each need must be covered exactly once."""
    catalog = {s["id"]: s for s in request["catalog"]}
    needs = set(request["serviceIds"])
    history = set(request["historyServiceIds"])
    options = {}
    # Enumerate all subsets of needs for each possible package (including no package).
    for package in [None] + [s for s in catalog.values() if s["includedServiceIds"]]:
        if package and not valid_combo(package, catalog):
            continue
        covers = (set(package["includedServiceIds"]) | set(package["coveredServiceIds"])) if package else set()
        if package and not (needs & covers):
            continue
        for n in range(len(needs) + 1):
            for part in combinations(sorted(needs), n):
                if covers.intersection(part) or not needs.issubset(covers.union(part)):
                    continue
                ids = list(part) + ([package["id"]] if package else [])
                cost = sum(catalog[i]["price"] for i in ids)
                minutes = sum(catalog[i]["durationMinutes"] for i in ids)
                if limits and (minutes > request["maxDurationMinutes"] or
                               request["budget"] is not None and cost > request["budget"]):
                    continue
                options[key(ids)] = (cost, minutes, Fraction(len(history.intersection(ids)), len(ids)))
    return options


def label(options, group):
    index = GROUPS.index(group)
    levels = sorted({values[index] for values in options.values()}, reverse=index == 2)
    return {k: max(0, 3 - levels.index(v[index])) for k, v in options.items()}


def targets(labels):
    return sorted(k for k, grade in labels.items() if grade == 3)


def scenario(i):
    group = GROUPS[i // 30]
    seed = SEED + i + 1
    rng = Random(seed)

    def uid():
        return str(UUID(int=rng.getrandbits(128), version=4))

    count = rng.randint(8, 12)
    singles = [service(uid(), name, 5000 * rng.randint(6, 24), 5 * rng.randint(2, 7))
               for name in rng.sample(NAMES, count)]
    needs = rng.sample([s["id"] for s in singles], rng.randint(1, 4))
    choices = [p for n in (2, 3, 4) for p in combinations(range(count), n)
               if any(singles[j]["id"] in needs for j in p)]
    catalog = singles.copy()
    for j, part in enumerate(rng.sample(choices, rng.randint(5, 15))):
        # Price and duration are independently discounted or increased from the component totals.
        parts = [singles[k] for k in part]
        price = max(1, round(sum(s["price"] for s in parts) * rng.randint(55, 115) / 500000)) * 5000
        minutes = max(2, round(sum(s["durationMinutes"] for s in parts) * rng.randint(45, 120) / 500)) * 5
        catalog.append(service(uid(), f"Gói {j+1}", price, minutes, [s["id"] for s in parts]))
    request = dict(serviceIds=needs, catalog=catalog, budget=None, maxDurationMinutes=210, historyServiceIds=[])
    pool = universe(request)
    # Choose limits by order statistics of costs and minutes only, before assigning history.
    keep = rng.randint(4, min(13, len(pool)))
    t = sorted(v[1] for v in pool.values())[rng.randint(keep, len(pool)) - 1]
    request["maxDurationMinutes"] = max(15, t)
    request["budget"] = sorted(v[0] for v in pool.values() if v[1] <= request["maxDurationMinutes"])[keep - 1]
    if group == GROUPS[2] or i % 3:
        available = [s["id"] for s in catalog]
        request["historyServiceIds"] = sorted(rng.sample(available, rng.randint(1, count)))
        options = universe(request)
        if len({v[2] for v in options.values()}) < 2:
            # A single eligible package ID always distinguishes at least two alternatives.
            eligible = [s["id"] for s in catalog[count:] if any(s["id"] in k.split("+") for k in options)]
            request["historyServiceIds"] = [rng.choice(eligible)]
    options = universe(request)
    grades = label(options, group)
    other = next(s["id"] for s in singles if s["id"] not in needs)
    return dict(scenarioId=f"S{i+1:03d}", seed=seed, group=group, customerId=uid(), petId=uid(),
                evaluationRequestId=uid(), request=request, changedNeeds=[other],
                training=[dict(requestId=uid(), recommendationId=uid(), optionId=uid(),
                               serviceIds=[uid()], reasons=[group]) for _ in range(10)],
                relevance=grades, targets=targets(grades))


def workload(size):
    ids = [str(UUID(int=j + 1)) for j in range(size)]
    catalog = [service(ids[0], "A", 100000, 60), service(ids[1], "Extra", 50000, 15)]
    for j in range(2, size):
        catalog.append(service(ids[j], f"Combo {j}", 70000 + (j * 7919) % 185000,
                               15 + 5 * ((j * 7) % 20), ids[:2]))
    return dict(serviceIds=ids[:1], historyServiceIds=[], catalog=catalog, budget=220000, maxDurationMinutes=90)


def generate():
    return dict(seed=SEED, scenarios=[scenario(i) for i in range(90)],
                performance=[workload(size) for size in SIZES])


def validate(dataset):
    seen = set()
    assert len(dataset["scenarios"]) == 90
    for i, s in enumerate(dataset["scenarios"]):
        req = s["request"]
        options = universe(req)
        assert s["group"] == GROUPS[i // 30] and len(options) >= 4
        assert label(options, s["group"]) == s["relevance"]
        assert targets(s["relevance"]) == s["targets"]
        if s["group"] == GROUPS[2]:
            assert len({v[2] for v in options.values()}) > 1
        assert set(req) == {"catalog", "serviceIds", "budget", "maxDurationMinutes", "historyServiceIds"}
        identifiers = [s["customerId"], s["petId"], s["evaluationRequestId"]]
        identifiers.extend(row["id"] for row in req["catalog"])
        assert len(s["training"]) == 10
        for event in s["training"]:
            assert event["reasons"] == [s["group"]]
            identifiers.extend([event["requestId"], event["recommendationId"], event["optionId"], *event["serviceIds"]])
        assert len(identifiers) == len(set(identifiers)) and seen.isdisjoint(identifiers)
        seen.update(identifiers)


def hashes(dataset):
    truth = [(s["scenarioId"], s["targets"], s["relevance"]) for s in dataset["scenarios"]]
    return dict(seed=SEED, scenarios_sha256=sha(INPUT.read_bytes()), protocol_sha256=sha(PROTOCOL.read_bytes()),
                labels_sha256=sha(encode(truth).encode()))


def frozen():
    data = json.loads(INPUT.read_bytes())
    if hashes(data) != json.loads(LOCK.read_bytes()) or data != generate():
        raise ValueError("Protocol, labels or generated inputs differ from preregistration")
    validate(data)
    return data


if __name__ == "__main__":
    if not LOCK.exists():
        data = generate()
        validate(data)
        INPUT.write_bytes((encode(data) + "\n").encode())
        LOCK.write_bytes((json.dumps(hashes(data), indent=2) + "\n").encode())
    checked = frozen()
    print(hashes(checked))
    print("Eligible counts:", sorted(set(len(s["relevance"]) for s in checked["scenarios"])))
