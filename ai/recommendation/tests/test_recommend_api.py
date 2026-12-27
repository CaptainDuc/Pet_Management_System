import json
import unittest
from decimal import Decimal, localcontext
from unittest.mock import patch
from uuid import UUID

from fastapi.testclient import TestClient

import main


def uid(i):
    return str(UUID(int=i))


def service(i, name, price, minutes, include=(), cover=()):
    return dict(id=uid(i), name=name, price=price, durationMinutes=minutes,
                includedServiceIds=list(map(uid, include)), coveredServiceIds=list(map(uid, cover)))


def four():
    # The three combos cover A. The extra service is not itself a requested need.
    return {"serviceIds": [uid(1)], "historyServiceIds": [], "budget": 300000, "maxDurationMinutes": 90,
            "catalog": [service(1, "A", 100000, 60), service(2, "B", 110000, 60, [1, 5]),
                        service(3, "C", 120000, 60, [1, 5]), service(4, "D", 200000, 30, [1, 5]),
                        service(5, "Extra", 50000, 15)]}


def coverage():
    return {"serviceIds": [uid(1), uid(2), uid(3)], "historyServiceIds": [uid(4), uid(5), uid(6)],
            "budget": 180000, "maxDurationMinutes": 75,
            "catalog": [service(1, "Bath", 100000, 45), service(2, "Nails", 70000, 30),
                        service(3, "Ears", 30000, 15), service(4, "Combo", 120000, 45, [1, 5, 6], [2]),
                        service(5, "Trim", 80000, 30, cover=[2]), service(6, "Brush", 20000, 15),
                        service(7, "Nested", 1, 1, [1, 4]), service(8, "Missing", 1, 1, [1, 99]),
                        service(9, "Costly", 180001, 15, [1, 2, 3]),
                        service(10, "Slow", 1000, 76, [1, 2, 3]), service(11, "Unrelated", 1, 1, [6])]}


# Captured from the legacy HTTP endpoint before extracting candidate generation.
MESSAGE = ("Gợi ý đáp ứng đủ nhu cầu đã chọn. Giá niêm yết chưa trừ ưu đãi; "
           "giờ trống được kiểm tra khi đặt lịch.")
LOWEST = "Giá thấp nhất trong các phương án đang so sánh."
FASTEST = "Thời lượng ngắn nhất trong các phương án đang so sánh."


def legacy_four():
    expected = []
    for i, name, price, score, price_score in ((1, "A", 100000, 82.5, 35.0),
                                                (2, "B", 110000, 79.32, 31.82),
                                                (3, "C", 120000, 76.67, 29.17)):
        expected.append(dict(serviceIds=[uid(i)], items=[dict(id=uid(i), name=name, price=price, durationMinutes=60)],
                             totalPrice=price, durationMinutes=60, savings=0, score=score,
                             scores=dict(needs=40.0, price=price_score, duration=7.5, history=0.0),
                             reasons=["Đáp ứng đủ 1 nhu cầu đã chọn."] + ([LOWEST] if i == 1 else []),
                             extraServices=[] if i == 1 else ["Extra"]))
    return dict(modelVersion="knowledge-based-v1", baselinePrice=100000, baselineDurationMinutes=60,
                candidateCount=4, recommendations=expected, message=MESSAGE)


class ApiTest(unittest.TestCase):
    def setUp(self):
        key = "test-only"
        self.enterContext(patch.object(main, "INTERNAL_KEY", key))
        self.client = self.enterContext(TestClient(main.app, headers={"X-Internal-Key": key}))

    def recommend(self, data):
        response = self.client.post("/recommend", json=data)
        self.assertEqual(response.status_code, 200, response.text)
        return response.json()


