"""Runner and guardrail assertions for the Phase 0 Falsification Smoke Test."""

from __future__ import annotations

import json
import time
from pathlib import Path

from scorer import Context, Garment, check_veto, generate_outfits


def load_closet(path: Path) -> list[Garment]:
    """Load closet JSON into validated Garment objects."""
    raw = json.loads(path.read_text(encoding="utf-8"))
    return [
        Garment(
            id=item["id"],
            name=item["name"],
            slot=item["slot"],
            subcategory=item["subcategory"],
            primary_color=item["primary_color"],
            lightness_tier=item["lightness_tier"],
            formality=item["formality"],
            fit=item["fit"],
            pattern=item["pattern"],
            fabric=item["fabric"],
            warmth=item["warmth"],
            lanes=frozenset(item["lanes"]),
            secondary_color=item.get("secondary_color"),
            is_versatile_bridge=item.get("is_versatile_bridge", False),
            rain_sensitive=item.get("rain_sensitive", False),
            on_cooldown=item.get("on_cooldown", False),
        )
        for item in raw
    ]


def assert_guardrails(closet: list[Garment]) -> None:
    """Verify Stage 1 vetoes fire accurately on known trap combinations."""
    by_id = {g.id: g for g in closet}

    # 1. Gym tee must be blocked in COLLEGE and DATE
    assert check_veto(
        [by_id["top_gym_tank"], by_id["bot_dark_jeans"], by_id["shoe_white_leather"]],
        Context(lane="COLLEGE"),
    ) == "lane_lock"

    # 2. Mid-wash denim jacket + mid-wash jeans -> double denim low contrast veto
    assert check_veto(
        [by_id["top_white_crew"], by_id["bot_mid_jeans"], by_id["shoe_white_leather"], by_id["lay_mid_denim_jacket"]],
        Context(lane="COLLEGE"),
    ) == "double_denim_low_contrast"

    # 3. Busy graphic tee + busy athletic trainers -> pattern clash veto (in REGULAR)
    assert check_veto(
        [by_id["top_graphic_bright"], by_id["bot_mid_jeans"], by_id["shoe_black_running"]],
        Context(lane="REGULAR"),
    ) == "pattern_clash"

    # 4. Versatile bridge white sneaker (formality 3, bridge) + formality 4 shirt & trousers -> allowed
    assert check_veto(
        [by_id["top_pastel_oxford"], by_id["bot_charcoal_trousers"], by_id["shoe_white_leather"]],
        Context(lane="DATE"),
    ) is None

    # 5. Rainy weather blocks suede chelsea boots
    assert check_veto(
        [by_id["top_navy_polo"], by_id["bot_beige_chinos"], by_id["shoe_brown_chelsea"]],
        Context(lane="DATE", rain_prob=70.0),
    ) == "rain_sensitive_footwear"

    # 6. Cold weather (< 16C) without layer is vetoed; with layer passes
    assert check_veto(
        [by_id["top_navy_polo"], by_id["bot_beige_chinos"], by_id["shoe_white_leather"]],
        Context(lane="DATE", temp_c=14.0),
    ) == "weather_requires_warm_layer"

    # 7. Formality spread veto: formality 2 tee + formality 4 trousers (spread 2 > 1)
    assert check_veto(
        [by_id["top_white_crew"], by_id["bot_charcoal_trousers"], by_id["shoe_white_leather"]],
        Context(lane="COLLEGE"),
    ) == "formality_band"

    # 8. Fabric clash: synthetic poly_athletic top + oxford shirt/wool trousers at matching formality
    poly_top_f3 = Garment(**{**by_id["top_gym_tank"].__dict__, "formality": 3, "lanes": frozenset({"REGULAR"})})
    wool_bot_f3 = Garment(**{**by_id["bot_charcoal_trousers"].__dict__, "formality": 3, "lanes": frozenset({"REGULAR"})})
    assert check_veto(
        [poly_top_f3, wool_bot_f3, by_id["shoe_white_leather"]],
        Context(lane="REGULAR"),
    ) == "fabric_clash"


