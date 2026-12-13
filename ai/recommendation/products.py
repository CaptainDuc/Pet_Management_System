"""Product eligibility and deterministic budget ranking, independent of service plans."""
import re
import unicodedata
from bisect import bisect_right
from decimal import Decimal
from itertools import combinations, product
from typing import Literal
from uuid import UUID

from pydantic import BaseModel, Field, model_validator


class Pet(BaseModel):
    species: Literal["DOG", "CAT"]
    weight: Decimal | None = None
    allergies: list[str] = Field(default_factory=list)


class Variant(BaseModel):
    variantId: UUID
    categoryId: UUID
    category: Literal["FOOD", "CLOTHING", "CARE"]
    species: Literal["DOG", "CAT", "BOTH"]
    label: str
    minWeightKg: Decimal | None = None
    maxWeightKg: Decimal | None = None
    allergenTags: list[str] = Field(default_factory=list)
    price: int = Field(gt=0)
    available: bool


class ProductRequest(BaseModel):
    pet: Pet
    budget: int = Field(gt=0, le=1_000_000_000)
    categoryIds: set[UUID] = Field(default_factory=set)
    bookingServiceIds: set[UUID] = Field(default_factory=set)
    serviceNames: dict[UUID, str] = Field(default_factory=dict)
    catalog: list[Variant]

    @model_validator(mode="after")
    def unique_variants(self):
        if len({v.variantId for v in self.catalog}) != len(self.catalog):
            raise ValueError("Duplicate variant IDs")
        return self


def normalized(value):
    text = unicodedata.normalize("NFD", value.casefold()).replace("đ", "d")
    return " ".join(re.findall(r"[a-z0-9]+", "".join(c for c in text if not unicodedata.combining(c))))


def conflicts(tags, allergies):
    # Match complete words, e.g. "gà" in "thịt gà", without matching "gạo".
    for tag in map(normalized, tags):
        for allergy in map(normalized, allergies):
            if tag and allergy and (f" {tag} " in f" {allergy} " or f" {allergy} " in f" {tag} "):
                return True
    return False


def eligible(v, req):
    if not v.available or v.price > req.budget or v.species not in ("BOTH", req.pet.species):
        return False
    if req.categoryIds and v.categoryId not in req.categoryIds:
        return False
    if v.category == "FOOD" and req.pet.allergies and not any(map(normalized, v.allergenTags)):
        return False
    if conflicts(v.allergenTags, req.pet.allergies):
        return False
    if v.category != "CLOTHING":
        return True
    weight = req.pet.weight
    return (weight is not None and weight > 0 and v.minWeightKg is not None
            and v.maxWeightKg is not None and v.minWeightKg <= weight <= v.maxWeightKg)


def money(amount):
    return f"{amount:,}".replace(",", ".") + " ₫"


def feasible_plans(groups, budget, prefer_coverage):
    """Enumerate only plans that can reach the top three or be the cheapest."""
    for size in range(len(groups), 0, -1):
        found = False
        for selected in combinations(groups, size):
            if sum(min(v.price for v in group) for group in selected) > budget:
                continue
            found = True
            if size == 1:
                yield from ((v,) for v in selected[0])
                continue
            # For fixed categories and species, the score increases with price.
            # Look up the three best affordable finishes and the cheapest one,
            # instead of multiplying each prefix by the largest group.
            last = max(range(size), key=lambda i: len(selected[i]))
            prefixes = selected[:last] + selected[last + 1:]
            buckets = {}
            for v in selected[last]:
                buckets.setdefault(v.species, []).append(v)
            for variants in buckets.values():
                variants.sort(key=lambda v: (v.price, v.variantId))
                prices = [v.price for v in variants]
                low = bisect_right(prices, prices[0]) - 1
                for prefix in product(*prefixes):
                    remaining = budget - sum(v.price for v in prefix)
                    end = bisect_right(prices, remaining)
                    if not end:
                        continue
                    start = max(0, end - 3)
                    if low < start:
                        yield prefix[:last] + (variants[low],) + prefix[last:]
                    for i in range(start, end):
                        yield prefix[:last] + (variants[i],) + prefix[last:]
        if found and prefer_coverage:
            break