class LegacyContractTest(ApiTest):
    def test_full_top_three_and_tie_break(self):
        self.assertEqual(self.recommend(four()), legacy_four())
        tied = four()
        for s in tied["catalog"][:4]:
            s.update(price=100000, durationMinutes=60)
        tied["catalog"].reverse()
        result = self.recommend(tied)
        self.assertEqual([o["serviceIds"] for o in result["recommendations"]], [[uid(i)] for i in (1, 2, 3)])

    def test_coverage_combo_uncovered_single_and_limits(self):
        expected = dict(modelVersion="knowledge-based-v1", baselinePrice=200000, baselineDurationMinutes=90,
                        candidateCount=1, message=MESSAGE, recommendations=[dict(
                            serviceIds=[uid(3), uid(4)],
                            items=[dict(id=uid(3), name="Ears", price=30000, durationMinutes=15),
                                   dict(id=uid(4), name="Combo", price=120000, durationMinutes=45)],
                            totalPrice=150000, durationMinutes=60, savings=50000, score=95.0,
                            scores=dict(needs=40.0, price=35.0, duration=15.0, history=5.0),
                            reasons=["Đáp ứng đủ 3 nhu cầu đã chọn.",
                                     "Tiết kiệm 50.000 ₫ so với đặt riêng các nhu cầu đã chọn.",
                                     LOWEST, FASTEST, "Bé từng sử dụng: Combo."],
                            extraServices=["Brush"])])
        self.assertEqual(self.recommend(coverage()), expected)

    def test_empty_response_and_limit_hints(self):
        for minutes, hint in ((90, "Để đáp ứng đủ nhu cầu trong 90 phút, bạn cần tăng ngân sách lên ít nhất 100.000 ₫."),
                              (15, "Phương án ít tốn nhất cần 100.000 ₫ và 60 phút.")):
            expected = legacy_four() | dict(candidateCount=0, recommendations=[],
                                            message=hint + " Bạn có thể điều chỉnh giới hạn hoặc bớt nhu cầu.")
            self.assertEqual(self.recommend(four() | dict(budget=90000, maxDurationMinutes=minutes)), expected)


V1 = "knowledge-based-v1"
V2 = "adaptive-v2"


def profile(price, duration, history):
    return dict(price=price, duration=duration, history=history)


CHEAP = profile("0.854717316625", "0.087169610025", "0.05811307335")
FAST = profile("0.203395756725", "0.738491169925", "0.05811307335")
FAMILIAR = profile("0.203395756725", "0.087169610025", "0.70943463325")


def adaptive(data, weights=FAST):
    return data | dict(modelVersion=V2, weights=weights)


def names(options):
    return [o["items"][0]["name"] for o in options]


