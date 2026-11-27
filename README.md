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
- **Phase 1 (Core Android MVP):** Ready to scaffold (`Kotlin 2.2+`, `compileSdk 37`, `Compose BOM 2026.11.01`, `Room 3.0.3`, `ML Kit Subject Segmentation`).
