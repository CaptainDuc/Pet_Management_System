import unittest
from copy import deepcopy
from decimal import Context, Decimal as D, Inexact, ROUND_DOWN, localcontext
from fractions import Fraction as F
from itertools import permutations
from random import Random
from uuid import UUID

from adaptive import Candidate, rank_adaptive


def uid(i):
    return UUID(int=i)


def plan(i, price, minutes, *others):
    return Candidate(tuple(map(uid, (i, *others))), D(price), minutes)


def weights(p, t, h):
    return dict(wPrice=D(p), wDuration=D(t), wHistory=D(h))


def order(rows):
    return [row.candidate.service_ids[0].int for row in rows]


PRICE = weights(1, 0, 0)
TIME = weights(0, 1, 0)
HISTORY = weights(0, 0, 1)
P10 = weights("0.854717316625", "0.087169610025", "0.05811307335")
T10 = weights("0.203395756725", "0.738491169925", "0.05811307335")
H10 = weights("0.203395756725", "0.087169610025", "0.70943463325")
REVISIONS = {
    10: P10,
    15: weights("0.50470202829389625", "0.46098278302366225", "0.0343151886824415"),
    16: weights("0.454231825464506625", "0.514884504721296025", "0.03088366981419735"),
}
GOLDEN = [plan(1, 200000, 90), plan(2, 300000, 45), plan(3, 250000, 60)]
FOUR = [plan(1, 100000, 60), plan(2, 110000, 60), plan(3, 120000, 60), plan(4, 200000, 30)]
PAIR = [plan(1, 100000, 60), plan(2, 200000, 30)]
FREE = [plan(1, 0, 90), plan(2, 100000, 60), plan(3, 200000, 30)]
CLOSE = weights(0, "0." + "9" * 33, "1e-33")


