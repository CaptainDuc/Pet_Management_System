"""Stateless service recommendations. Core supplies the live catalogue."""
import hmac
import json
import os
from dataclasses import dataclass
from decimal import Context, Decimal, InvalidOperation, ROUND_HALF_EVEN, ROUND_HALF_UP, localcontext
from typing import Annotated, Literal
from uuid import UUID

from fastapi import APIRouter, Depends, FastAPI, Header, HTTPException, Request
from fastapi.exceptions import RequestValidationError
from fastapi.routing import APIRoute
from pydantic import BaseModel, ConfigDict, Field, StrictBool, model_validator

from adaptive import Candidate, rank_adaptive
from products import ProductRequest, rank_products

MODEL_VERSION = "knowledge-based-v1"
ADAPTIVE_VERSION = "adaptive-v2"
MAX_MONEY = Decimal("9999999999999.99")
DECIMAL128 = Context(prec=34, rounding=ROUND_HALF_EVEN)
INTERNAL_KEY = os.environ.get("INTERNAL_API_KEY", "")
app = FastAPI(title="PetCare AI Recommendation")


# Bound scale before the adaptive calculator checks the exact sum.
WeightString = Annotated[str, Field(
    strict=True, max_length=128,
    pattern=r"^[+-]?(?:[0-9]+(?:\.[0-9]+)?|\.[0-9]+)(?:[Ee][+-]?[0-9]{1,3})?$",
)]


class Weights(BaseModel):
    model_config = ConfigDict(extra="forbid")
    price: WeightString
    duration: WeightString
    history: WeightString

    def internal(self) -> dict[str, Decimal]:
        return {"wPrice": Decimal(self.price), "wDuration": Decimal(self.duration),
                "wHistory": Decimal(self.history)}


class CatalogService(BaseModel):
    id: UUID
    name: str = Field(min_length=1)
    price: Decimal = Field(ge=0, allow_inf_nan=False)
    durationMinutes: int = Field(ge=1, le=210)
    includedServiceIds: set[UUID] = Field(default_factory=set)
    coveredServiceIds: set[UUID] = Field(default_factory=set)
    conflictingServiceIds: set[UUID] = Field(default_factory=set)


def conflicting_work(plan, catalog):
    """Use the authoritative exclusions supplied by Core, never aliases as work."""
    work, excluded = set(), set()
    for item in plan:
        steps = item.includedServiceIds or {item.id}
        if work.intersection(steps):
            return True
        work.update(steps)
        excluded.update(item.conflictingServiceIds)
        for step in steps:
            if step not in catalog or catalog[step].includedServiceIds:
                return True
            excluded.update(catalog[step].conflictingServiceIds)
    return not work.isdisjoint(excluded)


class RecommendRequest(BaseModel):
    serviceIds: list[UUID] = Field(min_length=1, max_length=6)
    catalog: list[CatalogService]
    historyServiceIds: set[UUID] = Field(default_factory=set)
    budget: Decimal | None = Field(default=None, ge=0, le=1_000_000_000, allow_inf_nan=False)
    maxDurationMinutes: int = Field(default=210, ge=15, le=210)

    modelVersion: Literal["knowledge-based-v1", "adaptive-v2"] = MODEL_VERSION
    includeDiagnostics: StrictBool = False
    weights: Weights | None = None

    @model_validator(mode="before")
    @classmethod
    def check_v2_minutes(cls, data):
        # Pydantic's legacy int coercion also accepts True as one minute.
        if isinstance(data, dict) and data.get("modelVersion") == ADAPTIVE_VERSION:
            catalog = data.get("catalog")
            if isinstance(catalog, list):
                for service in catalog:
                    if isinstance(service, dict) and type(service.get("durationMinutes")) is not int:
                        raise ValueError("Expected integer durationMinutes")
            if type(data.get("maxDurationMinutes", 210)) is not int:
                raise ValueError("Expected integer maxDurationMinutes")
        return data

    @model_validator(mode="after")
    def validate_model(self):
        if self.modelVersion == MODEL_VERSION:
            if "weights" in self.model_fields_set:
                raise ValueError("V1 does not accept weights")
        else:
            if self.weights is None:
                raise ValueError("V2 requires weights")
            with localcontext(DECIMAL128):
                amounts = [s.price for s in self.catalog]
                if self.budget is not None:
                    amounts.append(self.budget)
                if any(x > MAX_MONEY or x != x.quantize(Decimal("0.01")) for x in amounts):
                    raise ValueError("Invalid money amount")
        return self

    @model_validator(mode="after")
    def valid_needs(self):
        catalog = {s.id: s for s in self.catalog}
        if len(catalog) != len(self.catalog) or len(set(self.serviceIds)) != len(self.serviceIds):
            raise ValueError("Duplicate service IDs")
        if any(id not in catalog or catalog[id].includedServiceIds for id in self.serviceIds):
            raise ValueError("Needs must be available standalone services")
        if conflicting_work([catalog[i] for i in self.serviceIds], catalog):
            raise ValueError("Các dịch vụ đã chọn trùng công việc. Vui lòng chỉ chọn một dịch vụ trong mỗi nhóm trùng.")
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


