"""Phase 0 Falsification Smoke Test: Deterministic Stage 1 Vetoes & Stage 2 Scoring.

Implements the Local-First Wardrobe Intelligence Engine's deterministic rules
from Section 4 & Section 5 of the Engineering Design Notebook without ML or LLMs.
"""

from __future__ import annotations

from dataclasses import dataclass, field
from itertools import combinations, product
from typing import Iterable

# Section 5.3: 20-Color Fashion Vocabulary
CORE_NEUTRALS = frozenset({
    "WHITE",
    "OFF_WHITE_CREAM",
    "LIGHT_GRAY",
    "CHARCOAL",
    "BLACK",
    "BEIGE_KHAKI",
    "BROWN_TAN",
    "NAVY",
})

DENIM_NEUTRALS = frozenset({
    "LIGHT_DENIM",
    "MID_DENIM",
    "DARK_DENIM",
})

MUTED_ACCENTS = frozenset({
    "OLIVE",
    "FOREST_GREEN",
    "MAROON_BURGUNDY",
    "RUST_TERRACOTTA",
    "PASTEL_BLUE",
    "DUSTY_PINK_LAVENDER",
})

STATEMENT_ACCENTS = frozenset({
    "BRIGHT_RED_ORANGE",
    "BRIGHT_YELLOW_MUSTARD",
    "BRIGHT_BLUE_GREEN",
})

ALL_COLORS = CORE_NEUTRALS | DENIM_NEUTRALS | MUTED_ACCENTS | STATEMENT_ACCENTS
NEUTRAL_COLORS = CORE_NEUTRALS | DENIM_NEUTRALS
BROAD_NEUTRAL_FOOTWEAR = frozenset({"WHITE", "OFF_WHITE_CREAM", "BLACK", "CHARCOAL", "LIGHT_GRAY"})

LIGHTNESS_RANK = {"DARK": 0, "MID": 1, "LIGHT": 2}
WARMTH_RANK = {"LIGHT": 0, "MID": 1, "HEAVY": 2}
STRUCTURED_FORMAL_FABRICS = frozenset({"WOOL", "LEATHER_DRESS", "OXFORD_POPLIN"})