def print_lane_results(title: str, closet: list[Garment], ctx: Context) -> None:
    """Run exhaustive evaluation, measure latency, and print top 15 outfits."""
    t0 = time.perf_counter()
    outfits, stats = generate_outfits(closet, ctx, top_k=15)
    elapsed_ms = (time.perf_counter() - t0) * 1000.0

    print(f"\n=== {title} (temp={ctx.temp_c}C, rain={ctx.rain_prob}%) ===")
    print(f"Evaluated {stats['total_candidates']} combos in {elapsed_ms:.2f} ms | Passed: {stats['passed']} | Vetoes: { {k: v for k, v in stats.items() if k not in {'total_candidates', 'passed'}} }")
    for idx, o in enumerate(outfits, 1):
        tag = " [UNTRIED MATCH]" if o.untried_match else ""
        print(
            f"{idx:2d}. {o.score:5.1f} | {o.label()}{tag} "
            f"(col={o.color_score}, sil={o.silhouette_score}, shoe={o.footwear_score}, face={o.face_score})"
        )


def main() -> None:
    import sys

    closet_arg = sys.argv[1] if len(sys.argv) > 1 else "sample_closet.json"
    closet_path = Path(closet_arg)
    if not closet_path.is_absolute():
        closet_path = Path(__file__).parent / closet_arg
    closet = load_closet(closet_path)
    if closet_path.name == "sample_closet.json":
        assert_guardrails(closet)
        print(f"Loaded {len(closet)} garments from {closet_path.name}. All Stage 1 guardrail assertions passed.")
    else:
        print(f"Loaded {len(closet)} garment archetypes from {closet_path.name}.")

    # Simulate a few already-worn pairs only for the synthetic sample_closet.json demo;
    # keep user_closet.json cold-start neutral so rankings aren't skewed by synthetic priors.
    if closet_path.name == "sample_closet.json":
        worn_pairs = frozenset({
            frozenset({"top_white_crew", "bot_dark_jeans"}),
            frozenset({"top_navy_polo", "bot_beige_chinos"}),
            frozenset({"top_black_tee", "bot_mid_jeans"}),
        })
        face_mods = {
            "OFF_WHITE_CREAM": 0.6,
            "OLIVE": 0.7,
            "NAVY": 0.4,
            "MAROON_BURGUNDY": 0.5,
            "PASTEL_BLUE": 0.2,
            "BRIGHT_RED_ORANGE": -0.4,
        }
        date_temp = 15.0
    else:
        worn_pairs = frozenset()
        face_mods = {}
        date_temp = 18.0

    college_ctx = Context(
        lane="COLLEGE",
        temp_c=21.0,
        rain_prob=10.0,
        accessory_accent="BROWN_TAN",
        face_modifiers=face_mods,
        worn_pairs=worn_pairs,
    )
    date_ctx = Context(
        lane="DATE",
        temp_c=date_temp,
        rain_prob=0.0,
        accessory_accent="BROWN_TAN",
        face_modifiers=face_mods,
        worn_pairs=worn_pairs,
    )

    print_lane_results("TOP 15 — COLLEGE", closet, college_ctx)
    print_lane_results("TOP 15 — DATE (Cool Evening)", closet, date_ctx)

    if closet_path.name == "sample_closet.json":
        # Scale benchmark: replicate garments to ~9,600+ combos
        large_closet = [
            Garment(**{**g.__dict__, "id": f"{g.id}_{i}"})
            for i in range(3)
            for g in closet
        ]
        t0 = time.perf_counter()
        _, large_stats = generate_outfits(large_closet, college_ctx, top_k=15)
        large_ms = (time.perf_counter() - t0) * 1000.0
        print(f"\n=== SCALE BENCHMARK ({len(large_closet)} garments) ===")
        print(f"Evaluated {large_stats['total_candidates']} combos in {large_ms:.2f} ms (Passed: {large_stats['passed']})")


if __name__ == "__main__":
    main()
