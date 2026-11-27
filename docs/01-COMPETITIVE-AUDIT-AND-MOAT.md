# 01 — Competitive Landscape Audit, Licensing & Moat (Late 2026)

## 1. Late-2026 Market Audit

Before writing production Android code, existing mobile wardrobe apps available in late 2026 were audited to verify whether any free, offline, privacy-preserving tool already solves combinatorial closet recall and personal calibration.

| App | Free Tier (Late 2026) | Monetization / Paid Tiers | Core Weaknesses & Structural Catch |
| :--- | :--- | :--- | :--- |
| **Alta Daily** | Unlimited closet, weather/calendar AI outfits, email-receipt import, avatar try-on; no IAPs listed. | Currently free on store listings (potential future commerce/monetization). | **100% cloud-dependent.** Uploads wardrobe photos and personal context to remote servers; zero offline execution; high risk of future paywalling. |
| **Acloset** | All features up to **100 items** (+5 per referred friend, max 5), ad-supported. | Basic \$3.99/mo (\$27.99/yr), Premium \$9.99/mo, Expert \$24.99/mo + paid credits ("Beans"). | Ad-interrupted morning UX; cloud-dependent; strict 100-item ceiling before recurring subscription; occasional rule-breaking outfit clashes. |
| **Whering** | Unlimited closet, 100M+ retailer item DB, wear stats, W Pick (6 daily suggestions), weather planner. | No subscription; one-off IAP credit packs (\$2.99+) and OutfitMaker (\$4.99). | "Dress Me" shuffle leans on randomized recombination rather than deep compatibility + single-piece mismatch diagnosis. |
| **Fits** | Unlimited closet, background removal, outfit canvas, calendar. | Fits Pro subscription + separate AI credit packs. | Core AI auto-tagging and unlimited AI outfit suggestions are gated behind Fits Pro / credits. |
| **Indyx** | Unlimited closet, wear calendar, packing lists, manual outfit boards. | Insider analytics \$12.99/mo (\$74.99/yr); human stylists starting at \$60. | No free automated styling engine; designed primarily as a wardrobe database + human stylist marketplace. |
| **Style DNA** | Free download for basic entry. | Subscriptions starting at \$7.99/mo (US) / ₹299–₹2,999 (India) + paid palette guides. | Heavily paywalled; palette details locked behind extra IAPs; requires uploading selfies to remote servers. |
| **Wardrowbe** | Open-source core, **free self-hosted** (unlimited items, no ads, Open-Meteo weather, feedback learning). | \$10/mo managed cloud + try-on credit packs. | Closest ideological rival, but requires running and maintaining a **self-hosted server** rather than running natively and standalone on Android. |
| **Nouva** | 20 items, 3 outfits/week, color harmony scoring. | Plus \$4.99/mo (100–150 items, 30 outfits/wk). | Severe 20-item ceiling on the free tier. |
| **Stylebook** | None (paid upfront). | \$4.99 one-time purchase. | **iOS-only** (no Android app); 100% manual tagging and manual outfit assembly with zero AI. |

---

## 2. FitFolio's 7-Point Competitive Moat

No existing Android application combines all seven properties simultaneously:

1. **Zero Server / Self-Hosting Overhead:** Runs standalone on the user's phone—no Docker containers, VPS bills, or sync accounts.
2. **100% Offline Core Execution:** Morning generation, store-rack scanning, and feedback learning work in an airplane, hostel basement, or retail changing room with zero signal.
3. **Unlimited Items, Zero Ads, \$0 Forever:** No 20-item or 100-item cliff, no "Beans"/credits, no banner ads at 8:00 AM.
4. **Deterministic Zero-Clown-Outfit Vetoes:** Hard Stage 1 gates guarantee gym wear, clashing double-denim, rain-unsafe suede, or mismatched formality bands never appear.
5. **On-Device Facial Undertone Calibration:** Replaces Style DNA's paid selfie uploads with local 478-landmark MediaPipe CIELAB sampling.
6. **Single-Piece Mismatch Diagnosis:** Stage 3 `MID` head + "Swap One Piece" pinpoints the *one* item dragging an outfit down instead of forcing vague whole-outfit thumbs-down signals.
7. **Hyper-Local Taste & Wardrobe-Specific Diversity:** Learns pairwise edges specifically over the user's actual owned items and applies greedy diversity reranking so monochrome-heavy closets still surface forgotten pieces.

---

## 3. Licensing & Commercialization Matrix

If FitFolio stays **personal / open-source non-commercial**, all baseline components are legally compatible. If ever distributed commercially on Google Play, specific datasets and APIs must be swapped:

| Component | License / Terms | Non-Commercial Personal/OSS | Google Play Commercial Path |
| :--- | :--- | :--- | :--- |
| **Marqo-FashionSigLIP** | Apache 2.0 | Allowed | Allowed |
| **Lumen Cutout (BiRefNet-lite)** | Check model card / MIT-style weights | Allowed | Verify BiRefNet upstream license (MIT) + calibration weights |
| **ONNX Runtime Mobile / LiteRT** | MIT / Apache 2.0 | Allowed | Allowed |
| **MediaPipe / ML Kit** | Apache 2.0 / Google Play Services SLA | Allowed | Allowed |
| **Open-Meteo API** | CC BY 4.0 (Non-commercial free tier) | Allowed (10,000 calls/day) | **Must switch** to **WeatherAPI.com** (100k/mo free, commercial allowed) or Open-Meteo commercial plan |
| **SHIFT15M Dataset** | CC BY-NC 4.0 | Allowed for Stage 3 training | **Prohibited** — train Stage 3 head only on commercially cleared or synthetic/curated outfits |
| **Polyvore Outfits Dataset** | Academic / Non-profit research | Allowed for Stage 3 training | **Prohibited** — exclude from commercial model training |
| **remove.bg** | Commercial API; standalone web moves to Canva / shuts down Dec 1, 2026 | Rejected | Rejected |
