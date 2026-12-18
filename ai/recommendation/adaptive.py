"""Pure ranking of all eligible service plans, before any top-three cut."""
from collections.abc import Iterable, Mapping
from dataclasses import dataclass, field, replace
from decimal import Context, Decimal, ROUND_HALF_EVEN, ROUND_HALF_UP, localcontext
from types import MappingProxyType
from uuid import UUID

_MATH = Context(prec=34, rounding=ROUND_HALF_EVEN)
_CENT = Decimal("0.01")
_ONE = Decimal(1)
_TOLERANCE = Decimal("1e-9")


def _decimal(value, name: str) -> Decimal:
    if type(value) is int:
        return Decimal(value)
    if not isinstance(value, Decimal) or not value.is_finite():
        raise ValueError(f"Expected finite Decimal or int for {name}")
    return value


@dataclass(frozen=True)
class Candidate:
    service_ids: tuple[UUID, ...]
    total_price: Decimal
    duration_minutes: int
    # Keep the original plan for items, combos, coverage and explanations.
    source: object = field(default=None, repr=False)

    def __post_init__(self):
        ids = self.service_ids
        if not isinstance(ids, (list, tuple)) or not 1 <= len(ids) <= 6:
            raise ValueError("Expected 1 to 6 service IDs")
        if not all(isinstance(i, UUID) for i in ids) or len(set(ids)) != len(ids):
            raise ValueError("Expected distinct service UUIDs")
        if type(self.duration_minutes) is not int or not 1 <= self.duration_minutes <= 210:
            raise ValueError("Invalid durationMinutes")
        price = _decimal(self.total_price, "totalPrice")
        with localcontext(_MATH):
            if not 0 <= price <= Decimal("9999999999999.99") or price != price.quantize(_CENT):
                raise ValueError("Invalid totalPrice")
        object.__setattr__(self, "service_ids", tuple(ids))
        object.__setattr__(self, "total_price", price)


@dataclass(frozen=True)
class RankedCandidate:
    candidate: Candidate
    feature_price: Decimal
    feature_duration: Decimal
    feature_history: Decimal
    raw_score: Decimal
    unrounded_score: Decimal
    unrounded_components: Mapping[str, Decimal]
    score: Decimal
    component_scores: Mapping[str, Decimal]
    rank: int = 0


@dataclass(frozen=True)
class Ranking:
    min_price: Decimal | None
    min_duration: int | None
    ranked: tuple[RankedCandidate, ...]

    @property
    def candidate_count(self) -> int:
        return len(self.ranked)

    @property
    def top_three(self) -> tuple[RankedCandidate, ...]:
        return self.ranked[:3]


def _weights(weights):
    if not isinstance(weights, Mapping):
        raise ValueError("Missing weights")
    values = tuple(_decimal(weights.get(k), k) for k in ("wPrice", "wDuration", "wHistory"))
    if any(not 0 <= w <= 1 or w.is_subnormal() for w in values):
        raise ValueError("Weight outside supported range")
    # Match BigDecimal's exact sum even just beyond the tolerance boundary.
    with localcontext() as check:
        scale = max((-w.as_tuple().exponent for w in values if w), default=0)
        check.prec = max(check.prec, scale + 1)
        if abs(sum(values) - _ONE) > _TOLERANCE:
            raise ValueError("Weights must sum to one")
    return values


def _display(value: Decimal) -> Decimal:
    return value.quantize(_CENT, rounding=ROUND_HALF_UP)


def _score(candidate, weights, history, min_price, min_duration):
    ids = candidate.service_ids
    p = min_price / candidate.total_price if candidate.total_price else _ONE
    t = Decimal(min_duration) / candidate.duration_minutes
    h = Decimal(len(history.intersection(ids))) / len(ids)
    wp, wt, wh = weights
    price, duration, familiar = wp * p, wt * t, wh * h
    # A validated sum can exceed one by 1e-9. Saturate only the final dot product.
    raw = min(_ONE, price + duration + familiar)
    score = 40 + 60 * raw
    parts = dict(needs=Decimal(40), price=60 * price, duration=60 * duration, history=60 * familiar)
    shown = {key: _display(value) for key, value in parts.items()}
    return RankedCandidate(candidate, p, t, h, raw, score, MappingProxyType(parts),
                           _display(score), MappingProxyType(shown))


def rank_adaptive(candidates: Iterable[Candidate], weights: Mapping[str, Decimal | int],
                  history_service_ids: Iterable[UUID] = ()) -> Ranking:
    """Rank every plan once. The caller owns eligibility and the original items."""
    with localcontext(_MATH):
        validated = _weights(weights)
        history = frozenset(history_service_ids)
        if not all(isinstance(i, UUID) for i in history):
            raise ValueError("Expected history UUIDs")
        plans = tuple(candidates)
        if not plans:
            return Ranking(None, None, ())
        if not all(isinstance(c, Candidate) for c in plans):
            raise ValueError("Expected candidates")
        if len({frozenset(c.service_ids) for c in plans}) != len(plans):
            raise ValueError("Duplicate service set")

        min_price = min(c.total_price for c in plans)
        min_duration = min(c.duration_minutes for c in plans)
        rows = [_score(c, validated, history, min_price, min_duration) for c in plans]

        def order(row):
            c = row.candidate
            return -row.raw_score, c.total_price, c.duration_minutes, tuple(sorted(c.service_ids))

        rows.sort(key=order)
        ranked = tuple(replace(row, rank=i) for i, row in enumerate(rows, 1))
        return Ranking(min_price, min_duration, ranked)