class RequestContractTest(ApiTest):
    def invalid(self, data):
        result = self.client.post("/recommend", json=data)
        self.assertEqual(result.status_code, 422, result.text)
        self.assertNotIn('"input"', result.text)
        self.assertNotIn(FAST["price"], result.text)

    def test_default_explicit_and_diagnostic_v1(self):
        for controls in ({}, {"modelVersion": V1}, {"includeDiagnostics": False}):
            self.assertEqual(self.recommend(four() | controls), legacy_four())
        result = self.recommend(four() | dict(modelVersion=V1, includeDiagnostics=True))
        self.assertEqual(result.pop("diagnostics"), dict(minPrice=100000, minDurationMinutes=30))
        for row in result["recommendations"]:
            self.assertIsInstance(row.pop("rawScore"), str)
            self.assertTrue(all(isinstance(x, str) for x in row.pop("features").values()))
        self.assertEqual(result, legacy_four())

    def test_v1_rounds_components_independently_of_diagnostics(self):
        data = four()
        data["catalog"][0].update(durationMinutes=30)
        data["catalog"][2].update(durationMinutes=31)
        result = self.recommend(data | dict(includeDiagnostics=True))
        row = next(o for o in result["recommendations"] if o["serviceIds"] == [uid(3)])
        self.assertEqual(row["scores"], dict(needs=40, price=29.17, duration=14.52, history=0))
        self.assertEqual(row["score"], 83.69)
        self.assertEqual(row["features"]["price"], "0.8" + "3" * 33)
        self.assertEqual(row["features"]["duration"], "0.9677419354838709677419354838709677")
        # minPrice / price = 5/6, minMinutes / minutes = 30/31, no history.
        raw = Decimal(row["rawScore"])
        self.assertLess(abs(raw - (Decimal(175) / 6 + Decimal(450) / 31) / 60), Decimal("1e-27"))
        self.assertEqual((40 + 60 * raw).quantize(Decimal("0.01")), Decimal("83.68"))

    def test_version_weights_and_diagnostics_switch(self):
        for controls in (dict(modelVersion="future"), dict(modelVersion=None), dict(weights=FAST),
                         dict(modelVersion=V1, weights=FAST), dict(modelVersion=V1, weights=None),
                         dict(modelVersion=V2), dict(modelVersion=V2, weights=None),
                         dict(includeDiagnostics="false"), dict(includeDiagnostics=1)):
            with self.subTest(controls=controls):
                self.invalid(four() | controls)

    def test_weight_schema_range_and_size(self):
        invalid = [[], {}, "0.5", dict(price="1", duration="0"),
                   dict(wPrice="1", wDuration="0", wHistory="0"), FAST | {"unknown": "0"},
                   profile("-1e-40", "1", "0"), profile("1.0000000001", "0", "0"),
                   profile("0.1", "0.2", "0.3"), profile("0.500000001" + "0"*40 + "1", "0.5", "0")]
        for value in (None, False, True, 0, 0.0, "NaN", "Infinity", "-Infinity", "", " 0", "0_0",
                      "1e-999999999", "0e1000", "0." + "0"*127, "0." + "0"*10000):
            invalid.append(profile("1", "0", value))
        for i, bad in enumerate(invalid):
            with self.subTest(i=i):
                self.invalid(adaptive(four() | dict(budget=0), bad))

    def test_raw_nonfinite_tokens_and_fractional_money_are_rejected(self):
        data = adaptive(four(), profile("1", "0", "0"))
        for field, tokens in (('"history": "0"', ["NaN", "Infinity", "-Infinity", "1e900"]),
                              ('"price": 100000', ["1.00000000000000000000000000001", "1e-10000000",
                                                   "NaN", "Infinity", "1e123456789123456789123456789"])):
            for token in tokens:
                wire = json.dumps(data).replace(field, field.split(":")[0] + ": " + token)
                with self.subTest(field=field, token=token):
                    result = self.client.post("/recommend", content=wire, headers={"Content-Type": "application/json"})
                    self.assertEqual(result.status_code, 422, result.text)

    def test_domain_limits_apply_to_v2_only(self):
        data = four()
        data["catalog"][0]["price"] = "100000.001"
        self.assertEqual(self.recommend(data)["baselinePrice"], 100000.001)
        self.invalid(adaptive(data))
        for field, value in (("price", True), ("price", "10000000000000"), ("price", "-0.01"),
                             ("durationMinutes", True), ("durationMinutes", 1.1), ("durationMinutes", 0)):
            data = four()
            data["catalog"][0][field] = value
            self.invalid(adaptive(data))
        self.invalid(adaptive(four() | dict(budget="100000.001")))
        overflow = dict(serviceIds=[uid(1), uid(2)], catalog=[service(1, "A", "9999999999999.99", 15),
                                                             service(2, "B", "0.01", 15)])
        self.invalid(adaptive(overflow))
        data = four()
        data["catalog"][0]["price"] = "100000.0100"
        result = self.recommend(adaptive(data) | dict(includeDiagnostics=True, budget="100000.01"))
        self.assertEqual(result["diagnostics"]["minPrice"], 100000.01)
        self.assertEqual(result["candidateCount"], 1)

    def test_v2_adds_catalog_prices_before_budget_comparison_in_decimal128(self):
        request = adaptive(dict(serviceIds=[uid(1), uid(2)], includeDiagnostics=True,
                                catalog=[service(1, "A", "100000.01", 30), service(2, "B", "20000.02", 40)]))
        with localcontext() as outer:
            outer.prec = 3
            result = self.recommend(request)
            self.assertEqual(result["baselinePrice"], 120000.03)
            self.assertEqual(result["options"][0]["totalPrice"], 120000.03)
            below = self.recommend(request | dict(budget="120000.02"))
            self.assertEqual(below["candidateCount"], 0)
            self.assertEqual(outer.prec, 3)

    def test_v2_public_shape_and_private_inputs(self):
        data = adaptive(four() | dict(customerId="private-owner", petId="private-pet", historyServiceIds=[uid(99)]))
        result = self.recommend(data)
        self.assertEqual(result, self.recommend(data | dict(includeDiagnostics=False)))
        self.assertEqual(set(result), {"modelVersion", "baselinePrice", "baselineDurationMinutes",
                                       "candidateCount", "options", "message"})
        for option in result["options"]:
            self.assertEqual(set(option), set(legacy_four()["recommendations"][0]))
            self.assertEqual(set(option["scores"]), {"needs", "price", "duration", "history"})
        for diagnostics in (False, True):
            text = self.client.post("/recommend", json=data | dict(includeDiagnostics=diagnostics)).text
            for private in ("private-owner", "private-pet", "weights", "customerId", "petId", "historyServiceIds",
                            FAST["duration"], uid(99), "test-only"):
                self.assertNotIn(private, text)

    def test_internal_auth_and_products(self):
        product = dict(pet=dict(species="CAT"), budget=90000,
                       catalog=[dict(variantId=uid(30), categoryId=uid(31), category="CARE",
                                     species="BOTH", label="M", price=60000, available=True)])
        for path, body in (("/recommend", four()), ("/recommend", adaptive(four())), ("/recommend-products", product)):
            self.assertEqual(self.client.post(path, json=body, headers={"X-Internal-Key": "wrong"}).status_code, 401)
            with patch.object(main, "INTERNAL_KEY", ""):
                self.assertEqual(self.client.post(path, json=body).status_code, 503)
        self.client.headers.pop("X-Internal-Key")
        self.assertEqual(self.client.post("/recommend", json=adaptive(four())).status_code, 401)
        response = self.client.post("/recommend-products", json=product, headers={"X-Internal-Key": "test-only"})
        self.assertEqual(response.status_code, 200)
        self.assertEqual(response.json()["modelVersion"], "products-v1")
        self.assertEqual(response.json()["recommendations"][0]["variantIds"], [uid(30)])


