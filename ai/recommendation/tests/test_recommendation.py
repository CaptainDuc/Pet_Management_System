import math
import unittest
from decimal import Decimal
from unittest.mock import patch
from uuid import UUID

from fastapi import HTTPException
from fastapi.encoders import jsonable_encoder
from pydantic import ValidationError
import main


class RecommendationTest(unittest.TestCase):
    def setUp(self):
        self.bath = self.service(1, "Tắm", 150000, 45)
        self.nails = self.service(2, "Móng", 50000, 15)
        self.ears = self.service(3, "Tai", 30000, 15)
        self.combo = self.service(4, "Combo", 180000, 45, [1, 2])
        self.catalog = [self.bath, self.nails, self.ears, self.combo]

    @staticmethod
    def service(id, name, price, minutes, included=(), covered=()):
        return {"id": str(UUID(int=id)), "name": name, "price": price, "durationMinutes": minutes,
                "includedServiceIds": [str(UUID(int=i)) for i in included],
                "coveredServiceIds": [str(UUID(int=i)) for i in covered]}

    def run_model(self, needs=(1, 2), **kwargs):
        return main.rank(main.RecommendRequest.model_validate({
            "catalog": self.catalog, "serviceIds": [str(UUID(int=i)) for i in needs], **kwargs}))

    def test_combo_savings_real_prices_and_no_duplicate_charges(self):
        result = self.run_model()
        best = result["recommendations"][0]
        self.assertEqual(result["candidateCount"], 2)
        self.assertEqual(best["serviceIds"], [self.combo["id"]])
        self.assertEqual(best["totalPrice"], Decimal(180000))
        self.assertEqual(best["savings"], Decimal(20000))
        self.assertEqual(best["score"], 90)
        self.assertEqual(best["extraServices"], [])

    def test_conflicts_apply_before_minima_in_both_versions(self):
        fast = self.service(5, "Same service name", 100000, 30)
        other = self.service(6, "Same service name", 20000, 15)
        fast["conflictingServiceIds"] = [self.bath["id"]]
        self.catalog += [fast, other, self.service(7, "Invalid combo", 0, 15, [1, 5])]
        self.combo.update(price=0, durationMinutes=15)
        for config in [{}, {"modelVersion":"adaptive-v2", "weights":{"price":"0.5","duration":"0.3","history":"0.2"}}]:
            with self.assertRaises(ValidationError):
                self.run_model((1,5), **config)
            out = self.run_model((2,5), includeDiagnostics=True, **config)
            self.assertEqual(out["candidateCount"], 1)
            self.assertEqual(out["diagnostics"], {"minPrice":150000,"minDurationMinutes":
                             self.nails["durationMinutes"] + fast["durationMinutes"]})
            self.assertEqual(self.run_model((2,5), budget=149999, **config)["candidateCount"], 0)
            self.assertEqual(self.run_model((5,6), **config)["candidateCount"], 1)

    def test_empty_catalog_and_malformed_package(self):
        self.catalog += [self.service(9, "Nested", 1, 15, [1,4]), self.service(10, "Missing", 0, 15, [1,99])]
        self.assertEqual(self.run_model()["candidateCount"], 2)
        self.catalog.clear()
        with self.assertRaises(ValidationError):
            self.run_model()

    def test_budget_and_duration_are_hard_constraints(self):
        self.assertEqual(len(self.run_model(budget=180000)["recommendations"]), 1)
        self.assertEqual(self.run_model(budget=179999)["recommendations"], [])
        self.assertEqual(self.run_model(budget=0)["recommendations"], [])
        self.assertEqual(len(self.run_model(maxDurationMinutes=45)["recommendations"]), 1)
        self.assertEqual(self.run_model(maxDurationMinutes=30)["recommendations"], [])

    def test_empty_results_explain_achievable_limits(self):
        self.assertIn("180.000 ₫", self.run_model(budget=100000)["message"])
        self.assertIn("45 phút", self.run_model(maxDurationMinutes=30)["message"])
        both = self.run_model(budget=100000, maxDurationMinutes=30)
        self.assertEqual(both["recommendations"], [])
        self.assertIn("180.000 ₫ và 45 phút", both["message"])
        self.combo["durationMinutes"] = 90
        neither = self.run_model(budget=180000, maxDurationMinutes=60)
        self.assertIn("200.000 ₫", neither["message"])
        self.assertIn("90 phút", neither["message"])
        self.bath["durationMinutes"] = 210
        self.catalog = [self.bath, self.nails]
        self.assertIn("dài hơn 210 phút", self.run_model()["message"])

    def test_combines_combo_only_with_uncovered_needs(self):
        best = self.run_model(needs=(1, 2, 3))["recommendations"][0]
        self.assertEqual(set(best["serviceIds"]), {self.combo["id"], self.ears["id"]})
        self.assertEqual(best["totalPrice"], Decimal(210000))
        self.assertEqual(best["durationMinutes"], 60)

    def test_completed_history_changes_ranking_without_violating_budget(self):
        familiar = self.service(5, "Combo đã dùng", 180000, 45, [1, 2])
        self.catalog.append(familiar)
        best = self.run_model(historyServiceIds=[familiar["id"]])["recommendations"][0]
        self.assertEqual(best["serviceIds"], [familiar["id"]])
        self.assertEqual(best["scores"]["history"], 10)
        self.assertTrue(any("Bé từng sử dụng" in reason for reason in best["reasons"]))
        self.assertEqual(self.run_model(historyServiceIds=[familiar["id"]], budget=170000)["recommendations"], [])

    def test_missing_and_nested_combo_components_are_excluded(self):
        self.catalog += [self.service(6, "Thiếu thành phần", 1, 15, [1, 99]),
                         self.service(7, "Combo lồng", 1, 15, [1, 4])]
        self.assertEqual(self.run_model()["candidateCount"], 2)

    def test_expanded_coverage_comes_from_core_and_extras_are_explained(self):
        self.ears["coveredServiceIds"] = [self.nails["id"]]
        self.combo["includedServiceIds"] = [self.bath["id"], self.ears["id"]]
        self.combo["coveredServiceIds"] = [self.nails["id"]]
        best = self.run_model()["recommendations"][0]
        self.assertEqual(best["serviceIds"], [self.combo["id"]])
        self.assertEqual(best["extraServices"], [])
        extra = self.run_model(needs=(1,))["recommendations"]
        combo_option = next(o for o in extra if o["serviceIds"] == [self.combo["id"]])
        self.assertEqual(combo_option["extraServices"], [self.ears["name"]])

    def test_free_services_have_finite_scores_and_numeric_json_prices(self):
        self.bath["price"] = 0
        self.nails["price"] = 0
        best = self.run_model(budget=0)["recommendations"][0]
        self.assertTrue(math.isfinite(best["score"]))
        self.assertEqual(best["totalPrice"], 0)
        encoded = jsonable_encoder(best)
        self.assertIsInstance(encoded["totalPrice"], (int, float))

    def test_bad_inputs_are_rejected(self):
        for values in ({"serviceIds": []}, {"serviceIds": [self.bath["id"]] * 7},
                       {"serviceIds": [self.bath["id"]] * 2}, {"serviceIds": [self.combo["id"]]},
                       {"serviceIds": [str(UUID(int=99))]}, {"budget": -1}, {"budget": "NaN"},
                       {"maxDurationMinutes": 0}, {"maxDurationMinutes": 211}):
            with self.subTest(values=values), self.assertRaises(ValidationError):
                main.RecommendRequest.model_validate({"catalog": self.catalog, "serviceIds": [self.bath["id"]], **values})

    def test_input_order_does_not_change_ranking_and_scores_add_up(self):
        first = self.run_model()["recommendations"]
        self.catalog.reverse()
        second = self.run_model(needs=(2, 1))["recommendations"]
        self.assertEqual(first, second)
        for option in first:
            self.assertEqual(option["score"], main.rounded(sum(option["scores"].values())))

    def test_internal_auth_and_health_never_expose_the_key(self):
        with patch.object(main, "INTERNAL_KEY", "test-only-key"):
            main.require_internal_key("test-only-key")
            for bad in (None, "wrong", "không hợp lệ"):
                with self.assertRaises(HTTPException) as raised:
                    main.require_internal_key(bad)
                self.assertEqual(raised.exception.status_code, 401)
            self.assertNotIn("test-only-key", str(main.health()))
        with patch.object(main, "INTERNAL_KEY", ""):
            self.assertEqual(main.health()["status"], "degraded")
            with self.assertRaises(HTTPException) as raised:
                main.require_internal_key("")
            self.assertEqual(raised.exception.status_code, 503)


if __name__ == "__main__":
    unittest.main()
