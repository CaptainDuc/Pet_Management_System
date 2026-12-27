"""Bước 3.1, kiểm tra ngoại tuyến và phân tầng theo số mục tiêu ở lần phản hồi thứ 10."""

import argparse
import csv
import hashlib
import io
import json
import math
from collections import defaultdict
from fractions import Fraction
from pathlib import Path
from statistics import mean


HERE = Path(__file__).resolve().parent
DATA = HERE.parents[1] / "experiments" / "adaptive-v2"
GROUPS = ("LOW_PRICE", "SHORT_DURATION", "FAMILIAR_SERVICE")
METRICS = ("hr1", "hr3", "mrr3", "ndcg3")


def require(condition, message):
    if not condition:
        raise ValueError(message)


def table(name):
    with (DATA / f"{name}.csv").open(encoding="utf-8", newline="") as src:
        return list(csv.DictReader(src))


def digest(obj):
    data = json.dumps(obj, sort_keys=True, separators=(",", ":"), ensure_ascii=False)
    return hashlib.sha256(data.encode()).hexdigest()


def verify_files():
    """Dừng trước khi phân tích nếu dữ liệu khác biên bản hai lần chạy."""
    proof = json.loads((DATA / "reproducibility.json").read_bytes())
    require(proof["equal"] and proof["first"] == proof["second"], "Hai lần chạy khác nhau")
    for name, expected in proof["first"].items():
        require(name == Path(name).name, name)
        require(hashlib.sha256((DATA / name).read_bytes()).hexdigest() == expected, name)
    summary = json.loads((DATA / "summary.json").read_bytes())
    lock = json.loads((DATA / "preregistration.json").read_bytes())
    for field, expected in lock.items():
        require(summary[field] == proof[field] == expected, field)
    protocol = (DATA / "experiment_protocol.md").read_bytes()
    require(hashlib.sha256(protocol).hexdigest() == lock["protocol_sha256"], "Giao thức")
    return summary


def labels(scenarios):
    """Xác định lại nhãn từ giá, phút và phân số quen thuộc, chưa đọc thứ hạng."""
    values = defaultdict(dict)
    saved = defaultdict(dict)
    for row in table("candidates"):
        sid, plan = row["scenarioId"], row["plan"]
        s = scenarios[sid]
        cost, minutes = int(row["price"]), int(row["minutes"])
        require(cost <= int(s["budget"]) and minutes <= int(s["minutes"]), sid)
        require(plan not in values[sid], sid)
        # Lấy cực tiểu của số đối tương đương lấy cực đại độ quen.
        criteria = (cost, minutes, -Fraction(row["familiar"]))
        values[sid][plan] = criteria[GROUPS.index(s["group"])]
        saved[sid][plan] = int(row["relevance"])

    truth = {}
    for sid, s in scenarios.items():
        choices = values[sid]
        levels = sorted(set(choices.values()))
        grades = {p: max(0, 3 - levels.index(x)) for p, x in choices.items()}
        targets = sorted(p for p in grades if grades[p] == 3)
        require(len(choices) == int(s["eligible"]) and grades == saved[sid], sid)
        require(targets == json.loads(s["targets"]) and len(targets) == int(s["targetCount"]), sid)
        truth[sid] = (targets, grades)
    return truth


def dcg(grades):
    return sum((2**g - 1) / math.log2(i + 2) for i, g in enumerate(grades[:3]))


def verify_rankings(scenarios, truth, summary):
    """Tính lại từng chỉ số từ Top 3 đã lưu. Không gọi dịch vụ hay xếp hạng lại."""
    raw = table("raw_results")
    require(len(raw) == summary["evaluations"] == 900, "Số lượt")
    require(digest([json.loads(r["top3"]) for r in raw]) == summary["ranking_sha256"], "Top 3")
    returned = sum(int(r["returned"]) for r in raw)
    violations = sum(int(r["violations"]) for r in raw)
    require(returned == summary["returned"] and violations == summary["violations"], "CVR")
    require(violations / returned == summary["cvr"], "Tỷ lệ vi phạm")
    metrics = {}
    for row in raw + table("alpha_raw"):
        sid = row["scenarioId"]
        targets, grades = truth[sid]
        top = json.loads(row["top3"])
        require(row["group"] == scenarios[sid]["group"] and json.loads(row["targets"]) == targets, sid)
        require(len(top) == len(set(top)) == int(row["returned"]) == 3 and top[0] == row["top1"], sid)
        rank = next((i for i, p in enumerate(top, 1) if p in targets), None)
        require(row["targetRank"] == (str(rank) if rank else ""), sid)
        ndcg = dcg([grades[p] for p in top]) / dcg(sorted(grades.values(), reverse=True))
        scores = dict(hr1=int(rank == 1), hr3=int(bool(rank)), mrr3=1/rank if rank else 0, ndcg3=ndcg)
        key = row["alpha"], row["feedback"], row["version"], sid
        require(key not in metrics, key)
        for m, value in scores.items():
            require(abs(float(row[m]) - value) < 1e-12, (key, m))
        metrics[key] = scores

    for name in ("metrics_by_feedback", "metrics_by_profile", "metrics_by_alpha"):
        for row, saved in zip(table(name), summary[name], strict=True):
            ids = [sid for sid, s in scenarios.items() if row.get("group", s["group"]) == s["group"]]
            require(len(ids) == int(row["n"]), name)
            for version in ("V1", "V2"):
                alpha = row.get("alpha", "0.10") if version == "V2" else "0.10"
                batch = [metrics[alpha, row["feedback"], version, sid] for sid in ids]
                for m in METRICS:
                    col = version.lower() + "_" + m
                    value = mean(s[m] for s in batch)
                    require(abs(value - float(row[col])) < 1e-12 and abs(value - saved[col]) < 1e-12,
                            (name, row["feedback"], col))
    return metrics


