"""Stateless, knowledge-based recommendations. Core supplies the live catalogue."""
from products import ProductRequest, rank_products
import hmac
import os
from decimal import Decimal, ROUND_HALF_UP
from typing import Annotated
from uuid import UUID

from fastapi import Depends, FastAPI, Header, HTTPException
from pydantic import BaseModel, Field, model_validator

MODEL_VERSION = "knowledge-based-v1"
INTERNAL_KEY = os.environ.get("INTERNAL_API_KEY", "")
app = FastAPI(title="PetCare AI Recommendation")


class CatalogService(BaseModel):
    id: UUID
    name: str = Field(min_length=1)
    price: Decimal = Field(ge=0, allow_inf_nan=False)
    durationMinutes: int = Field(ge=1, le=210)
    includedServiceIds: set[UUID] = Field(default_factory=set)
    coveredServiceIds: set[UUID] = Field(default_factory=set)


class RecommendRequest(BaseModel):
    serviceIds: list[UUID] = Field(min_length=1, max_length=6)
    catalog: list[CatalogService]
    historyServiceIds: set[UUID] = Field(default_factory=set)
    budget: Decimal | None = Field(default=None, ge=0, le=1_000_000_000, allow_inf_nan=False)
    maxDurationMinutes: int = Field(default=210, ge=15, le=210)

    @model_validator(mode="after")
    def valid_needs(self):
        catalog = {s.id: s for s in self.catalog}
        if len(catalog) != len(self.catalog) or len(set(self.serviceIds)) != len(self.serviceIds):
            raise ValueError("Duplicate service IDs")
        if any(id not in catalog or catalog[id].includedServiceIds for id in self.serviceIds):
            raise ValueError("Needs must be available standalone services")
        return self


def require_internal_key(x_internal_key: Annotated[str | None, Header()] = None):
    if not INTERNAL_KEY:
        raise HTTPException(status_code=503, detail="Internal authentication is not configured")
    if not hmac.compare_digest((x_internal_key or "").encode(), INTERNAL_KEY.encode()):
        raise HTTPException(status_code=401, detail="Internal authentication required")


@app.get("/")
def root():
    return {"service": "PetCare AI Recommendation", "modelVersion": MODEL_VERSION}


@app.get("/health")
def health():
    return {"status": "ok" if INTERNAL_KEY else "degraded", "modelVersion": MODEL_VERSION}


def price(plan):
    return sum((s.price for s in plan), Decimal(0))


def duration(plan):
    return sum(s.durationMinutes for s in plan)


def rounded(value):
    return float(Decimal(str(value)).quantize(Decimal("0.01"), rounding=ROUND_HALF_UP))


def money(value):
    whole, fraction = f"{value:,.2f}".split(".")
    return whole.replace(",", ".") + ("," + fraction.rstrip("0") if int(fraction) else "") + " ₫"


def item(service):
    return {"id": str(service.id), "name": service.name, "price": service.price,
            "durationMinutes": service.durationMinutes}


def explain_limits(plans, budget, minutes):
    # A hint must satisfy the other constraint. Never add an over-budget plan to the results.
    within_time = [p for p in plans if duration(p) <= minutes]
    within_budget = [p for p in plans if budget is None or price(p) <= budget]
    hints = []
    if within_time:
        cheapest = min(map(price, within_time))
        hints.append(f"Để đáp ứng đủ nhu cầu trong {minutes} phút, bạn cần tăng ngân sách lên ít nhất {money(cheapest)}.")
    if within_budget:
        fastest = min(map(duration, within_budget))
        if fastest <= 210:
            hints.append(f"Giữ nguyên ngân sách, bạn cần ít nhất {fastest} phút.")
    if not hints:
        bookable = [p for p in plans if duration(p) <= 210]
        if not bookable:
            return "Các phương án đều dài hơn 210 phút. Hãy bớt nhu cầu hoặc chia thành hai lịch hẹn."
        alternative = min(bookable, key=lambda p: (price(p), duration(p)))
        hints.append(f"Phương án ít tốn nhất cần {money(price(alternative))} và {duration(alternative)} phút.")
    return " ".join(hints) + " Bạn có thể điều chỉnh giới hạn hoặc bớt nhu cầu."