# Curated asymmetric-safe pairwise defaults + notable styling rules in [-1.0, +1.0].
# Unlisted pairs fall back by color group (neutral+neutral, neutral+accent, accent+accent).
_EXPLICIT_COLOR_PAIRS: dict[frozenset[str], float] = {
    frozenset({"NAVY", "BEIGE_KHAKI"}): 1.0,
    frozenset({"NAVY", "WHITE"}): 1.0,
    frozenset({"NAVY", "OFF_WHITE_CREAM"}): 0.95,
    frozenset({"NAVY", "LIGHT_GRAY"}): 0.85,
    frozenset({"NAVY", "BROWN_TAN"}): 0.85,
    frozenset({"NAVY", "OLIVE"}): 0.8,
    frozenset({"NAVY", "PASTEL_BLUE"}): 0.8,
    frozenset({"NAVY", "MAROON_BURGUNDY"}): 0.75,
    frozenset({"NAVY", "RUST_TERRACOTTA"}): 0.7,
    frozenset({"WHITE", "DARK_DENIM"}): 1.0,
    frozenset({"WHITE", "MID_DENIM"}): 0.9,
    frozenset({"WHITE", "LIGHT_DENIM"}): 0.85,
    frozenset({"WHITE", "BLACK"}): 0.95,
    frozenset({"WHITE", "CHARCOAL"}): 0.9,
    frozenset({"WHITE", "OLIVE"}): 0.9,
    frozenset({"WHITE", "BEIGE_KHAKI"}): 0.9,
    frozenset({"OFF_WHITE_CREAM", "OLIVE"}): 0.95,
    frozenset({"OFF_WHITE_CREAM", "BROWN_TAN"}): 0.95,
    frozenset({"OFF_WHITE_CREAM", "DARK_DENIM"}): 0.95,
    frozenset({"OFF_WHITE_CREAM", "FOREST_GREEN"}): 0.9,
    frozenset({"OFF_WHITE_CREAM", "MAROON_BURGUNDY"}): 0.85,
    frozenset({"OFF_WHITE_CREAM", "RUST_TERRACOTTA"}): 0.85,
    frozenset({"OLIVE", "BLACK"}): 0.9,
    frozenset({"OLIVE", "BEIGE_KHAKI"}): 0.9,
    frozenset({"OLIVE", "BROWN_TAN"}): 0.85,
    frozenset({"OLIVE", "DARK_DENIM"}): 0.85,
    frozenset({"OLIVE", "CHARCOAL"}): 0.85,
    frozenset({"FOREST_GREEN", "BEIGE_KHAKI"}): 0.9,
    frozenset({"FOREST_GREEN", "BROWN_TAN"}): 0.85,
    frozenset({"FOREST_GREEN", "DARK_DENIM"}): 0.85,
    frozenset({"PASTEL_BLUE", "BEIGE_KHAKI"}): 0.9,
    frozenset({"PASTEL_BLUE", "CHARCOAL"}): 0.85,
    frozenset({"PASTEL_BLUE", "DARK_DENIM"}): 0.8,
    frozenset({"PASTEL_BLUE", "BROWN_TAN"}): 0.8,
    frozenset({"MAROON_BURGUNDY", "CHARCOAL"}): 0.85,
    frozenset({"MAROON_BURGUNDY", "BEIGE_KHAKI"}): 0.85,
    frozenset({"MAROON_BURGUNDY", "LIGHT_GRAY"}): 0.8,
    frozenset({"BLACK", "CHARCOAL"}): 0.65,
    frozenset({"BLACK", "LIGHT_GRAY"}): 0.85,
    frozenset({"BLACK", "BEIGE_KHAKI"}): 0.8,
    frozenset({"BLACK", "DARK_DENIM"}): 0.65,
    frozenset({"BLACK", "LIGHT_DENIM"}): 0.85,
    # Clashes & muddy dark-on-dark pairings
    frozenset({"BLACK", "NAVY"}): -0.6,
    frozenset({"BLACK", "BROWN_TAN"}): 0.4,
    frozenset({"CHARCOAL", "NAVY"}): -0.25,
    frozenset({"OLIVE", "FOREST_GREEN"}): -0.45,
    frozenset({"MAROON_BURGUNDY", "RUST_TERRACOTTA"}): -0.5,
    frozenset({"BRIGHT_RED_ORANGE", "BRIGHT_BLUE_GREEN"}): -0.85,
    frozenset({"BRIGHT_RED_ORANGE", "BRIGHT_YELLOW_MUSTARD"}): -0.8,
    frozenset({"BRIGHT_YELLOW_MUSTARD", "BRIGHT_BLUE_GREEN"}): -0.8,
    frozenset({"BRIGHT_RED_ORANGE", "MAROON_BURGUNDY"}): -0.7,
    frozenset({"BRIGHT_RED_ORANGE", "DUSTY_PINK_LAVENDER"}): -0.6,
    frozenset({"BRIGHT_YELLOW_MUSTARD", "BEIGE_KHAKI"}): -0.35,
}


