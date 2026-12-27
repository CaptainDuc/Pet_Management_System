"""Small hand-calculated checks, separate from the scenario sweep."""
import copy
import math
import sys
import unittest
from collections import Counter
from decimal import Decimal as D
from fractions import Fraction
from pathlib import Path
from uuid import UUID

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import recommendation_data as data
import evaluate_recommendation as ev


class MetricTests(unittest.TestCase):
    def test_hits_and_reciprocal(self):
        for pos, order in enumerate(("ABC", "BAC", "BCA", "BCDA"), 1):
            m = ev.metrics(order, dict(A=3, B=2, C=1, D=0))
            self.assertEqual((m["hr1"], m["hr3"], m["mrr3"], m["targetRank"]),
                             [(1, 1, 1, 1), (0, 1, .5, 2), (0, 1, 1/3, 3), (0, 0, 0, None)][pos-1])

    def test_ndcg(self):
        m = ev.metrics("CAB", dict(A=3, B=2, C=0, D=1))
        self.assertAlmostEqual(m["ndcg3"], (7/math.log2(3)+1.5)/(7+3/math.log2(3)+.5))

    def test_tied_labels(self):
        options = {"a": (8, 5, Fraction(1, 2)), "b": (8, 7, Fraction(0)), "c": (9, 5, Fraction(2, 4))}
        for group, expected in [(ev.P, dict(a=3, b=3, c=2)), (ev.T, dict(a=3, b=2, c=3)),
                                (ev.H, dict(a=3, b=2, c=3))]:
            self.assertEqual(data.label(options, group), expected)
        grades = dict(a=3, b=3, c=2)
        self.assertEqual(ev.metrics("bac", grades)["ndcg3"], 1)
        self.assertEqual(ev.metrics("cba", grades)["mrr3"], .5)

    def test_absent_target(self):
        self.assertIsNone(ev.metrics([], {}))
        self.assertIsNone(ev.metrics(["a"], {"a": 2}))

    def test_cvr(self):
        self.assertIsNone(ev.cvr([dict(returned=0, violations=0)]))
        self.assertEqual(ev.cvr([dict(returned=3, violations=1), dict(returned=1, violations=0)]), .25)

    def test_percentage_points(self):
        self.assertAlmostEqual(ev.delta_pp(.40, .55), 15)
        self.assertAlmostEqual(ev.delta_pp(.70, .60), -10)

    def test_bootstrap_preserves_strata_and_pairs(self):
        pairs = []
        for i, group in enumerate("PPD"):
            a = dict(scenarioId=i, group=group, hr1=i % 2, mrr3=i % 2)
            b = a if i < 2 else dict(a, hr1=1, mrr3=1)
            pairs.append((a, b))
        interval = ev.bootstrap(pairs, repeats=100)
        for k in ("lo", "hi"):
            self.assertAlmostEqual(interval[f"hr1_{k}_pp"], 100/3)
            self.assertAlmostEqual(interval[f"mrr_{k}"], 1/3)
        with self.assertRaises(AssertionError):
            ev.bootstrap([(pairs[0][0], pairs[1][1])])