def cents(value):
    """Half up for nonnegative rational values, using integer division."""
    return D((value * 100 + F(1, 2)) // 1).scaleb(-2)


def reference(candidates, profile, history):
    """Exact fractions. Count familiar items by membership, independently of set intersection."""
    cheapest = min(F(c.total_price) for c in candidates)
    shortest = min(c.duration_minutes for c in candidates)
    wp, wt, wh = (F(profile[k]) for k in ("wPrice", "wDuration", "wHistory"))
    results = {}
    for c in candidates:
        p = cheapest / F(c.total_price) if c.total_price else F(1)
        t = F(shortest, c.duration_minutes)
        h = F(sum(i in history for i in c.service_ids), len(c.service_ids))
        parts = dict(needs=F(40), price=60 * wp * p, duration=60 * wt * t, history=60 * wh * h)
        score = sum(parts.values())
        results[c] = ((p, t, h), (score - 40) / 60, score, parts)
    return results


def seeded_cases():
    rng = Random(20261218)
    for _ in range(120):
        plans = []
        for i in range(1, rng.randint(1, 12) + 1):
            other = rng.sample(range(20, 30), rng.randrange(6))
            plans.append(plan(i, D(rng.randint(0, 10**7)).scaleb(-2), rng.randint(1, 210), *other))
        a, b = sorted(rng.sample(range(10001), 2))
        profile = weights(*(D(x).scaleb(-4) for x in (a, b - a, 10000 - b)))
        history = [uid(rng.randrange(1, 30)) for _ in range(rng.randrange(20))]
        yield plans, profile, history


class InputTests(unittest.TestCase):
    def test_weights_required_even_for_empty_pool(self):
        for invalid in (None, {}, [1, 0, 0], {"wPrice": 1, "wDuration": 0}):
            with self.subTest(invalid=invalid), self.assertRaises(ValueError):
                rank_adaptive([], invalid)
        for key in PRICE:
            for value in (None, True, False, 0.0, "bad", D("NaN"), D("sNaN"), D("Infinity"),
                          D("-Infinity"), D("-1e-40"), D("1." + "0" * 39 + "1")):
                with self.subTest(key=key, value=value), self.assertRaises(ValueError):
                    rank_adaptive(PAIR, PRICE | {key: value})

    def test_exact_tolerance_and_saturation(self):
        for component in ("0.4", "0.6", "0.50000000100000000000000000000000000001",
                          "0.49999999899999999999999999999999999999"):
            with self.subTest(component=component), self.assertRaises(ValueError):
                rank_adaptive(PAIR, weights(component, "0.5", 0))
        for component in ("0.499999999", "0.500000001"):
            profile = weights(component, "0.5", 0)
            row, = rank_adaptive(PAIR[:1], profile).ranked
            self.assertEqual(row.raw_score, min(D(1), D(component) + D("0.5")))
            self.assertEqual(row.unrounded_components["price"], D(component) * 60)
            self.assertLessEqual(abs(sum(row.unrounded_components.values()) - row.unrounded_score), D("6e-8"))
            self.assertLessEqual(row.unrounded_score, 100)
            self.assertEqual(row.score, D("100.00"))
        rows = rank_adaptive(PAIR, weights("0.500000001", "0.5", 0)).ranked
        self.assertEqual(rows[0].raw_score, D("0.750000001"))  # no rescaling

    def test_invalid_plan_fails_instead_of_being_filtered(self):
        for ids in ((), None, (uid(1), uid(1)), (None,), ("not-a-uuid",), tuple(map(uid, range(7)))):
            with self.subTest(ids=ids), self.assertRaises(ValueError):
                Candidate(ids, 1, 1)
        for price in (True, False, -1, None, "one", 0.1, D("NaN"), D("Infinity"), D("-Infinity"),
                      D("0.001"), D("10000000000000")):
            with self.subTest(price=price), self.assertRaises(ValueError):
                Candidate((uid(1),), price, 1)
        for minutes in (0, -1, 211, D(1), 1.5, True, False, None, D("NaN"), D("Infinity")):
            with self.subTest(minutes=minutes), self.assertRaises(ValueError):
                Candidate((uid(1),), 1, minutes)
        with self.assertRaises(ValueError):
            rank_adaptive(FOUR + [None], PRICE)
        with self.assertRaises(ValueError):
            rank_adaptive(PAIR, PRICE, [str(uid(1))])

    def test_duplicate_set_even_outside_top_three(self):
        with self.assertRaisesRegex(ValueError, "Duplicate service set"):
            rank_adaptive(FOUR + [plan(5, 300000, 30, 6), plan(6, 400000, 45, 5)], PRICE)


class FeatureTests(unittest.TestCase):
    def test_price_and_duration_ratios(self):
        plans = [plan(1, 200000, 30), plan(2, 300000, 60), plan(3, 400000, 90)]
        rows = rank_adaptive(plans, PRICE).ranked
        self.assertEqual([r.feature_price for r in rows], [1, D("0." + "6" * 33 + "7"), D("0.5")])
        self.assertEqual([r.feature_duration for r in rows], [1, D("0.5"), D("0." + "3" * 34)])
        self.assertTrue(all(r.feature_history == 0 for r in rows))

    def test_zero_price(self):
        for plans, prices in ((FREE[:1], [1]), (FREE, [1, 0, 0]), (FREE[:1] + [plan(4, 0, 15)], [1, 1])):
            result = rank_adaptive(plans, PRICE)
            self.assertEqual(result.min_price, 0)
            self.assertEqual([r.feature_price for r in result.ranked], prices)
            self.assertEqual([r.score for r in result.ranked], [40 + 60 * p for p in prices])

    def test_history_counts_distinct_plan_ids(self):
        c = plan(1, 1, 10, 2, 3)
        for ids, expected in (([], 0), ([9], 0), ([1, 2, 3, 9], 1), ([1, 2, 1, 9], D("0." + "6" * 33 + "7"))):
            row, = rank_adaptive([c], HISTORY, map(uid, ids)).ranked
            self.assertEqual(row.feature_history, expected)
            self.assertEqual(row.raw_score, expected)

    def test_v1_combo_identity_and_source_order(self):
        import main

        combo = main.CatalogService(id=uid(4), name="Combo", price=120000, durationMinutes=45,
                                    includedServiceIds={uid(1), uid(2)}, coveredServiceIds={uid(5)})
        single = main.CatalogService(id=uid(3), name="Single", price=30000, durationMinutes=15)
        original = [combo, single]
        before = deepcopy(original)
        ids = [s.id for s in original]
        candidate = Candidate(ids, main.price(original), main.duration(original), source=original)
        first, = rank_adaptive([candidate], HISTORY, [uid(1), uid(2), uid(5)]).ranked
        second, = rank_adaptive([candidate], HISTORY, [uid(4)]).ranked
        self.assertEqual((first.feature_history, second.feature_history), (0, D("0.5")))
        self.assertIs(first.candidate.source, original)
        self.assertEqual(original, before)
        self.assertEqual(ids, [uid(4), uid(3)])
        self.assertEqual(candidate.service_ids, tuple(ids))

    def test_monotonicity_with_fixed_minima(self):
        anchor = plan(9, 100, 15)
        for axis in ("price", "duration", "history"):
            previous = None
            for n in range(6):
                price = 200 - 20 * n if axis == "price" else 200
                minutes = 65 - 10 * n if axis == "duration" else 65
                c = plan(1, price, minutes, 2, 3, 4, 5)
                history = list(map(uid, range(1, n + 1))) if axis == "history" else []
                result = rank_adaptive([anchor, c], P10, history)
                row = next(r for r in result.ranked if r.candidate == c)
                self.assertEqual((result.min_price, result.min_duration), (100, 15))
                current = (getattr(row, "feature_" + axis), row.unrounded_components[axis], row.raw_score)
                if previous:
                    for old, new in zip(previous, current):
                        self.assertLessEqual(old, new)
                previous = current


def v1_four():
    """A standalone need plus three combos covering it. Execute the unchanged V1 ranker."""
    import main

    catalog = [main.CatalogService(id=c.service_ids[0], name=chr(65 + i), price=c.total_price,
                                   durationMinutes=c.duration_minutes, includedServiceIds={uid(1), uid(5)} if i else set())
               for i, c in enumerate(FOUR)]
    catalog.append(main.CatalogService(id=uid(5), name="Extra", price=50000, durationMinutes=15))
    request = main.RecommendRequest(serviceIds=[uid(1)], catalog=catalog)
    return main.rank(request)


def v1_points(candidate):
    # V1 rounds each contribution to cents before summing. No history in FOUR.
    return (40 + cents(F(35 * 100000) / F(candidate.total_price))
            + cents(F(15 * 30, candidate.duration_minutes)))


class RankingTests(unittest.TestCase):
    def test_pool_sizes_and_empty_minima(self):
        for n in range(5):
            result = rank_adaptive(FOUR[:n], PRICE)
            self.assertEqual(result.candidate_count, n)
            self.assertEqual(result.top_three, result.ranked[:3])
            self.assertEqual(len(result.top_three), min(n, 3))
            self.assertEqual([r.rank for r in result.ranked], list(range(1, n + 1)))
            self.assertEqual([r.candidate for r in result.ranked], FOUR[:n])
            self.assertEqual(result.min_price, 100000 if n else None)
            self.assertEqual(result.min_duration, (30 if n == 4 else 60) if n else None)

    def test_fourth_in_v1_wins_in_v2(self):
        v1 = v1_four()
        self.assertEqual(v1["modelVersion"], "knowledge-based-v1")
        self.assertEqual(v1["candidateCount"], 4)
        self.assertEqual([o["serviceIds"] for o in v1["recommendations"]], [[str(uid(i))] for i in (1, 2, 3)])
        points = [v1_points(c) for c in FOUR]
        self.assertEqual(points, [D("82.50"), D("79.32"), D("76.67"), D("72.50")])
        self.assertEqual([D(str(o["score"])) for o in v1["recommendations"]], points[:3])
        result = rank_adaptive(FOUR, T10)
        self.assertEqual((result.candidate_count, result.min_price, result.min_duration), (4, 100000, 30))
        self.assertEqual(order(result.ranked), [4, 1, 2, 3])
        self.assertEqual(order(result.top_three), [4, 1, 2])
        self.assertEqual(v1_four(), v1)

    def test_both_minima_outside_top_three(self):
        plans = FOUR + [plan(5, 150000, 90)]
        result = rank_adaptive(plans, H10, [uid(2), uid(3), uid(5)])
        self.assertEqual(order(result.top_three), [2, 3, 5])
        self.assertEqual((result.min_price, result.min_duration), (100000, 30))
        self.assertEqual(result.ranked[2].feature_price, D("0." + "6" * 33 + "7"))
        self.assertEqual(result.ranked[2].feature_duration, D("0." + "3" * 34))

    def test_canonical_tie_breaks_in_every_permutation(self):
        a, b = plan(5, 10, 30, 1), plan(2, 10, 30, 3)
        slow, costly = plan(4, 10, 45), plan(6, 20, 15)
        for batch in permutations([a, b, slow, costly]):
            rows = rank_adaptive(batch, HISTORY).ranked
            self.assertEqual([r.candidate for r in rows], [a, b, slow, costly])
        self.assertEqual(a.service_ids, (uid(5), uid(1)))
        reversed_ids = [plan(1, 10, 30, 5), plan(3, 10, 30, 2)]
        self.assertEqual(order(rank_adaptive(reversed_ids[::-1], HISTORY).ranked), [1, 3])
        self.assertEqual(order(rank_adaptive([a, plan(1, 10, 30)], HISTORY).ranked), [1, 5])

    def test_display_tie_resolved_by_full_raw_score(self):
        rows = rank_adaptive(FOUR[:2], CLOSE, [uid(2)]).ranked
        self.assertEqual(order(rows), [2, 1])
        self.assertEqual([r.score for r in rows], [D("100.00")] * 2)
        self.assertEqual(rows[0].raw_score - rows[1].raw_score, D("1e-33"))
        plans = [plan(1, 100, 210), plan(2, 200, 209)]
        rows = rank_adaptive(plans, weights(0, "0.001", "0.999")).ranked
        self.assertEqual(order(rows), [2, 1])  # 209/210 would tie at two decimals
        self.assertEqual(rows[0].score, rows[1].score)

    def test_revisions_and_history_are_independent_between_calls(self):
        for revision, expected in ((10, [1, 2]), (15, [1, 2]), (16, [2, 1])):
            rows = rank_adaptive(PAIR, REVISIONS[revision]).ranked
            self.assertEqual(order(rows), expected)
            a, b = sorted(rows, key=lambda r: r.candidate.total_price)
            self.assertEqual((a.feature_price, a.feature_duration, a.feature_history), (1, D("0.5"), 0))
            self.assertEqual((b.feature_price, b.feature_duration, b.feature_history), (D("0.5"), 1, 0))
        before = rank_adaptive(PAIR, H10)
        self.assertEqual(order(before.ranked), [1, 2])
        self.assertEqual(order(rank_adaptive(PAIR, H10, [uid(2)]).ranked), [2, 1])
        self.assertEqual(before, rank_adaptive(PAIR, H10))


class PrecisionTests(unittest.TestCase):
    def test_display_half_up_and_total_from_raw(self):
        row, = rank_adaptive(PAIR[:1], weights("0.00075", 0, "0.99925")).ranked
        self.assertEqual(row.unrounded_score, D("40.045"))
        self.assertEqual(row.score, D("40.05"))
        self.assertEqual(row.component_scores["price"], D("0.05"))
        row, = rank_adaptive(PAIR[:1], weights("0.000075", "0.000075", "0.99985")).ranked
        self.assertEqual(row.score, D("40.01"))
        self.assertEqual(sum(row.component_scores.values()), 40)
        self.assertTrue(all(v.as_tuple().exponent == -2 for v in row.component_scores.values()))
        self.assertEqual(row.score.as_tuple().exponent, -2)

    def test_isolated_context_and_decimal128(self):
        expected = rank_adaptive(GOLDEN, T10, [uid(3)])
        with localcontext(Context(prec=3, rounding=ROUND_DOWN, Emin=-4, Emax=4)) as outer:
            outer.traps[Inexact] = True
            original = repr(outer)
            plans = [plan(1, 200000, 90), plan(2, 300000, 45), plan(3, 250000, 60)]
            actual = rank_adaptive(plans, T10, [uid(3)])
            self.assertEqual(expected, actual)
            self.assertEqual(len(actual.ranked[0].feature_price.as_tuple().digits), 34)
            with self.assertRaises(ValueError):
                rank_adaptive(plans, weights(1, 0, "1e-8"))
            self.assertEqual(repr(outer), original)

    def test_half_even_on_the_product_without_rounding_the_weight_first(self):
        # At 35 significant digits, ties end in either an even 0 or an odd 1.
        for suffix, last in (("05", "0"), ("15", "2"), ("11", "1")):
            wp = "0.5" + "0" * 32 + suffix
            rows = rank_adaptive(PAIR, weights(wp, 0, "0.5")).ranked
            self.assertEqual(rows[0].raw_score, D("0.5" + "0" * 32 + last))
            if suffix == "11":
                # Half of 0.5 + 1.1e-34 is 0.25 + 5.5e-35. Pre-rounding would give 0.25.
                self.assertEqual(rows[1].raw_score, D("0.25" + "0" * 31 + "1"))

    def test_ema_tiny_contribution(self):
        # Java CSV from step 2.4, P, alpha=0.1, n=1000.
        profile = weights("0.9999999999999999999999999999999996",
                          "4.369678129306629024149936547911642E-47",
                          "2.913118752871086016099957698607766E-47")
        a, b = rank_adaptive(FREE[:2], profile, [uid(2)]).ranked
        self.assertEqual(a.feature_price, 1)
        self.assertEqual(b.raw_score, D("7.282796882177715040249894246519408E-47"))
        self.assertGreater(b.unrounded_components["history"], 0)
        self.assertEqual(b.component_scores["history"], 0)

    def assert_reference(self, plans, profile, history):
        expected = reference(plans, profile, history)
        actual = rank_adaptive(plans, profile, history)
        by_exact_score = sorted(plans, key=lambda c: (-expected[c][1], c.total_price,
                                                     c.duration_minutes, sorted(map(str, c.service_ids))))
        self.assertEqual([r.candidate for r in actual.ranked], by_exact_score)
        for r in actual.ranked:
            features, raw, score, parts = expected[r.candidate]
            for x, y in zip((r.feature_price, r.feature_duration, r.feature_history), features):
                self.assertTrue(x.is_finite() and 0 <= x <= 1)
                self.assertLessEqual(abs(F(x) - y), F(5, 10**35))
            self.assertTrue(0 <= r.raw_score <= 1)
            self.assertTrue(40 <= r.unrounded_score <= 100 and 40 <= r.score <= 100)
            self.assertLessEqual(abs(F(r.raw_score) - raw), F(2, 10**33))
            self.assertLessEqual(abs(F(r.unrounded_score) - score), F(2, 10**31))
            self.assertEqual(r.score, cents(score))
            self.assertEqual(r.component_scores, {k: cents(v) for k, v in parts.items()})
            self.assertEqual(set(r.unrounded_components), set(parts))
            for k, v in r.unrounded_components.items():
                self.assertLessEqual(abs(F(v) - parts[k]), F(2, 10**32))
            self.assertLessEqual(abs(sum(map(F, r.unrounded_components.values())) - F(r.unrounded_score)),
                                 F(2, 10**31))
        return actual

    def test_golden_profiles_from_closed_form(self):
        retained = F(9, 10) ** 10
        for i, (profile, expected) in enumerate(((P10, [1, 3, 2]), (T10, [2, 3, 1]), (H10, [3, 1, 2]))):
            exact = [F(x, 60) * retained + (1 - retained if i == j else 0)
                     for j, x in enumerate((35, 15, 10))]
            self.assertEqual(list(map(F, profile.values())), exact)
            result = self.assert_reference(GOLDEN, profile, [uid(3)])
            self.assertEqual(order(result.top_three), expected)

    def test_seeded_exact_oracle_and_no_mutation(self):
        for index, (plans, profile, history) in enumerate(seeded_cases()):
            with self.subTest(index=index):
                before = deepcopy((plans, profile, history))
                result = self.assert_reference(plans, profile, history)
                repeated = rank_adaptive(reversed(plans), dict(reversed(list(profile.items()))), history[::-1])
                self.assertEqual(result, repeated)
                self.assertEqual((plans, profile, history), before)


if __name__ == "__main__":
    unittest.main()