def build_color_matrix() -> dict[tuple[str, str], float]:
    """Build the full 20x20 symmetric color compatibility lookup in [-1.0, +1.0]."""
    matrix: dict[tuple[str, str], float] = {}
    for c1 in ALL_COLORS:
        for c2 in ALL_COLORS:
            if c1 == c2:
                # Monochrome neutrals work cleanly; monochrome brights/denim less so
                if c1 == "BLACK":
                    score = 0.85
                elif c1 in CORE_NEUTRALS:
                    score = 0.65 if c1 in {"NAVY", "CHARCOAL", "WHITE"} else 0.5
                elif c1 in DENIM_NEUTRALS:
                    score = -0.5
                else:
                    score = -0.3
            elif frozenset({c1, c2}) in _EXPLICIT_COLOR_PAIRS:
                score = _EXPLICIT_COLOR_PAIRS[frozenset({c1, c2})]
            elif c1 in NEUTRAL_COLORS and c2 in NEUTRAL_COLORS:
                score = 0.65
            elif (c1 in NEUTRAL_COLORS and c2 in MUTED_ACCENTS) or (
                c2 in NEUTRAL_COLORS and c1 in MUTED_ACCENTS
            ):
                score = 0.65
            elif (c1 in NEUTRAL_COLORS and c2 in STATEMENT_ACCENTS) or (
                c2 in NEUTRAL_COLORS and c1 in STATEMENT_ACCENTS
            ):
                score = 0.55 if (c1 in {"WHITE", "BLACK", "CHARCOAL", "DARK_DENIM"} or c2 in {"WHITE", "BLACK", "CHARCOAL", "DARK_DENIM"}) else 0.15
            elif c1 in STATEMENT_ACCENTS or c2 in STATEMENT_ACCENTS:
                score = -0.75
            else:
                # Two distinct muted accents together
                score = -0.25
            matrix[(c1, c2)] = score
    return matrix


COLOR_MATRIX = build_color_matrix()


@dataclass(frozen=True)
class Garment:
    """Minimal viable garment metadata matching Section 5.1 / 5.4."""

    id: str
    name: str
    slot: str  # TOP | BOTTOM | LAYER | FOOTWEAR
    subcategory: str
    primary_color: str
    lightness_tier: str  # DARK | MID | LIGHT
    formality: int  # 1..5
    fit: str  # SLIM | REGULAR | RELAXED_OVERSIZED | ATHLETIC
    pattern: str  # SOLID | SUBTLE | BUSY
    fabric: str
    warmth: str  # LIGHT | MID | HEAVY
    lanes: frozenset[str]
    secondary_color: str | None = None
    is_neutral: bool | None = None
    is_denim: bool | None = None
    is_versatile_bridge: bool = False
    rain_sensitive: bool = False
    on_cooldown: bool = False

    def __post_init__(self) -> None:
        if self.primary_color not in ALL_COLORS:
            raise ValueError(f"Unknown primary_color: {self.primary_color}")
        if self.is_neutral is None:
            object.__setattr__(self, "is_neutral", self.primary_color in NEUTRAL_COLORS)
        if self.is_denim is None:
            object.__setattr__(
                self,
                "is_denim",
                self.fabric == "DENIM" or self.primary_color in DENIM_NEUTRALS,
            )


@dataclass(frozen=True)
class Context:
    """Daily inference context for outfit filtering & scoring."""

    lane: str  # COLLEGE | REGULAR | GYM | DATE | OUTING
    temp_c: float = 21.0
    rain_prob: float = 0.0
    accessory_accent: str | None = None  # e.g., watch strap / belt color
    face_modifiers: dict[str, float] = field(default_factory=dict)
    vetoed_pairs: frozenset[frozenset[str]] = frozenset()
    worn_pairs: frozenset[frozenset[str]] = frozenset()


@dataclass(frozen=True)
class ScoredOutfit:
    """Evaluated candidate outfit with component breakdown."""

    top: Garment
    bottom: Garment
    footwear: Garment
    layer: Garment | None
    score: float
    color_score: float
    silhouette_score: float
    footwear_score: float
    face_score: float
    untried_match: bool

    def label(self) -> str:
        items = [self.top.name, self.bottom.name, self.footwear.name]
        if self.layer:
            items.insert(1, self.layer.name)
        return " + ".join(items)


