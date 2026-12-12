import unittest
from uuid import UUID
from products import ProductRequest, rank_products


def variant(i, price, category="FOOD", **fields):
    return dict(variantId=UUID(int=i), categoryId=UUID(int=10 if category == "FOOD" else 11),
                label="M", category=category, species="BOTH", price=price, available=True) | fields


class ProductTests(unittest.TestCase):
    def setUp(self):
        self.payload = dict(pet=dict(species="CAT", weight=4, allergies=["thịt GÀ", "bò"]),
                            budget=140000, catalog=[
                                variant(1, 49000), variant(2, 90000, "CLOTHING", minWeightKg=4, maxWeightKg=6),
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

    def test_care_needs_no_size_and_filters_unavailable(self):
        self.payload["catalog"] = [variant(1, 80000, "CARE"), variant(2, 60000, "CARE", available=False)]
        plans = self.rank(pet=dict(species="DOG"))
        self.assertEqual([80000], [p["totalPrice"] for p in plans])

    def test_context_breaks_tie(self):
        self.payload["catalog"] = [variant(1,90000,species="CAT"),self.payload["catalog"][1]]
        self.assertEqual(str(UUID(int=1)), self.rank()[0]["variantIds"][0])
        plans = self.rank(bookingServiceIds=[UUID(int=99)],serviceNames={UUID(int=99): "Tắm và sấy"})
        self.assertEqual(str(UUID(int=2)), plans[0]["variantIds"][0])