def sensitivity(scenarios, truth, metrics):
    rows = []
    for group in ("ALL", *GROUPS):
        for kind in ("single", "multiple", "all"):
            ids = [sid for sid, s in scenarios.items() if group in ("ALL", s["group"])
                   and (kind == "all" or (len(truth[sid][0]) == 1) == (kind == "single"))]
            n = len(ids)
            a, b = (sum(metrics["0.10", "10", v, sid]["hr1"] for sid in ids) for v in ("V1", "V2"))
            rows.append(dict(group=group, targets=kind, n=n, v1_hits=a, v2_hits=b,
                             v1_hr1=round(a/n, 12), v2_hr1=round(b/n, 12),
                             delta_hr1_pp=round(100*(b-a)/n, 12)))
    return rows


def figure(rows):
    """Cùng thang 0–100% cho cả ba nhóm. Hiển thị cả số đếm và tỷ lệ."""
    svg = [
        '<svg xmlns="http://www.w3.org/2000/svg" width="1200" height="680" viewBox="0 0 1200 680"'
        ' font-family="Arial, sans-serif" fill="#102d42" role="img">',
        '<title>HR@1 theo số mục tiêu tối ưu của mỗi tình huống</title>',
        '<rect width="1200" height="680" fill="white"/>',
        '<rect x="48" y="34" width="6" height="71" fill="#007561"/>',
        '<text x="74" y="62" font-size="34" font-weight="700">HR@1 theo số phương án mục tiêu</text>',
        '<text x="75" y="100" font-size="21" fill="#455f70">Phân tích bổ sung sau thực nghiệm'
        '   ·   α = 0,10   ·   10 phản hồi nhất quán</text>',
    ]
    for tick in range(0, 101, 20):
        x = 315 + 6.3 * tick
        svg.append(f'<path d="M{x} 173 V566" stroke="#dbe5e9"/>')
        svg.append(f'<text x="{x}" y="159" text-anchor="middle" font-size="19">{tick}%</text>')
    names = {"single": "Một mục tiêu", "multiple": "Nhiều mục tiêu", "all": "Toàn bộ"}
    for i, row in enumerate(rows):
        y = 188 + 142*i
        n = row["n"]
        svg.extend([
            f'<text x="48" y="{y+34}" font-size="23" font-weight="700">{names[row["targets"]]}</text>',
            f'<text x="48" y="{y+65}" font-size="19" fill="#455f70">{n} tình huống</text>',
        ])
        for j, color in enumerate(("#3156a1", "#007561")):
            hits = row[f"v{j+1}_hits"]
            length = 630 * hits / n
            pct = f"{100*hits/n:.2f}".replace(".", ",")
            top = y + 46*j
            svg.extend([
                f'<text x="269" y="{top+25}" fill="{color}" font-size="21" font-weight="700">V{j+1}</text>',
                f'<rect x="315" y="{top}" width="{length:.3f}" height="34" fill="{color}"/>',
                f'<text x="{330+length:.3f}" y="{top+25}" font-size="21" font-weight="700">'
                f'{hits}/{n}  ({pct}%)</text>',
            ])
    svg.extend([
        '<path d="M48 604 H1152" stroke="#dbe5e9"/>',
        '<text x="48" y="646" font-size="18" fill="#455f70">PETCARE / 3.1   ·   Hình 11</text>',
        '<text x="1152" y="646" text-anchor="end" font-size="18" fill="#455f70">'
        'scenarios.csv   ·   candidates.csv   ·   raw_results.csv</text>',
        '</svg>',
    ])
    return "\n".join(svg) + "\n"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--write", action="store_true", help="Ghi lại CSV và SVG bổ sung trong analysis/")
    args = parser.parse_args()
    summary = verify_files()
    scenarios = {s["scenarioId"]: s for s in table("scenarios")}
    require(len(scenarios) == summary["scenarios"] == 90, "Số tình huống")
    truth = labels(scenarios)
    require(digest([(sid, *labels) for sid, labels in truth.items()]) == summary["labels_sha256"], "Nhãn")
    metrics = verify_rankings(scenarios, truth, summary)
    rows = sensitivity(scenarios, truth, metrics)
    buffer = io.StringIO(newline="")
    writer = csv.DictWriter(buffer, fieldnames=rows[0].keys(), lineterminator="\n")
    writer.writeheader()
    writer.writerows(rows)
    for suffix, data in ((".csv", buffer.getvalue()), (".svg", figure(rows[:3]))):
        path = HERE / ("tie_sensitivity" + suffix)
        if args.write:
            path.write_bytes(data.encode("utf-8"))
        else:
            require(path.read_text(encoding="utf-8") == data, path.name)
    print(buffer.getvalue(), end="")


if __name__ == "__main__":
    main()