def check_veto(items: list[Garment], ctx: Context) -> str | None:
    """Return a veto reason string if the outfit fails Stage 1, else None."""
    top, bottom, footwear = items[0], items[1], items[2]
    layer = items[3] if len(items) == 4 else None

    if any(g.on_cooldown for g in items):
        return "cooldown"
    if any(ctx.lane not in g.lanes for g in items):
        return "lane_lock"

    # Permanent user pair vetoes
    for a, b in combinations(items, 2):
        if frozenset({a.id, b.id}) in ctx.vetoed_pairs:
            return "permanent_pair_veto"

    # Formality band veto: max - min > 1, with versatile bridge (levels 2-4) exception
    non_bridge_formalities = [
        g.formality for g in items if not (g.is_versatile_bridge and 2 <= g.formality <= 4)
    ]
    if non_bridge_formalities and (max(non_bridge_formalities) - min(non_bridge_formalities) > 1):
        return "formality_band"
    for g in items:
        if g.is_versatile_bridge and non_bridge_formalities:
            if any(not (2 <= f <= 4) for f in non_bridge_formalities):
                return "formality_band"

    # Pattern clash veto: max 1 BUSY item
    if sum(1 for g in items if g.pattern == "BUSY") > 1:
        return "pattern_clash"

    # Double denim guardrail: block low-contrast denim-on-denim
    if bottom.is_denim:
        for upper in (top, layer):
            if upper and upper.is_denim:
                contrast = abs(LIGHTNESS_RANK[upper.lightness_tier] - LIGHTNESS_RANK[bottom.lightness_tier])
                if contrast < 2:
                    return "double_denim_low_contrast"

    # Fabric clash veto: athletic synthetic vs structured smart-casual/formal
    fabrics = {g.fabric for g in items}
    if "POLY_ATHLETIC" in fabrics and (fabrics & STRUCTURED_FORMAL_FABRICS):
        return "fabric_clash"

    # Weather & rain vetoes
    if ctx.temp_c > 24.0 and layer and layer.warmth == "HEAVY":
        return "weather_too_warm_for_heavy_layer"
    upper_warmth = max(WARMTH_RANK[top.warmth], WARMTH_RANK[layer.warmth] if layer else 0)
    if ctx.temp_c < 16.0 and upper_warmth < 1:
        return "weather_requires_warm_layer"
    if ctx.rain_prob > 50.0 and footwear.rain_sensitive:
        return "rain_sensitive_footwear"

    # Prevent bulky layering: a fleece hoodie needs a relaxed/oversized outer layer (or none)
    if layer and top.subcategory == "Hoodie" and layer.fit != "RELAXED_OVERSIZED":
        return "bulky_hoodie_layer"

    return None


def _score_color(items: list[Garment]) -> float:
    """Compute color harmony + lightness contrast + color-anchor score in [0, 100]."""
    top, bottom = items[0], items[1]
    layer = items[3] if len(items) == 4 else None

    pair_scores = [COLOR_MATRIX[(a.primary_color, b.primary_color)] for a, b in combinations(items, 2)]
    avg_pair = sum(pair_scores) / len(pair_scores)
    # Map [-1, +1] -> [0, 100]
    matrix_component = (avg_pair + 1.0) * 50.0

    # Lightness contrast bonus between visible upper piece and bottom
    upper = layer if layer else top
    l_diff = abs(LIGHTNESS_RANK[upper.lightness_tier] - LIGHTNESS_RANK[bottom.lightness_tier])
    all_neutral_mono = all(g.is_neutral for g in items) and len({g.lightness_tier for g in items}) == 1
    black_mono_base = upper.primary_color == "BLACK" and bottom.primary_color == "BLACK"
    if l_diff == 2 or all_neutral_mono:
        contrast_bonus = 10.0
    elif black_mono_base:
        contrast_bonus = 5.0
    elif l_diff == 1:
        contrast_bonus = 5.0
    else:
        contrast_bonus = -8.0

    # Prefer visual separation between an outer layer and the shirt underneath (except all-black)
    layer_sep_penalty = 0.0
    if layer and layer.primary_color == top.primary_color and layer.primary_color != "BLACK":
        layer_sep_penalty = 10.0

    # Color anchor rule: penalize >1 non-neutral chromatic accents
    non_neutral_colors = {g.primary_color for g in items if not g.is_neutral}
    anchor_penalty = max(0, len(non_neutral_colors) - 1) * 18.0

    return max(0.0, min(100.0, matrix_component + contrast_bonus - anchor_penalty - layer_sep_penalty))