class FeedbackTests(unittest.TestCase):
    def test_java_vectors_and_rounding(self):
        self.assertEqual(ev.verify_ema(), 473)
        self.assertEqual(ev.learn([data.GROUPS], "0.5")[0], D("0.4583333333333333333333333333333332"))
        self.assertEqual(ev.learn([[ev.T]]*10), tuple(map(D, [".203395756725", ".738491169925", ".05811307335"])))

    def test_step_2_5(self):
        for n, expected in [
                (10, ".854717316625 .087169610025 .05811307335"),
                (15, ".50470202829389625 .46098278302366225 .0343151886824415"),
                (16, ".454231825464506625 .514884504721296025 .03088366981419735")]:
            state = ev.learn([[ev.P]]*10+[[ev.T]]*(n-10))
            self.assertEqual(state, tuple(map(D, expected.split())))

    def test_reset_and_noise(self):
        ev.learn([[ev.H]]*200)
        self.assertEqual(ev.learn([[ev.T]]), (D(".525"), D(".325"), D(".15")))
        s = dict(seed=20261219, group=ev.P)
        self.assertEqual(ev.noisy(s, 0, 0), [[ev.P]]*10)
        self.assertTrue(all(x[0] != ev.P for x in ev.noisy(s, 0, 1)))
        self.assertEqual(ev.noisy(s, 4, .2), ev.noisy(s, 4, .2))

    def test_seed_and_isolation(self):
        dataset = data.frozen()
        scenarios = dataset["scenarios"]
        self.assertEqual(Counter(s["group"] for s in scenarios), {g: 30 for g in data.GROUPS})
        self.assertEqual(data.scenario(0), scenarios[0])
        self.assertEqual(scenarios[0]["seed"], 20261219)
        self.assertEqual(len({s["petId"] for s in scenarios}), 90)
        self.assertEqual(len({s["customerId"] for s in scenarios}), 90)
        for s in scenarios:
            ids = {r["id"] for r in s["request"]["catalog"]}
            self.assertNotIn("priority", s["request"])
            self.assertNotIn("targets", s["request"])
            for event in s["training"]:
                self.assertNotEqual(s["evaluationRequestId"], event["requestId"])
                self.assertTrue(ids.isdisjoint(event["serviceIds"]))
        scenarios[1]["petId"] = scenarios[0]["petId"]
        with self.assertRaises(AssertionError):
            data.validate(dataset)

    def test_deliberate_leak_rejected(self):
        dataset = data.generate()
        s = dataset["scenarios"][0]
        s["training"][0]["serviceIds"] = s["targets"][0].split("+")
        with self.assertRaises(AssertionError):
            data.validate(dataset)


class EngineTests(unittest.TestCase):
    def setUp(self):
        self.req = ev.edge_request()
        self.pool = {str(UUID(int=i+1)): (p, m, 0) for i, (p, m) in
                     enumerate([(100000, 60), (110000, 60), (120000, 60), (200000, 30)])}

    def test_actual_pools(self):
        self.assertEqual(data.universe(self.req), self.pool)
        for w in (None, ev.learn([[ev.T]]*10)):
            self.assertEqual(ev.pool_map(ev.payload(self.req, w)), self.pool)
        self.assertEqual(ev.checked_top(self.req, self.pool, None), list(self.pool)[:3])
        self.assertEqual(ev.checked_top(self.req, self.pool, ev.learn([[ev.T]]*10))[0], list(self.pool)[3])

    def test_independent_rejection(self):
        rows, faults = ev.rank(self.req, self.pool)
        self.assertFalse(faults)
        req = copy.deepcopy(self.req)
        req.update(budget=100000, maxDurationMinutes=50)
        rows[0].update(totalPrice=120000, durationMinutes=70, items=[])
        req["catalog"][1]["includedServiceIds"] = [str(UUID(int=56))]
        req["catalog"][1]["coveredServiceIds"] = []
        rows[2]["serviceIds"] = [str(UUID(int=57))]
        violations = ev.check_options(req, rows+[rows[0]], {})
        self.assertEqual(len(violations), 4)
        self.assertEqual({f for v in violations for f in v["faults"].split("|")},
                         {"price_total", "duration_total", "items", "budget", "duration", "combo",
                          "outside_pool", "duplicate", "coverage", "service_id"})

    def test_cold_start(self):
        s = data.scenario(0)
        args = data.DEFAULT, data.universe(s["request"]), []
        v1, v2 = (ev.evaluate(s, 0, v, *args) for v in ("V1", "V2"))
        self.assertEqual(v2["routing"], "COLD_START")
        self.assertEqual(v2["modelVersion"], "knowledge-based-v1")
        self.assertEqual(v1["top3"], v2["top3"])

    def test_separate_edges(self):
        table = {"edge_cases": []}
        ev.edge_cases(table)
        self.assertEqual(len({r["case"] for r in table["edge_cases"]}), 17)


if __name__ == "__main__":
    unittest.main()
