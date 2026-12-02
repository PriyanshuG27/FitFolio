# FitFolio — Local-First Wardrobe Intelligence Engine

**FitFolio** is a privacy-first, zero-recurring-cost native Android wardrobe intelligence engine built for real daily mornings—combining **deterministic styling vetoes**, **perceptual CIELAB color harmony**, **on-device vision embeddings**, **facial undertone calibration**, and a **local pairwise taste graph**.

---

## Core Philosophy

- **\$0 Recurring Cost:** No cloud subscriptions, no paid LLM/try-on APIs, no ads.
- **100% On-Device Privacy:** Garment cutouts, 512-dim embeddings, facial color profiles, and wear history never leave private Android storage.
- **Sub-30ms Combinatorial Coverage:** Evaluates every valid `(Top, Bottom, Footwear, Optional Layer)` combination in your closet locally in milliseconds so forgotten, high-scoring outfits surface automatically.
- **5 Grounded Daily Lanes:** `College`, `Regular`, `Gym` (strictly isolated), `Dates`, and `Friends Outings`.
- **Optional Zero-Cost Edge AI (Nov 2026 Stack):** Core matching is 100% deterministic + tiny local ML (`Marqo-FashionSigLIP` + `<3 MB` `VICTOR` head). On supported flagships, **ML Kit GenAI (AICore / Gemini Nano)** or **LiteRT-LM** can optionally enhance long-tail ingestion, natural-language occasion parsing, and styling tips completely offline.

---

## Documentation Suite

| Document | Scope |
| :--- | :--- |
| [00-ENGINEERING-DESIGN-NOTEBOOK.md](docs/00-ENGINEERING-DESIGN-NOTEBOOK.md) | Master Architecture Decision Record (ADR) & Late-Nov 2026 Specification (v1.1) |
| [01-COMPETITIVE-AUDIT-AND-MOAT.md](docs/01-COMPETITIVE-AUDIT-AND-MOAT.md) | Late-2026 market audit, dataset/API licensing matrix, and structural moat |
| [02-ANDROID-APP-ARCHITECTURE-AND-STACK.md](docs/02-ANDROID-APP-ARCHITECTURE-AND-STACK.md) | Native Android stack (Compose BOM `2026.11.01`, Room `3.0.3`, CameraX `1.6.2`, Navigation 3, Glance `1.2.0`), module graph, RAM & APK budgets |
| [03-VISION-COLOR-AND-ML-PIPELINE.md](docs/03-VISION-COLOR-AND-ML-PIPELINE.md) | ML Kit / Lumen Cutout, CIELAB 20-color extraction, Marqo-FashionSigLIP on ONNX Runtime QNN, MediaPipe Face Landmarker, optional AICore/LiteRT-LM |
| [04-SCORING-ENGINE-AND-TASTE-GRAPH.md](docs/04-SCORING-ENGINE-AND-TASTE-GRAPH.md) | Exact Stage 1 vetoes, Stage 2 `S_rules`, Phase 0 diversity reranker, Stage 3 LiteRT `2.4.0` `VICTOR` head, Stage 4 pairwise taste graph & UCB1 |
| [05-DATA-MODEL-AND-STORAGE.md](docs/05-DATA-MODEL-AND-STORAGE.md) | Room 3 SQLite schema, expanded Category Smart Defaults, duplicate/multi-pack stock handling, and local ZIP backup format |
| [06-UX-FLOWS-WIDGETS-AND-SOLVERS.md](docs/06-UX-FLOWS-WIDGETS-AND-SOLVERS.md) | Lazy ingestion, Lock-One-Item builder, Store Rack Scanner, auto-laundry, Set-Cover Trip Packing solver, Glance widget |
| [07-TESTING-BENCHMARKS-AND-ROADMAP.md](docs/07-TESTING-BENCHMARKS-AND-ROADMAP.md) | Phase 0 smoke test results (including 27-archetype real closet validation), SoC benchmark matrix, and Phases 1–3 execution plan |
| [08-V2-PHASE1-RATING-AND-LINUCB.md](docs/08-V2-PHASE1-RATING-AND-LINUCB.md) | V2 Phase 1: Home page UI declutter blueprint, tap-only 4-level/5-star rating loop, and pure-Kotlin `LinUCB` contextual bandit |
| [09-V2-PHASE2-MANNEQUIN-STUDIO.md](docs/09-V2-PHASE2-MANNEQUIN-STUDIO.md) | V2 Phase 2: 2D layered mannequin silhouette, Flat-Lay/Mannequin toggle, and interactive per-slot swipe-to-change Studio |
| [10-V2-PHASE3-GROWTH-FEATURES.md](docs/10-V2-PHASE3-GROWTH-FEATURES.md) | V2 Phase 3: First-run style quiz onboarding, Outfit Calendar & 7-day planner, batch ingestion, `ONE_PIECE` & `ACCESSORY` slots, and Store Scanner wishlist |
| [11-V2-SWARM-GRAVITAS-PROMPTS.md](docs/11-V2-SWARM-GRAVITAS-PROMPTS.md) | Ready-to-paste Antigravity `/swarm` + `gravitas` execution prompts for V2 Phases 1–3 |

---

## Phase 0 Smoke Test (Passed)

The Phase 0 deterministic rules falsification harness lives in [`phase0_smoke_test/`](phase0_smoke_test/):

```bash
# Run guardrail assertions + synthetic 18-item closet + 25,920-combo scale benchmark
python phase0_smoke_test/run_smoke_test.py sample_closet.json

# Run against the 27-archetype real wardrobe (tops, bottoms, layers, 5 real shoes)
python phase0_smoke_test/run_smoke_test.py user_closet.json
```

---

## Repository Status

- **Phase 0 (Falsification Smoke Test):** **Completed & Passed** — verified 8 Stage 1 guardrail assertions, tuned tailored-relaxed silhouettes, monochrome black allowance, top-warmth layering, brown-knit vs. brown-shoe differentiation, and greedy feed diversity reranking.
- **Phase 1–3 (v1 Native Android App):** Implemented across `:app`, `:core:*`, `:feature:*`, and `:widget`.
- **V2 Roadmap Specs (`08`–`10`):** Specified — Home UI declutter + tap-rating/`LinUCB`, 2D swipeable Mannequin Studio, and Phase 3 growth features.
