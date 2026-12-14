import unittest
from itertools import combinations, product
from random import Random
from unittest.mock import patch
from uuid import UUID
from products import ProductRequest, rank_products


def variant(i, price, category="FOOD", **fields):
    return dict(variantId=UUID(int=i), categoryId=UUID(int=10 if category == "FOOD" else 11),
                label="M", category=category, species="BOTH", price=price, available=True) | fields


class ProductTests(unittest.TestCase):
    def setUp(self):
        self.payload = dict(pet=dict(species="CAT", weight=4, allergies=["thịt GÀ", "bò"]),
                            budget=140000, catalog=[
                                variant(1, 49000, allergenTags=["vịt"]), variant(2, 90000, "CLOTHING", minWeightKg=4, maxWeightKg=6),
                                variant(3, 49000, allergenTags=["ga"]), variant(4, 10000, available=False),
                                variant(5, 49000, species="DOG"), variant(6, 50000, allergenTags=["thịt bò"]),
                                variant(7, 50000, "CLOTHING", minWeightKg=1, maxWeightKg=3),
                                variant(8, 140001), variant(9, 70000, "CLOTHING")])

    def rank(self, **params):
        return rank_products(ProductRequest(**(self.payload | params)))["recommendations"]

    def test_hard_filters_and_combos(self):
        plans = self.rank()
        self.assertEqual([139000, 90000, 49000], [r["totalPrice"] for r in plans])
        self.assertIn("1.000 ₫", plans[0]["reasons"][-1])
        self.assertFalse(self.rank(budget=48999))
        self.assertEqual(2, len(self.rank(budget=138999)))

    def test_category_and_missing_weight(self):
        self.assertEqual(1, len(self.rank(categoryIds=[UUID(int=10)])))
        self.payload["pet"]["weight"] = None
        self.assertEqual([49000], [p["totalPrice"] for p in self.rank()])

    def test_food_only_requests_never_ask_for_clothing_measurements(self):
        self.payload["pet"]["weight"] = None
        result = rank_products(ProductRequest(**self.payload, categoryIds=[UUID(int=10)]))
        self.assertNotIn("cân nặng", result["message"])
        self.assertNotIn("thịt GÀ", str(result["recommendations"]))

    def test_food_with_missing_or_ambiguous_labels_is_excluded_for_an_allergy_profile(self):
        foods = [variant(1, 20000), variant(2, 10000, allergenTags=["  "]),
                 variant(3, 9000, allergenTags=["gạo"]), variant(4, 5000, allergenTags=["GÀ"])]
        self.assertEqual([9000], [o["totalPrice"] for o in self.rank(catalog=foods)])
        self.assertTrue(self.rank(catalog=foods[:1], pet=dict(species="CAT")))

    def test_complete_bundles_beat_expensive_single_items_including_the_cheapest_option(self):
        catalog = [variant(1, 1000), variant(2, 2000), variant(3, 3000), variant(4, 4000),
                   variant(5, 140000), variant(6, 3000, "CARE")]
        params = dict(categoryIds=[UUID(int=10), UUID(int=11)], pet=dict(species="CAT"))
        plans = self.rank(catalog=catalog, **params)
        self.assertEqual([7000, 6000, 4000], [o["totalPrice"] for o in plans])
        self.assertTrue(all(len(o["variantIds"]) == 2 for o in plans))
        self.assertEqual(plans, self.rank(catalog=list(reversed(catalog)), **params))
        partial = rank_products(ProductRequest(catalog=catalog, budget=3000, **params))
        self.assertIn("Chưa có phương án đủ", partial["message"])

    def test_care_needs_no_size_and_filters_unavailable(self):
        self.payload["catalog"] = [variant(1, 80000, "CARE"), variant(2, 60000, "CARE", available=False)]
        plans = self.rank(pet=dict(species="DOG"))
        self.assertEqual([80000], [p["totalPrice"] for p in plans])
        self.assertNotIn("bao bì", rank_products(ProductRequest(**self.payload))["message"])

    def test_optimized_plans_match_exhaustive_search(self):
        def exhaustive(groups, budget, prefer_coverage):
            for n in range(len(groups), 0, -1):
                plans = [plan for subset in combinations(groups, n) for plan in product(*subset)
                         if sum(v.price for v in plan) <= budget]
                yield from plans
                if plans and prefer_coverage:
                    break

        rng = Random(42)
        ids = [UUID(int=10+i) for i in range(3)]
        for _ in range(35):
            catalog = [variant(100*i+j, rng.randint(1, 12)*1000, category, categoryId=ids[i],
                               minWeightKg=2, maxWeightKg=5, species=rng.choice(["BOTH", "CAT"]))
                       for i, category in enumerate(["FOOD", "CLOTHING", "CARE"])
                       for j in range(rng.randint(0, 10))]
            params = dict(pet=dict(species="CAT", weight=4), budget=rng.choice([4000, 22000, 1_000_000_000]),
                          categoryIds=rng.choice([ids, []]), catalog=catalog)
            with patch("products.feasible_plans", exhaustive):
                expected = self.rank(**params)
            self.assertEqual(expected, self.rank(**params))

    def test_context_breaks_tie(self):
        self.payload["catalog"] = [variant(1,90000,species="CAT",allergenTags=["vịt"]),self.payload["catalog"][1]]
        self.assertEqual(str(UUID(int=1)), self.rank()[0]["variantIds"][0])
        plans = self.rank(bookingServiceIds=[UUID(int=99)],serviceNames={UUID(int=99): "Tắm và sấy"})
        self.assertEqual(str(UUID(int=2)), plans[0]["variantIds"][0])