@dataclass(frozen=True)
class Plan:
    services: list[CatalogService]
    total: Decimal
    minutes: int
    familiar: list[CatalogService]


@dataclass(frozen=True)
class PlanPool:
    catalog: dict[UUID, CatalogService]
    wanted: set[UUID]
    baseline: Decimal
    baseline_minutes: int
    plans: list[list[CatalogService]]
    candidates: list[Plan]


def generate_plans(payload: RecommendRequest) -> PlanPool:
    catalog = {s.id: s for s in payload.catalog}
    requested = [catalog[id] for id in payload.serviceIds]
    wanted = set(payload.serviceIds)
    baseline, baseline_minutes = price(requested), duration(requested)
    plans = {}

    def add(plan):
        if conflicting_work(plan, catalog):
            return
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

    candidates = []
    for services in plans.values():
        minutes = duration(services)
        if minutes > payload.maxDurationMinutes:
            continue
        total = price(services)
        if payload.budget is not None and total > payload.budget:
            continue
        familiar = [s for s in services if s.id in payload.historyServiceIds]
        candidates.append(Plan(services, total, minutes, familiar))
    return PlanPool(catalog, wanted, baseline, baseline_minutes, list(plans.values()), candidates)


def option(pool: PlanPool, plan: Plan, min_price, min_minutes, score, scores):
    reasons = [f"Đáp ứng đủ {len(pool.wanted)} nhu cầu đã chọn."]
    savings = max(pool.baseline - plan.total, Decimal(0))
    if savings:
        reasons.append(f"Tiết kiệm {money(savings)} so với đặt riêng các nhu cầu đã chọn.")
    if plan.total == min_price:
        reasons.append("Giá thấp nhất trong các phương án đang so sánh.")
    if plan.minutes == min_minutes:
        reasons.append("Thời lượng ngắn nhất trong các phương án đang so sánh.")
    if plan.familiar:
        reasons.append("Bé từng sử dụng: " + ", ".join(s.name for s in plan.familiar) + ".")
    extras = sorted({pool.catalog[id].name for s in plan.services for id in s.includedServiceIds
                     if not ({id} | pool.catalog[id].coveredServiceIds) & pool.wanted})
    return {"serviceIds": [str(s.id) for s in plan.services], "items": [item(s) for s in plan.services],
            "totalPrice": plan.total, "durationMinutes": plan.minutes, "savings": savings,
            "score": score, "scores": scores, "reasons": reasons, "extraServices": extras}


def diagnostics(p, t, h, raw):
    return {"rawScore": str(raw), "features": {"price": str(p), "duration": str(t), "history": str(h)}}


def v1_diagnostics(plan, min_price, min_minutes):
    # Mirror Java Weights.defaults() for tracking only. Legacy ranking uses rounded components.
    with localcontext(DECIMAL128):
        p = min_price / plan.total if plan.total else Decimal(1)
        t = Decimal(min_minutes) / plan.minutes
        h = Decimal(len(plan.familiar)) / len(plan.services)
        raw = Decimal(35) / 60 * p + Decimal(15) / 60 * t + Decimal(10) / 60 * h
        return diagnostics(p, t, h, raw)