def rank_products(req):
    available = [v for v in req.catalog if eligible(v, req)]
    foods = [v for v in available if v.category == "FOOD"]
    clothes = [v for v in available if v.category == "CLOTHING"]
    care = [v for v in available if v.category == "CARE"]
    grooming = any(re.search(r"\b(tam|tia|spa|grooming)\b", normalized(req.serviceNames.get(i, "")))
                   for i in req.bookingServiceIds)

    def candidates():
        groups = [group for group in (foods, clothes, care) if group]
        for plan in feasible_plans(groups, req.budget, len(req.categoryIds) > 1):
            cost = sum(v.price for v in plan)
            clothing = any(v.category == "CLOTHING" for v in plan)
            # Coverage, budget utilization, species specificity, pickup context.
            score = 18 * len(plan) + 26 * cost / req.budget
            score += 8 * sum(v.species == req.pet.species for v in plan) / len(plan)
            if grooming:
                score += 10 * clothing + 12 * any(v.category == "CARE" for v in plan)
            elif req.bookingServiceIds and not grooming and len(plan) == 1:
                score += 6
            yield score, cost, plan

    # Prefer covering every requested category, even if a single item uses more of the budget.
    # Use the unrounded score for ranking and round only for display.
    def key(candidate):
        score, cost, plan = candidate
        return score, -cost, tuple(v.variantId for v in plan)

    best = []
    cheapest = None
    for candidate in candidates():
        if cheapest is None or candidate[1] < cheapest[1] or (
                candidate[1] == cheapest[1] and key(candidate) > key(cheapest)):
            cheapest = candidate
        if len(best) < 3 or key(candidate) > key(best[-1]):
            best.append(candidate)
            best.sort(key=key, reverse=True)
            del best[3:]
    if len(best) == 3 and cheapest[1] < best[-1][1] and cheapest not in best:
        best[-1] = cheapest
    results = []
    for score, cost, plan in best:
        reasons = []
        for v in plan:
            if v.category == "CLOTHING":
                reasons.append(f"{v.label} dành cho bé từ {v.minWeightKg:g} đến {v.maxWeightKg:g} kg, "
                               f"vừa với cân nặng {req.pet.weight:g} kg.")
                if grooming:
                    reasons.append("Có thể thử áo tại quầy sau buổi chăm sóc lông.")
            elif v.category == "CARE":
                reasons.append("Dùng để chăm sóc bé tại nhà sau buổi tắm, tỉa." if grooming
                               else "Sản phẩm vệ sinh dành cho loài của bé.")
            else:
                species = "chó" if req.pet.species == "DOG" else "mèo"
                reasons.append(f"Đồ ăn phù hợp với {species} theo nhãn sản phẩm.")
                if req.pet.allergies:
                    reasons.append("Đã lọc theo nhãn dị ứng và các thành phần cần tránh. Hãy kiểm tra lại thành phần trên bao bì.")
        if req.bookingServiceIds and not grooming and len(plan) == 1:
            reasons.append("Một món gọn nhẹ để nhận cùng buổi hẹn.")
        if len(best) > 1 and cost == min(item[1] for item in best) and cost < best[0][1]:
            reasons.append("Đây là lựa chọn ít tốn nhất trong các gợi ý.")
        remaining = req.budget - cost
        reasons.append(f"Còn dư {money(remaining)} trong ngân sách." if remaining else "Vừa đủ ngân sách.")
        results.append(dict(variantIds=[str(v.variantId) for v in plan], totalPrice=cost, score=round(score, 2), reasons=reasons))
    message = "Các lựa chọn trong ngân sách " + money(req.budget) + "."
    if any(v.category == "FOOD" for _, _, plan in best for v in plan):
        message += " Hãy kiểm tra thành phần trên bao bì trước khi mua."
    if not results:
        message = "Chưa có món phù hợp. Hãy thử tăng ngân sách hoặc đổi danh mục."
    elif req.categoryIds and len(best[0][2]) < len(req.categoryIds):
        message += " Chưa có phương án đủ tất cả nhóm bạn chọn."
    clothing_requested = any(v.category == "CLOTHING" and
                             (not req.categoryIds or v.categoryId in req.categoryIds) for v in req.catalog)
    if clothing_requested and (not req.pet.weight or req.pet.weight < 0):
        message += " Cần cập nhật cân nặng để gợi ý quần áo."
    return dict(modelVersion="products-v1", recommendations=results, message=message)