def _score_silhouette(top: Garment, bottom: Garment, footwear: Garment, layer: Garment | None, lane: str) -> float:
    """Compute lane-conditioned silhouette and proportion score in [0, 100]."""
    upper_fit = layer.fit if layer else top.fit
    b_fit = bottom.fit

    if upper_fit == "RELAXED_OVERSIZED" and b_fit == "SLIM":
        return 25.0
    if b_fit == "RELAXED_OVERSIZED" and footwear.fabric == "LEATHER_DRESS" and footwear.formality >= 4:
        return 25.0

    if lane in {"DATE", "COLLEGE"}:
        table = {
            ("REGULAR", "REGULAR"): 92.0,
            ("SLIM", "SLIM"): 88.0,
            ("SLIM", "REGULAR"): 90.0,
            ("REGULAR", "SLIM"): 85.0,
            ("REGULAR", "RELAXED_OVERSIZED"): 86.0 if lane == "COLLEGE" else 84.0,
            ("RELAXED_OVERSIZED", "REGULAR"): 82.0 if lane == "COLLEGE" else 74.0,
            ("RELAXED_OVERSIZED", "RELAXED_OVERSIZED"): 84.0 if lane == "COLLEGE" else 70.0,
        }
        return table.get((upper_fit, b_fit), 65.0)

    if lane in {"REGULAR", "OUTING"}:
        table = {
            ("RELAXED_OVERSIZED", "RELAXED_OVERSIZED"): 92.0,
            ("RELAXED_OVERSIZED", "REGULAR"): 90.0,
            ("REGULAR", "REGULAR"): 88.0,
            ("SLIM", "REGULAR"): 82.0,
            ("SLIM", "SLIM"): 75.0,
            ("REGULAR", "SLIM"): 74.0,
        }
        return table.get((upper_fit, b_fit), 68.0)

    return 80.0 if (upper_fit == "ATHLETIC" and b_fit == "ATHLETIC") else 60.0


def _score_footwear(
    top: Garment,
    bottom: Garment,
    footwear: Garment,
    layer: Garment | None,
    ctx: Context,
) -> float:
    """Score footwear neutrality, secondary-color echo, and cohesion in [0, 100]."""
    echo_targets = {top.primary_color, bottom.primary_color}
    if layer:
        echo_targets.add(layer.primary_color)
    if ctx.accessory_accent:
        echo_targets.add(ctx.accessory_accent)

    if footwear.primary_color in BROAD_NEUTRAL_FOOTWEAR:
        base = 90.0
        # Two-tone sneakers (e.g. white+blue, white+black) get an echo boost or mild clash check
        if footwear.secondary_color:
            if footwear.secondary_color in echo_targets:
                base += 4.0
            elif footwear.secondary_color not in NEUTRAL_COLORS:
                base -= 6.0
        return min(100.0, base)

    # Classic menswear rule: brown leather shoes clash with formal black trousers
    if footwear.primary_color == "BROWN_TAN" and bottom.primary_color == "BLACK" and bottom.formality >= 3:
        return 35.0

    if footwear.primary_color in echo_targets:
        return 92.0
    if footwear.primary_color in {"BROWN_TAN", "BEIGE_KHAKI"}:
        upper_colors = {top.primary_color, layer.primary_color} if layer else {top.primary_color}
        if footwear.primary_color == "BEIGE_KHAKI":
            return 84.0 if (upper_colors & {"BLACK", "WHITE", "OFF_WHITE_CREAM", "NAVY", "OLIVE", "FOREST_GREEN", "BROWN_TAN", "MAROON_BURGUNDY"}) else 72.0
        if upper_colors & {"WHITE", "OFF_WHITE_CREAM", "NAVY", "OLIVE", "PASTEL_BLUE", "BEIGE_KHAKI"}:
            return 78.0
    return 45.0