def rank_v1(pool: PlanPool, include_diagnostics: bool):
    min_price = min((plan.total for plan in pool.candidates), default=None)
    min_minutes = min((plan.minutes for plan in pool.candidates), default=None)
    options = []
    for plan in pool.candidates:
        scores = {"needs": 40.0,
                  "price": rounded(35 * min_price / plan.total) if plan.total else 35.0,
                  "duration": rounded(15 * Decimal(min_minutes) / plan.minutes),
                  "history": rounded(10 * Decimal(len(plan.familiar)) / len(plan.services))}
        result = option(pool, plan, min_price, min_minutes, rounded(sum(scores.values())), scores)
        if include_diagnostics:
            result.update(v1_diagnostics(plan, min_price, min_minutes))
        options.append(result)
    options.sort(key=lambda o: (-o["score"], o["totalPrice"], o["durationMinutes"], o["serviceIds"]))
    return options[:3], min_price, min_minutes


def rank_v2(pool: PlanPool, payload: RecommendRequest):
    if pool.baseline > MAX_MONEY:
        raise HTTPException(422, "Baseline price exceeds tracking limit")
    try:
        candidates = [Candidate(tuple(s.id for s in plan.services), plan.total, plan.minutes, source=plan)
                      for plan in pool.candidates]
        ranking = rank_adaptive(candidates, payload.weights.internal(), payload.historyServiceIds)
    except ValueError as exc:
        raise HTTPException(422, str(exc)) from exc

    options = []
    for row in ranking.top_three:
        result = option(pool, row.candidate.source, ranking.min_price, ranking.min_duration,
                        row.score, dict(row.component_scores))
        if payload.includeDiagnostics:
            result.update(diagnostics(row.feature_price, row.feature_duration, row.feature_history, row.raw_score))
        options.append(result)
    return options, ranking.min_price, ranking.min_duration


def rank(payload: RecommendRequest):
    # Totals and hard limits must use the same precision as the V2 ranking.
    with localcontext(DECIMAL128 if payload.modelVersion == ADAPTIVE_VERSION else None):
        pool = generate_plans(payload)
        if payload.modelVersion == ADAPTIVE_VERSION:
            key = "options"
            options, min_price, min_minutes = rank_v2(pool, payload)
        else:
            key = "recommendations"
            options, min_price, min_minutes = rank_v1(pool, payload.includeDiagnostics)

        response = {"modelVersion": payload.modelVersion, "baselinePrice": pool.baseline,
                    "baselineDurationMinutes": pool.baseline_minutes, "candidateCount": len(pool.candidates),
                    key: options}
        if payload.includeDiagnostics:
            response["diagnostics"] = {"minPrice": min_price, "minDurationMinutes": min_minutes}
        if not pool.candidates:
            response["message"] = explain_limits(pool.plans, payload.budget, payload.maxDurationMinutes)
        else:
            response["message"] = ("Gợi ý đáp ứng đủ nhu cầu đã chọn. Giá niêm yết chưa trừ ưu đãi; "
                                   "giờ trống được kiểm tra khi đặt lịch.")
        return response


class RecommendationBody(Request):
    async def json(self):
        data = await super().json()
        if isinstance(data, dict) and data.get("modelVersion") == ADAPTIVE_VERSION:
            # Validate fractional prices from the original tokens, even beyond float precision.
            try:
                return json.loads(await self.body(), parse_float=Decimal)
            except InvalidOperation:
                raise HTTPException(422, "Invalid decimal amount") from None
        return data


class RecommendationRoute(APIRoute):
    def get_route_handler(self):
        handle = super().get_route_handler()

        async def receive(request):
            try:
                return await handle(RecommendationBody(request.scope, request.receive))
            except RequestValidationError as exc:
                # Never echo weights, the catalogue or non-finite JSON inputs in new validation errors.
                if isinstance(exc.body, dict) and {"weights", "modelVersion", "includeDiagnostics"} & exc.body.keys():
                    errors = [{"loc": e["loc"], "type": e["type"], "msg": e["msg"]} for e in exc.errors()]
                    raise HTTPException(422, errors) from None
                raise

        return receive


services = APIRouter(route_class=RecommendationRoute)


@services.post("/recommend", dependencies=[Depends(require_internal_key)])
def recommend(payload: RecommendRequest):
    return rank(payload)


app.include_router(services)


@app.post("/recommend-products", dependencies=[Depends(require_internal_key)])
def recommend_products(payload: ProductRequest):
    return rank_products(payload)