def rank(payload: RecommendRequest):
    catalog = {s.id: s for s in payload.catalog}
    requested = [catalog[id] for id in payload.serviceIds]
    wanted = set(payload.serviceIds)
    baseline, baseline_minutes = price(requested), duration(requested)
    plans = {}

    def add(plan):
        ordered = sorted(plan, key=lambda s: str(s.id))
        plans[tuple(str(s.id) for s in ordered)] = ordered

    add(requested)
    # ponytail: one combo plus uncovered singles; enumerate multiple combos only if needed.
    for combo in payload.catalog:
        included = combo.includedServiceIds
        if not included or any(id not in catalog or catalog[id].includedServiceIds for id in included):
            continue
        covered = included | combo.coveredServiceIds
        if not covered & wanted:
            continue
        add([combo] + [s for s in requested if s.id not in covered])

    candidates = [plan for plan in plans.values()
                  if duration(plan) <= payload.maxDurationMinutes
                  and (payload.budget is None or price(plan) <= payload.budget)]
    response = {"modelVersion": MODEL_VERSION, "baselinePrice": baseline,
                "baselineDurationMinutes": baseline_minutes, "candidateCount": len(candidates),
                "recommendations": []}
    if not candidates:
        response["message"] = explain_limits(plans.values(), payload.budget, payload.maxDurationMinutes)
        return response

    min_price = min(price(plan) for plan in candidates)
    min_minutes = min(duration(plan) for plan in candidates)
    options = []
    for plan in candidates:
        total, minutes = price(plan), duration(plan)
        familiar = [s for s in plan if s.id in payload.historyServiceIds]
        scores = {"needs": 40.0,
                  "price": rounded(35 * min_price / total) if total else 35.0,
                  "duration": rounded(15 * Decimal(min_minutes) / minutes),
                  "history": rounded(10 * Decimal(len(familiar)) / len(plan))}
        reasons = [f"Đáp ứng đủ {len(requested)} nhu cầu đã chọn."]
        savings = max(baseline - total, Decimal(0))
        if savings:
            reasons.append(f"Tiết kiệm {money(savings)} so với đặt riêng các nhu cầu đã chọn.")
        if total == min_price:
            reasons.append("Giá thấp nhất trong các phương án đang so sánh.")
        if minutes == min_minutes:
            reasons.append("Thời lượng ngắn nhất trong các phương án đang so sánh.")
        if familiar:
            reasons.append("Bé từng sử dụng: " + ", ".join(s.name for s in familiar) + ".")
        extras = sorted({catalog[id].name for s in plan for id in s.includedServiceIds
                         if not ({id} | catalog[id].coveredServiceIds) & wanted})
        options.append({"serviceIds": [str(s.id) for s in plan], "items": [item(s) for s in plan],
                        "totalPrice": total, "durationMinutes": minutes, "savings": savings,
                        "score": rounded(sum(scores.values())), "scores": scores,
                        "reasons": reasons, "extraServices": extras})
    options.sort(key=lambda o: (-o["score"], o["totalPrice"], o["durationMinutes"], o["serviceIds"]))
    response["recommendations"] = options[:3]
    response["message"] = "Gợi ý đáp ứng đủ nhu cầu đã chọn. Giá niêm yết chưa trừ ưu đãi; " \
                          "giờ trống được kiểm tra khi đặt lịch."
    return response


@app.post("/recommend", dependencies=[Depends(require_internal_key)])
def recommend(payload: RecommendRequest):
    return rank(payload)


@app.post("/recommend-products", dependencies=[Depends(require_internal_key)])
def recommend_products(payload: ProductRequest):
    return rank_products(payload)