def score_outfit(items: list[Garment], ctx: Context) -> ScoredOutfit:
    """Compute Stage 2 S_rules in [0, 100] from the four deterministic sub-components."""
    top, bottom, footwear = items[0], items[1], items[2]
    layer = items[3] if len(items) == 4 else None

    c_score = _score_color(items)
    s_score = _score_silhouette(top, bottom, footwear, layer, ctx.lane)
    f_score = _score_footwear(top, bottom, footwear, layer, ctx)

    face_item = layer if layer else top
    delta = max(-1.0, min(1.0, ctx.face_modifiers.get(face_item.primary_color, 0.0)))
    face_score = (delta + 1.0) * 50.0

    total = 0.35 * c_score + 0.25 * s_score + 0.20 * f_score + 0.20 * face_score
    if layer and layer.warmth == "HEAVY" and ctx.temp_c >= 20.0:
        total = max(0.0, total - 5.0)
    is_untried = total >= 75.0 and frozenset({top.id, bottom.id}) not in ctx.worn_pairs

    return ScoredOutfit(
        top=top,
        bottom=bottom,
        footwear=footwear,
        layer=layer,
        score=round(total, 2),
        color_score=round(c_score, 1),
        silhouette_score=round(s_score, 1),
        footwear_score=round(f_score, 1),
        face_score=round(face_score, 1),
        untried_match=is_untried,
    )


def select_diverse_top_k(
    ranked: list[ScoredOutfit],
    top_k: int = 15,
    top_repeat_penalty: float = 4.5,
    pair_repeat_penalty: float = 3.0,
) -> list[ScoredOutfit]:
    """Greedily pick top_k outfits with soft penalties for repeated tops/color pairs."""
    remaining = list(ranked)
    selected: list[ScoredOutfit] = []
    top_counts: dict[str, int] = {}
    pair_counts: dict[tuple[str, str], int] = {}

    while remaining and len(selected) < top_k:
        best_idx = 0
        best_eff = float("-inf")
        for idx, outfit in enumerate(remaining):
            c_pair = (outfit.top.primary_color, outfit.bottom.primary_color)
            eff = (
                outfit.score
                - top_repeat_penalty * top_counts.get(outfit.top.id, 0)
                - pair_repeat_penalty * pair_counts.get(c_pair, 0)
            )
            if eff > best_eff:
                best_eff = eff
                best_idx = idx

        chosen = remaining.pop(best_idx)
        selected.append(chosen)
        top_counts[chosen.top.id] = top_counts.get(chosen.top.id, 0) + 1
        c_pair = (chosen.top.primary_color, chosen.bottom.primary_color)
        pair_counts[c_pair] = pair_counts.get(c_pair, 0) + 1

    return selected


def generate_outfits(
    garments: Iterable[Garment],
    ctx: Context,
    top_k: int = 15,
    diverse: bool = True,
) -> tuple[list[ScoredOutfit], dict[str, int]]:
    """Exhaustively evaluate all (T, B, S, L_opt) tuples and return top_k + stats."""
    by_slot: dict[str, list[Garment]] = {"TOP": [], "BOTTOM": [], "FOOTWEAR": [], "LAYER": []}
    for g in garments:
        by_slot[g.slot].append(g)

    layer_choices: list[Garment | None] = [None, *by_slot["LAYER"]]
    results: list[ScoredOutfit] = []
    veto_counts: dict[str, int] = {}
    total_candidates = 0

    for top, bottom, footwear, layer in product(
        by_slot["TOP"], by_slot["BOTTOM"], by_slot["FOOTWEAR"], layer_choices
    ):
        total_candidates += 1
        items = [top, bottom, footwear] if layer is None else [top, bottom, footwear, layer]
        reason = check_veto(items, ctx)
        if reason is not None:
            veto_counts[reason] = veto_counts.get(reason, 0) + 1
            continue
        results.append(score_outfit(items, ctx))

    results.sort(key=lambda o: o.score, reverse=True)
    final_list = select_diverse_top_k(results, top_k=top_k) if diverse else results[:top_k]
    stats = {"total_candidates": total_candidates, "passed": len(results), **veto_counts}
    return final_list, stats