class EngineIntegrationTest(ApiTest):
    def test_real_four_plan_demo_and_decimal_json(self):
        request = four()
        v1 = self.recommend(request | dict(includeDiagnostics=True))
        with patch.object(main, "rank_adaptive", wraps=main.rank_adaptive) as calculator:
            response = self.client.post("/recommend", json=adaptive(request) | dict(includeDiagnostics=True))
        self.assertEqual(response.status_code, 200)
        v2 = json.loads(response.content, parse_float=Decimal)
        calculator.assert_called_once()
        candidates, mapped, history = calculator.call_args.args
        self.assertEqual(history, set())
        self.assertEqual(mapped, dict(wPrice=Decimal(FAST["price"]), wDuration=Decimal(FAST["duration"]),
                                      wHistory=Decimal(FAST["history"])))
        self.assertEqual([(str(c.service_ids[0]), c.total_price, c.duration_minutes) for c in candidates],
                         [(uid(1), 100000, 60), (uid(2), 110000, 60), (uid(3), 120000, 60), (uid(4), 200000, 30)])
        for c in candidates:
            self.assertEqual(c.service_ids, tuple(s.id for s in c.source.services))
            self.assertEqual(c.total_price, main.price(c.source.services))
            self.assertEqual(c.duration_minutes, main.duration(c.source.services))
        for result in (v1, v2):
            self.assertEqual(result["candidateCount"], 4)
            self.assertEqual(result["diagnostics"], dict(minPrice=100000, minDurationMinutes=30))
        self.assertEqual(names(v1["recommendations"]), ["A", "B", "C"])
        self.assertEqual(names(v2["options"]), ["D", "A", "B"])
        self.assertEqual(v2["modelVersion"], V2)
        d, a, b = v2["options"]
        self.assertEqual([o["score"] for o in (d, a, b)], list(map(Decimal, ["90.41", "74.36", "73.25"])))
        self.assertEqual(d["scores"], dict(needs=40, price=Decimal("6.10"), duration=Decimal("44.31"), history=0))
        self.assertEqual(d["rawScore"], "0.8401890482875")
        self.assertEqual(d["features"], dict(price="0.5", duration="1", history="0"))
        self.assertEqual(b["features"]["price"], "0.9090909090909090909090909090909091")
        self.assertEqual(b["rawScore"], "0.5541508183488636363636363636363636")
        self.assertIn(FASTEST, d["reasons"])
        self.assertNotIn(LOWEST, d["reasons"])
        self.assertEqual(d["extraServices"], ["Extra"])
        self.assertIn(LOWEST, a["reasons"])
        self.assertNotIn(FASTEST, a["reasons"])

    def test_same_pool_before_ranking_with_no_mutation(self):
        for data, ids in ((four() | dict(budget=None), [[1], [2], [3], [4]]), (coverage(), [[3, 4]]),
                          (four() | dict(budget=110000), [[1], [2]]),
                          (four() | dict(maxDurationMinutes=30), [[4]]),
                          (four() | dict(budget=0), [])):
            pools = []
            for body in (data, adaptive(data)):
                request = main.RecommendRequest.model_validate(body)
                before = request.model_copy(deep=True)
                pool = main.generate_plans(request)
                pools.append(pool)
                self.assertEqual([[s.id.int for s in plan.services] for plan in pool.candidates], ids)
                self.assertEqual(main.rank(request)["candidateCount"], len(ids))
                self.assertEqual(request, before)
            self.assertEqual(pools[0], pools[1])

    def test_v2_combo_uses_item_ids_and_catalog_totals(self):
        data = coverage() | dict(totalPrice=1, durationMinutes=1, candidateCount=10)
        result = self.recommend(adaptive(data) | dict(includeDiagnostics=True))
        self.assertEqual(result["candidateCount"], 1)
        self.assertEqual((result["baselinePrice"], result["baselineDurationMinutes"]), (200000, 90))
        option, = result["options"]
        self.assertEqual(option["features"], dict(price="1", duration="1", history="0.5"))
        self.assertEqual((option["totalPrice"], option["durationMinutes"], option["savings"]), (150000, 60, 50000))
        self.assertEqual(option["serviceIds"], [uid(3), uid(4)])
        self.assertEqual(option["extraServices"], ["Brush"])
        self.assertEqual(option["reasons"], self.recommend(data)["recommendations"][0]["reasons"])
        self.assertEqual(result["diagnostics"], dict(minPrice=150000, minDurationMinutes=60))

    def test_both_reject_duplicate_catalog_and_needs(self):
        data = four()
        for bad in (data | dict(catalog=data["catalog"] * 2), data | dict(serviceIds=[uid(1), uid(1)])):
            for body in (bad, adaptive(bad)):
                self.assertEqual(self.client.post("/recommend", json=body).status_code, 422)

    def test_zero_price_budget_and_no_candidates(self):
        data = four()
        data["catalog"][0]["price"] = 0
        for budget, count in ((0, 1), (None, 4)):
            req = data | dict(budget=budget, includeDiagnostics=True)
            v1, v2 = self.recommend(req), self.recommend(adaptive(req, CHEAP))
            self.assertEqual(v1["candidateCount"], count)
            self.assertEqual(v2["candidateCount"], count)
            for options in (v1["recommendations"], v2["options"]):
                for row in options:
                    self.assertEqual(Decimal(row["features"]["price"]), int(row["totalPrice"] == 0))
        for limits in (dict(budget=0), dict(maxDurationMinutes=15), dict(maxDurationMinutes=15, budget=0)):
            req = four() | limits | dict(includeDiagnostics=True)
            v1, v2 = self.recommend(req), self.recommend(adaptive(req))
            self.assertEqual(v2["message"], v1["message"])
            self.assertEqual(v1["recommendations"], [])
            self.assertEqual(v2["options"], [])
            for result in (v1, v2):
                self.assertEqual(result["candidateCount"], 0)
                self.assertEqual(result["diagnostics"], dict(minPrice=None, minDurationMinutes=None))

    def test_profiles_and_backend_revisions(self):
        request = four()
        request["catalog"] = [service(1, "A", 200000, 90), service(2, "B", 300000, 45, [1, 5]),
                              service(3, "C", 250000, 60, [1, 5]), service(5, "Extra", 1000, 15)]
        request["historyServiceIds"] = [uid(3), uid(3)]
        for weights, expected in ((CHEAP, "ACB"), (FAST, "BCA"), (FAMILIAR, "CAB")):
            self.assertEqual(names(self.recommend(adaptive(request, weights))["options"]), list(expected))

        pair = four()
        pair["catalog"] = [service(1, "A", 100000, 60), service(2, "B", 200000, 30, [1, 5]),
                           service(5, "Extra", 1000, 15)]
        r15 = profile("0.50470202829389625", "0.46098278302366225", "0.0343151886824415")
        r16 = profile("0.454231825464506625", "0.514884504721296025", "0.03088366981419735")
        for revision, weights, expected, score in ((10, CHEAP, "AB", 93.90), (15, r15, "AB", 84.11),
                                                   (16, r16, "BA", 84.52)):
            with self.subTest(revision=revision):
                rows = self.recommend(adaptive(pair, weights))["options"]
                self.assertEqual(names(rows), list(expected))
                self.assertEqual(rows[0]["score"], score)

    def test_minima_can_both_be_outside_top_three(self):
        req = four() | dict(includeDiagnostics=True, historyServiceIds=[uid(2), uid(3), uid(6)])
        req["catalog"].append(service(6, "E", 150000, 90, [1, 5]))
        result = self.recommend(adaptive(req, FAMILIAR))
        self.assertEqual(result["candidateCount"], 5)
        self.assertEqual(names(result["options"]), ["B", "C", "E"])
        self.assertEqual(result["diagnostics"], dict(minPrice=100000, minDurationMinutes=30))
        for row in result["options"]:
            self.assertNotIn(LOWEST, row["reasons"])
            self.assertNotIn(FASTEST, row["reasons"])

    def test_raw_score_then_stable_ties(self):
        data = four() | dict(includeDiagnostics=True, budget=120000, historyServiceIds=[uid(2)])
        rows = self.recommend(adaptive(data, profile("0", "0." + "9"*33, "1e-33")))["options"]
        self.assertEqual(names(rows), ["B", "A", "C"])
        self.assertEqual([r["score"] for r in rows], [100, 100, 100])
        self.assertEqual([r["rawScore"] for r in rows[:2]], ["1", "0." + "9"*33])
        for s in data["catalog"][:3]:
            s.update(price=100000)
        data["historyServiceIds"] = []
        data["catalog"].reverse()
        rows = self.recommend(adaptive(data))["options"]
        self.assertEqual(names(rows), ["A", "B", "C"])

    def test_score_not_sum_of_rounded_parts_and_tolerance(self):
        data = dict(serviceIds=[uid(1)], catalog=[service(1, "A", 100000, 60)], includeDiagnostics=True)
        row, = self.recommend(adaptive(data, profile("0.000075", "0.000075", "0.99985")))["options"]
        self.assertEqual(row["score"], 40.01)
        self.assertEqual(sum(row["scores"].values()), 40)
        row, = self.recommend(adaptive(data, profile("0.500000001", "0.5", "0")))["options"]
        self.assertEqual((row["rawScore"], row["score"]), ("1", 100))

    def test_ema_extreme_weights_survive_serialization(self):
        data = four() | dict(historyServiceIds=[uid(4)], includeDiagnostics=True)
        data["catalog"][0]["price"] = 0
        tiny = profile("0.9999999999999999999999999999999996",
                       "4.369678129306629024149936547911642E-47",
                       "2.913118752871086016099957698607766E-47")
        rows = self.recommend(adaptive(data, tiny))["options"]
        self.assertEqual(names(rows), ["A", "D", "B"])
        self.assertEqual(rows[1]["rawScore"], "7.282796882177715040249894246519408E-47")
        self.assertEqual(rows[1]["score"], 40)
