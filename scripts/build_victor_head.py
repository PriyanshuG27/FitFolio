"""Deterministic Phase 3 VICTOR[MTL] Compatibility & Mismatch Head builder + TFLite v3 exporter.

Builds a compact (< 3 MB) multi-task neural compatibility + Mismatching Item Detection (MID)
head on top of cached L2-normalized garment embeddings (768-dim Marqo-FashionSigLIP by default,
configurable to 512-dim via ``--embed-dim``) and learned slot embeddings:

- Inputs (signature ``serving_default``):
  * ``slot_embeddings``: float32[1, 4, D] in canonical slot order [TOP, BOTTOM, FOOTWEAR, LAYER]
  * ``slot_mask``:       float32[1, 4]    (1.0 for present slots, 0.0 when LAYER is absent)
- Outputs (signature ``serving_default``):
  * ``compat_score``:    float32[1, 1]    in [0.0, 100.0]
  * ``mismatch_probs``:  float32[1, 4]    per-slot MID probability p_i in [0.0, 1.0]

Supports:
1. ``--mode synthetic`` (default): Deterministic offline training grounded in FitFolio's
   ``app/src/main/assets/fashion_prompts_fp16.bin`` (real 768-dim Marqo-FashionSigLIP subspace)
   and fashion compatibility/mismatch rules.
2. ``--mode polyvore`` / ``--mode shift15m``: Offline training on local Polyvore Outfits or
   SHIFT15M datasets (precomputed embeddings ``.npy/.npz/.pt`` or image folders via open_clip),
   filtering to FitFolio's 4 garment slots (TOP, BOTTOM, FOOTWEAR, LAYER).
3. Pure-Python TFLite Schema v3 (``TFL3``) FlatBuffers export using ``flatbuffers`` (zero
   TensorFlow or ai_edge_torch dependency required) plus full FlatBuffer round-trip verification
   and PyTorch-vs-TFLite numerical parity validation.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import math
import os
import struct
from dataclasses import dataclass
from pathlib import Path
from typing import Any

import flatbuffers
import numpy as np
import torch
import torch.nn as nn
import torch.nn.functional as F
from flatbuffers import number_types
from flatbuffers.table import Table

TFLITE_SCHEMA_VERSION = 3
TFLITE_FILE_IDENTIFIER = b"TFL3"
MAX_ASSET_BYTES = 3 * 1024 * 1024
SLOTS = ("TOP", "BOTTOM", "FOOTWEAR", "LAYER")
NUM_SLOTS = 4

# TensorFlow Lite schema.fbs enum constants
class TensorType:
    FLOAT32 = 0
    FLOAT16 = 1
    INT32 = 2
    UINT8 = 3


class BuiltinOperator:
    ADD = 0
    CONCATENATION = 2
    FULLY_CONNECTED = 9
    LOGISTIC = 14
    MUL = 18
    RESHAPE = 22


class BuiltinOptions:
    NONE = 0
    FullyConnectedOptions = 8
    ConcatenationOptions = 10
    AddOptions = 11
    ReshapeOptions = 17
    MulOptions = 21


class ActivationFunctionType:
    NONE = 0
    RELU = 1


@dataclass(frozen=True)
class SubcategoryMeta:
    key: str
    slot: str
    formality: int
    pattern: str
    fabric: str
    fit: str
    warmth: str
    lanes: tuple[str, ...]


# Canonical FitFolio CategoryDefaults metadata aligned with CategoryDefaults.kt
CATALOG_META: tuple[SubcategoryMeta, ...] = (
    # TOP (11)
    SubcategoryMeta("Striped Shirt", "TOP", 3, "SUBTLE", "OXFORD_POPLIN", "REGULAR", "LIGHT", ("COLLEGE", "REGULAR", "OUTING", "DATE")),
    SubcategoryMeta("Checked/Flannel Shirt", "TOP", 2, "BUSY", "COTTON_KNIT", "RELAXED_OVERSIZED", "MID", ("COLLEGE", "REGULAR", "OUTING")),
    SubcategoryMeta("Casual Solid Shirt", "TOP", 3, "SOLID", "OXFORD_POPLIN", "REGULAR", "LIGHT", ("COLLEGE", "REGULAR", "OUTING", "DATE")),
    SubcategoryMeta("Oversized/Boxy Tee", "TOP", 1, "SOLID", "COTTON_KNIT", "RELAXED_OVERSIZED", "LIGHT", ("COLLEGE", "REGULAR", "OUTING")),
    SubcategoryMeta("Solid Crewneck Tee", "TOP", 2, "SOLID", "COTTON_KNIT", "REGULAR", "LIGHT", ("COLLEGE", "REGULAR", "OUTING", "DATE")),
    SubcategoryMeta("Gym Tee / Tank", "TOP", 1, "SOLID", "POLY_ATHLETIC", "ATHLETIC", "LIGHT", ("GYM",)),
    SubcategoryMeta("Polo", "TOP", 3, "SOLID", "COTTON_KNIT", "REGULAR", "LIGHT", ("COLLEGE", "REGULAR", "OUTING", "DATE")),
    SubcategoryMeta("Zip Hoodie", "TOP", 2, "SOLID", "FLEECE", "REGULAR", "MID", ("COLLEGE", "REGULAR", "GYM")),
    SubcategoryMeta("Pullover Hoodie", "TOP", 1, "SOLID", "FLEECE", "RELAXED_OVERSIZED", "MID", ("COLLEGE", "REGULAR", "OUTING")),
    SubcategoryMeta("Sweatshirt", "TOP", 2, "SOLID", "FLEECE", "REGULAR", "MID", ("COLLEGE", "REGULAR", "OUTING")),
    SubcategoryMeta("Knit Pullover", "TOP", 3, "SUBTLE", "COTTON_KNIT", "REGULAR", "MID", ("COLLEGE", "REGULAR", "OUTING", "DATE")),
    # BOTTOM (8)
    SubcategoryMeta("Straight-Fit Trousers", "BOTTOM", 4, "SOLID", "CHINO_TWILL", "REGULAR", "LIGHT", ("COLLEGE", "REGULAR", "OUTING", "DATE")),
    SubcategoryMeta("Baggy Trousers", "BOTTOM", 3, "SOLID", "CHINO_TWILL", "RELAXED_OVERSIZED", "LIGHT", ("COLLEGE", "REGULAR", "OUTING", "DATE")),
    SubcategoryMeta("Korean Pleated Pants", "BOTTOM", 4, "SOLID", "WOOL", "RELAXED_OVERSIZED", "MID", ("COLLEGE", "OUTING", "DATE")),
    SubcategoryMeta("Straight/Slim Jeans", "BOTTOM", 2, "SOLID", "DENIM", "REGULAR", "MID", ("COLLEGE", "REGULAR", "OUTING", "DATE")),
    SubcategoryMeta("Baggy Jeans", "BOTTOM", 2, "SOLID", "DENIM", "RELAXED_OVERSIZED", "MID", ("COLLEGE", "REGULAR", "OUTING")),
    SubcategoryMeta("Cargo Pants", "BOTTOM", 2, "SOLID", "CHINO_TWILL", "RELAXED_OVERSIZED", "MID", ("COLLEGE", "REGULAR", "OUTING")),
    SubcategoryMeta("Joggers/Track Pants", "BOTTOM", 1, "SOLID", "POLY_ATHLETIC", "ATHLETIC", "MID", ("GYM", "REGULAR")),
    SubcategoryMeta("Shorts", "BOTTOM", 1, "SOLID", "CHINO_TWILL", "REGULAR", "LIGHT", ("GYM", "REGULAR", "OUTING")),
    # FOOTWEAR (7)
    SubcategoryMeta("Minimalist Sneaker", "FOOTWEAR", 2, "SOLID", "LEATHER_SUEDE", "REGULAR", "LIGHT", ("COLLEGE", "REGULAR", "OUTING", "DATE")),
    SubcategoryMeta("Two-Tone Sneaker", "FOOTWEAR", 2, "SUBTLE", "LEATHER_SUEDE", "REGULAR", "LIGHT", ("COLLEGE", "REGULAR", "OUTING")),
    SubcategoryMeta("Chunky Sneaker", "FOOTWEAR", 1, "SOLID", "LEATHER_SUEDE", "RELAXED_OVERSIZED", "LIGHT", ("COLLEGE", "REGULAR", "OUTING")),
    SubcategoryMeta("Running/Sports Shoes", "FOOTWEAR", 1, "SUBTLE", "POLY_ATHLETIC", "ATHLETIC", "LIGHT", ("GYM", "REGULAR")),
    SubcategoryMeta("Chelsea/Leather Boots", "FOOTWEAR", 4, "SOLID", "LEATHER_SUEDE", "SLIM", "MID", ("COLLEGE", "OUTING", "DATE")),
    SubcategoryMeta("Loafers", "FOOTWEAR", 5, "SOLID", "LEATHER_DRESS", "SLIM", "LIGHT", ("OUTING", "DATE")),
    SubcategoryMeta("Slides/Sandals", "FOOTWEAR", 1, "SOLID", "POLY_ATHLETIC", "REGULAR", "LIGHT", ("REGULAR", "GYM")),
    # LAYER (4)
    SubcategoryMeta("Overshirt/Shacket", "LAYER", 3, "SOLID", "CHINO_TWILL", "RELAXED_OVERSIZED", "MID", ("COLLEGE", "REGULAR", "OUTING", "DATE")),
    SubcategoryMeta("Denim Jacket", "LAYER", 2, "SOLID", "DENIM", "REGULAR", "MID", ("COLLEGE", "REGULAR", "OUTING")),
    SubcategoryMeta("Bomber/Puffer", "LAYER", 2, "SOLID", "POLY_ATHLETIC", "RELAXED_OVERSIZED", "HEAVY", ("COLLEGE", "REGULAR", "OUTING")),
    SubcategoryMeta("Wool/Structured Jacket", "LAYER", 4, "SOLID", "WOOL", "REGULAR", "HEAVY", ("COLLEGE", "OUTING", "DATE")),
)


class VictorMtlHead(nn.Module):
    """Multi-Task Learning VICTOR compatibility + Mismatching Item Detection (MID) head.

    Uses strictly TFLite Schema v3 core operators (Reshape, FullyConnected, Add, Mul,
    Concatenation, Logistic) so weights export identically to LiteRT 2.4.0 CompiledModel.
    """

    def __init__(
        self,
        embed_dim: int = 768,
        hidden_dim: int = 128,
        ctx_hidden_dim: int = 256,
        mid_hidden_dim: int = 64,
    ) -> None:
        super().__init__()
        self.embed_dim = embed_dim
        self.hidden_dim = hidden_dim
        self.ctx_hidden_dim = ctx_hidden_dim
        self.mid_hidden_dim = mid_hidden_dim

        self.proj = nn.Linear(embed_dim, hidden_dim)
        self.slot_embed = nn.Parameter(torch.zeros(NUM_SLOTS, hidden_dim))
        self.ctx1 = nn.Linear(NUM_SLOTS * hidden_dim, ctx_hidden_dim)
        self.ctx2 = nn.Linear(ctx_hidden_dim, hidden_dim)
        self.compat_head = nn.Linear(hidden_dim, 1)
        self.g2slots = nn.Linear(hidden_dim, NUM_SLOTS * hidden_dim)
        self.mid1 = nn.Linear(hidden_dim * 2, mid_hidden_dim)
        self.mid2 = nn.Linear(mid_hidden_dim, 1)

        self._init_weights()

    def _init_weights(self) -> None:
        nn.init.xavier_uniform_(self.proj.weight)
        nn.init.zeros_(self.proj.bias)
        nn.init.normal_(self.slot_embed, std=0.05)
        for layer in (self.ctx1, self.ctx2, self.compat_head, self.g2slots, self.mid1, self.mid2):
            nn.init.xavier_uniform_(layer.weight)
            nn.init.zeros_(layer.bias)

    def forward_logits(
        self,
        slot_embeddings: torch.Tensor,
        slot_mask: torch.Tensor,
    ) -> tuple[torch.Tensor, torch.Tensor]:
        batch = slot_embeddings.shape[0]
        x_flat = slot_embeddings.reshape(batch * NUM_SLOTS, self.embed_dim)
        e_proj = F.relu(self.proj(x_flat)).reshape(batch, NUM_SLOTS, self.hidden_dim)
        h_slot = e_proj + self.slot_embed.unsqueeze(0)
        h_masked = h_slot * slot_mask.unsqueeze(-1)

        h_vec = h_masked.reshape(batch, NUM_SLOTS * self.hidden_dim)
        ctx = F.relu(self.ctx1(h_vec))
        ctx = F.relu(self.ctx2(ctx))

        compat_logit = self.compat_head(ctx)
        g_expand = self.g2slots(ctx).reshape(batch, NUM_SLOTS, self.hidden_dim)
        mid_in = torch.cat([h_masked, g_expand], dim=-1).reshape(batch * NUM_SLOTS, self.hidden_dim * 2)
        mid_hidden = F.relu(self.mid1(mid_in))
        mid_logits = self.mid2(mid_hidden).reshape(batch, NUM_SLOTS)
        return compat_logit, mid_logits

    def forward(
        self,
        slot_embeddings: torch.Tensor,
        slot_mask: torch.Tensor,
    ) -> tuple[torch.Tensor, torch.Tensor]:
        compat_logit, mid_logits = self.forward_logits(slot_embeddings, slot_mask)
        compat_score = torch.sigmoid(compat_logit) * 100.0
        mismatch_probs = torch.sigmoid(mid_logits) * slot_mask
        return compat_score, mismatch_probs


def _l2_normalize(vec: np.ndarray) -> np.ndarray:
    norm = float(np.linalg.norm(vec))
    if norm <= 1e-12:
        return np.zeros_like(vec, dtype=np.float32)
    return (vec / norm).astype(np.float32)


def _load_prompt_bank(repo_root: Path, embed_dim: int) -> tuple[dict[str, list[np.ndarray]], dict[str, list[np.ndarray]], dict[str, list[np.ndarray]], dict[str, list[np.ndarray]]]:
    assets_dir = repo_root / "app" / "src" / "main" / "assets"
    bin_path = assets_dir / "fashion_prompts_fp16.bin"
    manifest_path = assets_dir / "fashion_prompts_manifest.json"
    if embed_dim == 768 and bin_path.is_file() and manifest_path.is_file():
        raw = bin_path.read_bytes()
        magic, version, num_prompts, dim = struct.unpack_from("<4sIII", raw, 0)
        if magic != b"FFP2" or version != 1 or dim != 768:
            raise RuntimeError(f"Unexpected FFP2 header: {(magic, version, num_prompts, dim)}")
        mat = np.frombuffer(raw, dtype=np.dtype("<f2"), offset=16).reshape(num_prompts, dim).astype(np.float32)
        manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
        axes = manifest["axes"]
        return (
            {e["key"]: [mat[i] for i in e["row_indices"]] for e in axes["subcategory"]["labels"]},
            {e["key"]: [mat[i] for i in e["row_indices"]] for e in axes["pattern"]["labels"]},
            {e["key"]: [mat[i] for i in e["row_indices"]] for e in axes["fabric"]["labels"]},
            {e["key"]: [mat[i] for i in e["row_indices"]] for e in axes["fit"]["labels"]},
        )

    # Deterministic fallback basis for non-768 embed_dim (e.g. --embed-dim 512)
    rng = np.random.default_rng(1337 + embed_dim)
    subcats = {m.key: [_l2_normalize(rng.normal(size=embed_dim).astype(np.float32)) for _ in range(3)] for m in CATALOG_META}
    patterns = {k: [_l2_normalize(rng.normal(size=embed_dim).astype(np.float32))] for k in ("SOLID", "SUBTLE", "BUSY")}
    fabrics = {m.fabric: [_l2_normalize(rng.normal(size=embed_dim).astype(np.float32))] for m in CATALOG_META}
    fits = {m.fit: [_l2_normalize(rng.normal(size=embed_dim).astype(np.float32))] for m in CATALOG_META}
    return subcats, patterns, fabrics, fits


def _check_synthetic_compatibility(
    top: SubcategoryMeta,
    bottom: SubcategoryMeta,
    footwear: SubcategoryMeta,
    layer: SubcategoryMeta | None,
    top_pat: str,
    bottom_pat: str,
    layer_pat: str | None,
) -> tuple[bool, list[int]]:
    """Evaluates deterministic fashion compatibility & identifies mismatching slot indices."""
    mismatches = [0, 0, 0, 0]
    items = [top, bottom, footwear] + ([layer] if layer is not None else [])
    formalities = [m.formality for m in items]

    # Rule 1: Gym / athletic coherence
    gym_flags = [
        top.key == "Gym Tee / Tank" or top.fit == "ATHLETIC",
        bottom.key == "Joggers/Track Pants" or bottom.fit == "ATHLETIC",
        footwear.key == "Running/Sports Shoes",
        layer is not None and layer.key == "Wool/Structured Jacket",
    ]
    if any(gym_flags[:3]) or (layer is not None and layer.key == "Wool/Structured Jacket"):
        if top.key == "Gym Tee / Tank" and (bottom.formality >= 3 or footwear.formality >= 4):
            if bottom.formality >= 3 and footwear.formality >= 4:
                mismatches[0] = 1
            else:
                if bottom.formality >= 3:
                    mismatches[1] = 1
                if footwear.formality >= 4:
                    mismatches[2] = 1
        if bottom.key == "Joggers/Track Pants" and (top.formality >= 3 or footwear.formality >= 4):
            if top.formality >= 3 and footwear.formality >= 4:
                mismatches[1] = 1
            else:
                if top.formality >= 3:
                    mismatches[0] = 1
                if footwear.formality >= 4:
                    mismatches[2] = 1
        if footwear.key == "Running/Sports Shoes" and bottom.formality >= 4:
            mismatches[2] = 1
        if layer is not None and layer.key == "Wool/Structured Jacket" and (top.key == "Gym Tee / Tank" or bottom.key == "Joggers/Track Pants" or footwear.key in ("Running/Sports Shoes", "Slides/Sandals")):
            mismatches[3] = 1

    # Rule 2: Formal footwear & trouser / upper pairing
    if footwear.key == "Loafers" and (bottom.formality <= 2 or top.formality <= 1):
        mismatches[2] = 1
    if footwear.key == "Slides/Sandals" and (bottom.formality >= 3 or top.formality >= 3):
        mismatches[2] = 1

    # Rule 3: Formality band spread (> 2 levels across outfit)
    if max(formalities) - min(formalities) > 2:
        median_f = float(np.median(formalities))
        for idx, f in enumerate(formalities):
            if abs(f - median_f) >= 1.5:
                mismatches[idx] = 1

    # Rule 4: Bulky hoodie + structured/denim outer layer
    if layer is not None and top.key in ("Zip Hoodie", "Pullover Hoodie") and layer.key == "Wool/Structured Jacket":
        mismatches[0] = 1

    # Rule 5: Silhouette clash (oversized top over slim? or athletic bottom with dress shoes)
    if bottom.fit == "RELAXED_OVERSIZED" and footwear.fabric == "LEATHER_DRESS":
        mismatches[2] = 1

    # Rule 6: Multiple BUSY patterns
    pats = [top_pat, bottom_pat] + ([layer_pat] if layer_pat is not None else [])
    if sum(1 for p in pats if p == "BUSY") >= 2:
        if layer_pat == "BUSY":
            mismatches[3] = 1
        elif bottom_pat == "BUSY":
            mismatches[1] = 1
        else:
            mismatches[0] = 1

    # Rule 7: Denim-on-denim low separation when layer & bottom both denim
    if layer is not None and layer.fabric == "DENIM" and bottom.fabric == "DENIM":
        mismatches[3] = 1

    is_compat = sum(mismatches) == 0
    return is_compat, mismatches


def build_synthetic_dataset(
    repo_root: Path,
    embed_dim: int,
    num_samples: int = 8000,
    seed: int = 42,
) -> tuple[np.ndarray, np.ndarray, np.ndarray, np.ndarray]:
    rng = np.random.default_rng(seed)
    subcat_vecs, pattern_vecs, fabric_vecs, fit_vecs = _load_prompt_bank(repo_root, embed_dim)

    by_slot = {
        "TOP": [m for m in CATALOG_META if m.slot == "TOP"],
        "BOTTOM": [m for m in CATALOG_META if m.slot == "BOTTOM"],
        "FOOTWEAR": [m for m in CATALOG_META if m.slot == "FOOTWEAR"],
        "LAYER": [m for m in CATALOG_META if m.slot == "LAYER"],
    }

    def sample_embedding(meta: SubcategoryMeta, pat_override: str | None = None) -> tuple[np.ndarray, str]:
        pat = pat_override or meta.pattern
        v_sub = subcat_vecs[meta.key][int(rng.integers(0, len(subcat_vecs[meta.key])))]
        v_pat = pattern_vecs[pat][int(rng.integers(0, len(pattern_vecs[pat])))]
        v_fab = fabric_vecs[meta.fabric][int(rng.integers(0, len(fabric_vecs[meta.fabric])))]
        v_fit = fit_vecs[meta.fit][int(rng.integers(0, len(fit_vecs[meta.fit])))]
        noise = rng.normal(0.0, 0.025, size=embed_dim).astype(np.float32)
        blended = 0.72 * v_sub + 0.10 * v_pat + 0.10 * v_fab + 0.08 * v_fit + noise
        return _l2_normalize(blended), pat

    # Collect curated compatible templates first so positives are clean & abundant
    compat_templates: list[tuple[SubcategoryMeta, SubcategoryMeta, SubcategoryMeta, SubcategoryMeta | None]] = []
    for top in by_slot["TOP"]:
        for bottom in by_slot["BOTTOM"]:
            for fw in by_slot["FOOTWEAR"]:
                if _check_synthetic_compatibility(top, bottom, fw, None, top.pattern, bottom.pattern, None)[0]:
                    compat_templates.append((top, bottom, fw, None))
                for layer in by_slot["LAYER"]:
                    if _check_synthetic_compatibility(top, bottom, fw, layer, top.pattern, bottom.pattern, layer.pattern)[0]:
                        compat_templates.append((top, bottom, fw, layer))

    if not compat_templates:
        raise RuntimeError("No compatible templates found in synthetic catalog")

    x_emb = np.zeros((num_samples, NUM_SLOTS, embed_dim), dtype=np.float32)
    x_mask = np.zeros((num_samples, NUM_SLOTS), dtype=np.float32)
    y_compat = np.zeros((num_samples, 1), dtype=np.float32)
    y_mid = np.zeros((num_samples, NUM_SLOTS), dtype=np.float32)

    half = num_samples // 2
    for idx in range(num_samples):
        if idx < half:
            top, bottom, fw, layer = compat_templates[int(rng.integers(0, len(compat_templates)))]
            top_pat, bot_pat, lay_pat = top.pattern, bottom.pattern, (layer.pattern if layer else None)
            compat_val = 1.0
            mismatches = [0, 0, 0, 0]
        else:
            # Generate targeted single-slot mismatch negative by corrupting a valid template
            base_top, base_bot, base_fw, base_lay = compat_templates[int(rng.integers(0, len(compat_templates)))]
            top, bottom, fw, layer = base_top, base_bot, base_fw, base_lay
            top_pat, bot_pat, lay_pat = top.pattern, bottom.pattern, (layer.pattern if layer else None)
            found = False
            for _ in range(25):
                corrupt_slot = int(rng.integers(0, 4 if layer is not None else 3))
                cand_top, cand_bot, cand_fw, cand_lay = base_top, base_bot, base_fw, base_lay
                cand_tpat, cand_bpat, cand_lpat = top_pat, bot_pat, lay_pat
                if corrupt_slot == 0:
                    cand_top = by_slot["TOP"][int(rng.integers(0, len(by_slot["TOP"])))]
                    cand_tpat = "BUSY" if rng.random() < 0.25 else cand_top.pattern
                elif corrupt_slot == 1:
                    cand_bot = by_slot["BOTTOM"][int(rng.integers(0, len(by_slot["BOTTOM"])))]
                    cand_bpat = "BUSY" if rng.random() < 0.15 else cand_bot.pattern
                elif corrupt_slot == 2:
                    cand_fw = by_slot["FOOTWEAR"][int(rng.integers(0, len(by_slot["FOOTWEAR"])))]
                else:
                    cand_lay = by_slot["LAYER"][int(rng.integers(0, len(by_slot["LAYER"])))]
                    cand_lpat = "BUSY" if rng.random() < 0.20 else cand_lay.pattern
                ok, mm = _check_synthetic_compatibility(
                    cand_top, cand_bot, cand_fw, cand_lay, cand_tpat, cand_bpat, cand_lpat
                )
                if not ok:
                    top, bottom, fw, layer = cand_top, cand_bot, cand_fw, cand_lay
                    top_pat, bot_pat, lay_pat = cand_tpat, cand_bpat, cand_lpat
                    mismatches = mm
                    compat_val = 0.0
                    found = True
                    break
            if not found:
                # Guaranteed incompatible fallback: Gym Tee + Loafers
                top = next(m for m in by_slot["TOP"] if m.key == "Gym Tee / Tank")
                fw = next(m for m in by_slot["FOOTWEAR"] if m.key == "Loafers")
                bottom = next(m for m in by_slot["BOTTOM"] if m.key == "Straight-Fit Trousers")
                layer = None
                top_pat, bot_pat, lay_pat = top.pattern, bottom.pattern, None
                _, mismatches = _check_synthetic_compatibility(top, bottom, fw, None, top_pat, bot_pat, None)
                compat_val = 0.0

        x_emb[idx, 0], _ = sample_embedding(top, top_pat)
        x_emb[idx, 1], _ = sample_embedding(bottom, bot_pat)
        x_emb[idx, 2], _ = sample_embedding(fw)
        x_mask[idx, 0:3] = 1.0
        if layer is not None:
            x_emb[idx, 3], _ = sample_embedding(layer, lay_pat)
            x_mask[idx, 3] = 1.0
        y_compat[idx, 0] = compat_val
        y_mid[idx] = np.asarray(mismatches, dtype=np.float32)

    return x_emb, x_mask, y_compat, y_mid


def _map_external_category_to_slot(category_text: str) -> str | None:
    text = category_text.strip().lower()
    if any(k in text for k in ("coat", "jacket", "blazer", "cardigan", "parka", "trench", "vest", "outerwear", "shacket")):
        return "LAYER"
    if any(k in text for k in ("shoe", "sneaker", "boot", "loafer", "sandal", "heel", "footwear", "trainer", "slipper", "flat")):
        return "FOOTWEAR"
    if any(k in text for k in ("pant", "trouser", "jean", "denim", "short", "skirt", "jogger", "chino", "cargo", "legging", "bottom")):
        return "BOTTOM"
    if any(k in text for k in ("shirt", "tee", "t-shirt", "polo", "hoodie", "sweatshirt", "sweater", "knit", "top", "blouse", "tank", "henley")):
        return "TOP"
    return None


def load_offline_dataset(
    mode: str,
    dataset_dir: Path,
    embed_dim: int,
    seed: int = 42,
) -> tuple[np.ndarray, np.ndarray, np.ndarray, np.ndarray]:
    """Loads offline Polyvore Outfits or SHIFT15M outfit tuples + precomputed embeddings."""
    if not dataset_dir.is_dir():
        raise FileNotFoundError(f"Dataset directory does not exist: {dataset_dir}")

    # Expects standardized offline cache files or standard Polyvore/SHIFT15M JSON + embedding store:
    # - embeddings.npz (item_id -> float32[D]) or embeddings.npy + item_ids.json
    # - train.json / outfits.json listing outfits with items [{"item_id": ..., "category": ...}, ...]
    emb_map: dict[str, np.ndarray] = {}
    npz_path = dataset_dir / "embeddings.npz"
    if npz_path.is_file():
        with np.load(npz_path) as data:
            for key in data.files:
                vec = np.asarray(data[key], dtype=np.float32)
                if vec.shape == (embed_dim,):
                    emb_map[key] = _l2_normalize(vec)
    else:
        npy_path = dataset_dir / "embeddings.npy"
        ids_path = dataset_dir / "item_ids.json"
        if npy_path.is_file() and ids_path.is_file():
            mat = np.load(npy_path)
            ids = json.loads(ids_path.read_text(encoding="utf-8"))
            if mat.shape[1] != embed_dim:
                raise ValueError(f"Expected embed_dim={embed_dim}, got {mat.shape[1]} in {npy_path}")
            for item_id, vec in zip(ids, mat):
                emb_map[str(item_id)] = _l2_normalize(np.asarray(vec, dtype=np.float32))

    if not emb_map:
        raise RuntimeError(
            f"No precomputed {embed_dim}-dim embeddings found in {dataset_dir} "
            "(expected embeddings.npz or embeddings.npy + item_ids.json)."
        )

    meta_by_id: dict[str, str] = {}
    for meta_candidate in ("polyvore_item_metadata.json", "item_metadata.json", "items.json"):
        mp = dataset_dir / meta_candidate
        if mp.is_file():
            raw_meta = json.loads(mp.read_text(encoding="utf-8"))
            if isinstance(raw_meta, dict):
                for item_id, info in raw_meta.items():
                    if isinstance(info, dict):
                        cat = str(info.get("semantic_category") or info.get("category_id") or info.get("category") or info.get("title") or "")
                        meta_by_id[str(item_id)] = cat
            break

    train_json = None
    for cand in ("train.json", "outfits.json", f"{mode}_train.json"):
        p = dataset_dir / cand
        if p.is_file():
            train_json = json.loads(p.read_text(encoding="utf-8"))
            break
    if train_json is None:
        raise FileNotFoundError(f"Could not find train.json or outfits.json in {dataset_dir}")

    slot_pool: dict[str, list[np.ndarray]] = {s: [] for s in SLOTS}
    positive_outfits: list[dict[str, np.ndarray]] = []
    for outfit in train_json:
        items = outfit.get("items") if isinstance(outfit, dict) else None
        if not items:
            continue
        slotted: dict[str, np.ndarray] = {}
        for item in items:
            item_id = str(item.get("item_id") or item.get("id") or "")
            if item_id not in emb_map:
                continue
            cat = str(item.get("category") or item.get("semantic_category") or meta_by_id.get(item_id, ""))
            slot = _map_external_category_to_slot(cat)
            if slot is not None and slot not in slotted:
                slotted[slot] = emb_map[item_id]
                slot_pool[slot].append(emb_map[item_id])
        if all(req in slotted for req in ("TOP", "BOTTOM", "FOOTWEAR")):
            positive_outfits.append(slotted)

    if not positive_outfits:
        raise RuntimeError(f"Zero valid 3/4-slot outfits matched in {dataset_dir}")

    rng = np.random.default_rng(seed)
    n_pos = len(positive_outfits)
    total = n_pos * 2
    x_emb = np.zeros((total, NUM_SLOTS, embed_dim), dtype=np.float32)
    x_mask = np.zeros((total, NUM_SLOTS), dtype=np.float32)
    y_compat = np.zeros((total, 1), dtype=np.float32)
    y_mid = np.zeros((total, NUM_SLOTS), dtype=np.float32)

    for idx, pos in enumerate(positive_outfits):
        for s_idx, s_name in enumerate(SLOTS):
            if s_name in pos:
                x_emb[idx, s_idx] = pos[s_name]
                x_mask[idx, s_idx] = 1.0
        y_compat[idx, 0] = 1.0

        neg_idx = n_pos + idx
        x_emb[neg_idx] = x_emb[idx]
        x_mask[neg_idx] = x_mask[idx]
        present_slots = [s_i for s_i in range(NUM_SLOTS) if x_mask[neg_idx, s_i] > 0.5]
        corrupt_i = int(rng.choice(present_slots))
        pool = slot_pool[SLOTS[corrupt_i]]
        x_emb[neg_idx, corrupt_i] = pool[int(rng.integers(0, len(pool)))]
        y_compat[neg_idx, 0] = 0.0
        y_mid[neg_idx, corrupt_i] = 1.0

    return x_emb, x_mask, y_compat, y_mid


def train_victor_head(
    x_emb: np.ndarray,
    x_mask: np.ndarray,
    y_compat: np.ndarray,
    y_mid: np.ndarray,
    embed_dim: int,
    epochs: int = 24,
    batch_size: int = 256,
    lr: float = 2.5e-3,
    seed: int = 42,
) -> tuple[VictorMtlHead, dict[str, float]]:
    torch.manual_seed(seed)
    np.random.seed(seed)
    torch.use_deterministic_algorithms(True)

    n = x_emb.shape[0]
    perm = np.random.default_rng(seed).permutation(n)
    split = int(0.85 * n)
    train_idx, val_idx = perm[:split], perm[split:]

    model = VictorMtlHead(embed_dim=embed_dim)
    optimizer = torch.optim.AdamW(model.parameters(), lr=lr, weight_decay=1e-4)
    scheduler = torch.optim.lr_scheduler.CosineAnnealingLR(optimizer, T_max=max(1, epochs))

    tx_emb = torch.from_numpy(x_emb[train_idx])
    tx_mask = torch.from_numpy(x_mask[train_idx])
    ty_compat = torch.from_numpy(y_compat[train_idx])
    ty_mid = torch.from_numpy(y_mid[train_idx])

    vx_emb = torch.from_numpy(x_emb[val_idx])
    vx_mask = torch.from_numpy(x_mask[val_idx])
    vy_compat = torch.from_numpy(y_compat[val_idx])
    vy_mid = torch.from_numpy(y_mid[val_idx])

    gen = torch.Generator().manual_seed(seed)
    for _ in range(epochs):
        model.train()
        order = torch.randperm(tx_emb.shape[0], generator=gen)
        for start in range(0, tx_emb.shape[0], batch_size):
            batch_ids = order[start : start + batch_size]
            b_emb = tx_emb[batch_ids]
            b_mask = tx_mask[batch_ids]
            b_compat = ty_compat[batch_ids]
            b_mid = ty_mid[batch_ids]

            optimizer.zero_grad()
            c_logit, m_logits = model.forward_logits(b_emb, b_mask)
            loss_compat = F.binary_cross_entropy_with_logits(c_logit, b_compat)
            mid_bce = F.binary_cross_entropy_with_logits(m_logits, b_mid, reduction="none")
            loss_mid = (mid_bce * b_mask).sum() / b_mask.sum().clamp(min=1.0)
            loss = loss_compat + 1.25 * loss_mid
            loss.backward()
            optimizer.step()
        scheduler.step()

    model.eval()
    with torch.no_grad():
        val_score, val_mid = model(vx_emb, vx_mask)
        val_compat_acc = float(((val_score >= 50.0).float() == vy_compat).float().mean().item())
        val_mid_acc = float(
            ((((val_mid >= 0.5).float() == vy_mid).float() * vx_mask).sum() / vx_mask.sum().clamp(min=1.0)).item()
        )
    return model, {
        "train_samples": float(len(train_idx)),
        "val_samples": float(len(val_idx)),
        "val_compat_acc": round(val_compat_acc, 4),
        "val_mid_acc": round(val_mid_acc, 4),
    }


# ---------------------------------------------------------------------------
# Pure-Python TFLite Schema v3 FlatBuffers Exporter & Round-Trip Verifier
# ---------------------------------------------------------------------------

def _create_int32_vector(b: flatbuffers.Builder, values: list[int]) -> int:
    b.StartVector(4, len(values), 4)
    for v in reversed(values):
        b.PrependInt32(int(v))
    return b.EndVector()


def _create_offset_vector(b: flatbuffers.Builder, offsets: list[int]) -> int:
    b.StartVector(4, len(offsets), 4)
    for off in reversed(offsets):
        b.PrependUOffsetTRelative(off)
    return b.EndVector()


def _pack_buffer(b: flatbuffers.Builder, data: bytes) -> int:
    data_off = b.CreateByteVector(data) if data else 0
    b.StartObject(1)
    if data:
        b.PrependUOffsetTRelativeSlot(0, data_off, 0)
    return b.EndObject()


def _pack_tensor(
    b: flatbuffers.Builder,
    shape: list[int],
    tensor_type: int,
    buffer_idx: int,
    name: str,
) -> int:
    shape_off = _create_int32_vector(b, shape)
    name_off = b.CreateString(name)
    b.StartObject(4)
    b.PrependUOffsetTRelativeSlot(0, shape_off, 0)
    b.PrependInt8Slot(1, tensor_type, 0)
    b.PrependUint32Slot(2, buffer_idx, 0)
    b.PrependUOffsetTRelativeSlot(3, name_off, 0)
    return b.EndObject()


def _pack_operator_code(b: flatbuffers.Builder, builtin_code: int) -> int:
    b.StartObject(4)
    b.PrependInt8Slot(0, builtin_code, 0)
    b.PrependInt32Slot(2, 1, 1)
    b.PrependInt32Slot(3, builtin_code, 0)
    return b.EndObject()


def _pack_fc_options(b: flatbuffers.Builder, activation: int) -> int:
    b.StartObject(4)
    b.PrependInt8Slot(0, activation, 0)
    b.PrependInt8Slot(1, 0, 0)   # DEFAULT weights_format
    b.PrependBoolSlot(2, False, False)
    b.PrependBoolSlot(3, False, False)
    return b.EndObject()


def _pack_concat_options(b: flatbuffers.Builder, axis: int, activation: int = ActivationFunctionType.NONE) -> int:
    b.StartObject(2)
    b.PrependInt32Slot(0, axis, 0)
    b.PrependInt8Slot(1, activation, 0)
    return b.EndObject()


def _pack_activation_options(b: flatbuffers.Builder, activation: int = ActivationFunctionType.NONE) -> int:
    b.StartObject(1)
    b.PrependInt8Slot(0, activation, 0)
    return b.EndObject()


def _pack_reshape_options(b: flatbuffers.Builder, new_shape: list[int]) -> int:
    shape_off = _create_int32_vector(b, new_shape)
    b.StartObject(1)
    b.PrependUOffsetTRelativeSlot(0, shape_off, 0)
    return b.EndObject()


def _pack_operator(
    b: flatbuffers.Builder,
    opcode_index: int,
    inputs: list[int],
    outputs: list[int],
    options_type: int = BuiltinOptions.NONE,
    options_off: int = 0,
) -> int:
    in_off = _create_int32_vector(b, inputs)
    out_off = _create_int32_vector(b, outputs)
    b.StartObject(5)
    b.PrependUint32Slot(0, opcode_index, 0)
    b.PrependUOffsetTRelativeSlot(1, in_off, 0)
    b.PrependUOffsetTRelativeSlot(2, out_off, 0)
    b.PrependUint8Slot(3, options_type, 0)
    if options_type != BuiltinOptions.NONE and options_off != 0:
        b.PrependUOffsetTRelativeSlot(4, options_off, 0)
    return b.EndObject()


def _pack_tensor_map(b: flatbuffers.Builder, name: str, tensor_index: int) -> int:
    name_off = b.CreateString(name)
    b.StartObject(2)
    b.PrependUOffsetTRelativeSlot(0, name_off, 0)
    b.PrependUint32Slot(1, tensor_index, 0)
    return b.EndObject()


def _pack_signature_def(
    b: flatbuffers.Builder,
    inputs: list[tuple[str, int]],
    outputs: list[tuple[str, int]],
    signature_key: str = "serving_default",
    subgraph_index: int = 0,
) -> int:
    in_maps = [_pack_tensor_map(b, name, idx) for name, idx in inputs]
    out_maps = [_pack_tensor_map(b, name, idx) for name, idx in outputs]
    in_vec = _create_offset_vector(b, in_maps)
    out_vec = _create_offset_vector(b, out_maps)
    key_off = b.CreateString(signature_key)
    b.StartObject(4)
    b.PrependUOffsetTRelativeSlot(0, in_vec, 0)
    b.PrependUOffsetTRelativeSlot(1, out_vec, 0)
    b.PrependUOffsetTRelativeSlot(2, key_off, 0)
    b.PrependUint32Slot(3, subgraph_index, 0)
    return b.EndObject()


def export_victor_to_tflite(model: VictorMtlHead, output_path: Path) -> bytes:
    """Exports trained VictorMtlHead weights into a valid TFLite schema v3 FlatBuffer."""
    model.eval()
    D = model.embed_dim
    H = model.hidden_dim
    C1 = model.ctx_hidden_dim
    M1 = model.mid_hidden_dim

    b = flatbuffers.Builder(2 * 1024 * 1024)

    # Buffer 0 MUST be empty sentinel per TFLite spec
    buffers_raw: list[bytes] = [b""]
    tensors_spec: list[tuple[str, list[int], int, int]] = []

    def add_activation(name: str, shape: list[int], ttype: int = TensorType.FLOAT32) -> int:
        idx = len(tensors_spec)
        tensors_spec.append((name, shape, ttype, 0))
        return idx

    def add_const_f32(name: str, arr: np.ndarray) -> int:
        arr_f32 = np.ascontiguousarray(arr, dtype="<f4")
        buf_idx = len(buffers_raw)
        buffers_raw.append(arr_f32.tobytes())
        t_idx = len(tensors_spec)
        tensors_spec.append((name, list(arr_f32.shape), TensorType.FLOAT32, buf_idx))
        return t_idx

    def add_const_i32(name: str, vals: list[int]) -> int:
        arr_i32 = np.ascontiguousarray(vals, dtype="<i4")
        buf_idx = len(buffers_raw)
        buffers_raw.append(arr_i32.tobytes())
        t_idx = len(tensors_spec)
        tensors_spec.append((name, [len(vals)], TensorType.INT32, buf_idx))
        return t_idx

    # Subgraph inputs & outputs
    t_slot_emb = add_activation("slot_embeddings", [1, NUM_SLOTS, D])
    t_slot_mask = add_activation("slot_mask", [1, NUM_SLOTS])

    # Constants from PyTorch state_dict
    with torch.no_grad():
        t_proj_w = add_const_f32("proj_weight", model.proj.weight.cpu().numpy())
        t_proj_b = add_const_f32("proj_bias", model.proj.bias.cpu().numpy())
        t_slot_pos = add_const_f32("slot_embed", model.slot_embed.cpu().numpy())
        t_ctx1_w = add_const_f32("ctx1_weight", model.ctx1.weight.cpu().numpy())
        t_ctx1_b = add_const_f32("ctx1_bias", model.ctx1.bias.cpu().numpy())
        t_ctx2_w = add_const_f32("ctx2_weight", model.ctx2.weight.cpu().numpy())
        t_ctx2_b = add_const_f32("ctx2_bias", model.ctx2.bias.cpu().numpy())
        t_compat_w = add_const_f32("compat_weight", model.compat_head.weight.cpu().numpy())
        t_compat_b = add_const_f32("compat_bias", model.compat_head.bias.cpu().numpy())
        t_g2s_w = add_const_f32("g2slots_weight", model.g2slots.weight.cpu().numpy())
        t_g2s_b = add_const_f32("g2slots_bias", model.g2slots.bias.cpu().numpy())
        t_mid1_w = add_const_f32("mid1_weight", model.mid1.weight.cpu().numpy())
        t_mid1_b = add_const_f32("mid1_bias", model.mid1.bias.cpu().numpy())
        t_mid2_w = add_const_f32("mid2_weight", model.mid2.weight.cpu().numpy())
        t_mid2_b = add_const_f32("mid2_bias", model.mid2.bias.cpu().numpy())
        t_scale_100 = add_const_f32("scale_100", np.array([100.0], dtype=np.float32))

    t_shape_4d = add_const_i32("shape_4d", [NUM_SLOTS, D])
    t_shape_4_1 = add_const_i32("shape_4_1", [NUM_SLOTS, 1])
    t_shape_1_4h = add_const_i32("shape_1_4h", [1, NUM_SLOTS * H])
    t_shape_4_h = add_const_i32("shape_4_h", [NUM_SLOTS, H])
    t_shape_1_4 = add_const_i32("shape_1_4", [1, NUM_SLOTS])

    # Intermediate & output activations
    t_x_flat = add_activation("x_flat", [NUM_SLOTS, D])
    t_e_proj = add_activation("e_proj", [NUM_SLOTS, H])
    t_h_slot = add_activation("h_slot", [NUM_SLOTS, H])
    t_m_col = add_activation("m_col", [NUM_SLOTS, 1])
    t_h_masked = add_activation("h_masked", [NUM_SLOTS, H])
    t_h_vec = add_activation("h_vec", [1, NUM_SLOTS * H])
    t_ctx1 = add_activation("ctx1", [1, C1])
    t_ctx2 = add_activation("ctx2", [1, H])
    t_compat_logit = add_activation("compat_logit", [1, 1])
    t_compat_prob = add_activation("compat_prob", [1, 1])
    t_compat_score = add_activation("compat_score", [1, 1])
    t_g_flat = add_activation("g_flat", [1, NUM_SLOTS * H])
    t_g_expand = add_activation("g_expand", [NUM_SLOTS, H])
    t_mid_in = add_activation("mid_in", [NUM_SLOTS, H * 2])
    t_mid_h = add_activation("mid_h", [NUM_SLOTS, M1])
    t_mid_logits = add_activation("mid_logits", [NUM_SLOTS, 1])
    t_mid_probs_col = add_activation("mid_probs_col", [NUM_SLOTS, 1])
    t_mid_probs_row = add_activation("mid_probs_row", [1, NUM_SLOTS])
    t_mismatch_probs = add_activation("mismatch_probs", [1, NUM_SLOTS])

    # Operator codes registry
    op_codes_order = [
        BuiltinOperator.RESHAPE,          # 0
        BuiltinOperator.FULLY_CONNECTED,  # 1
        BuiltinOperator.ADD,              # 2
        BuiltinOperator.MUL,              # 3
        BuiltinOperator.LOGISTIC,         # 4
        BuiltinOperator.CONCATENATION,    # 5
    ]
    op_code_idx = {code: i for i, code in enumerate(op_codes_order)}

    ops: list[int] = []

    def emit_reshape(in_t: int, shape_t: int, out_t: int, new_shape: list[int]) -> None:
        opts = _pack_reshape_options(b, new_shape)
        ops.append(_pack_operator(b, op_code_idx[BuiltinOperator.RESHAPE], [in_t, shape_t], [out_t], BuiltinOptions.ReshapeOptions, opts))

    def emit_fc(in_t: int, w_t: int, b_t: int, out_t: int, act: int) -> None:
        opts = _pack_fc_options(b, act)
        ops.append(_pack_operator(b, op_code_idx[BuiltinOperator.FULLY_CONNECTED], [in_t, w_t, b_t], [out_t], BuiltinOptions.FullyConnectedOptions, opts))

    def emit_add(lhs: int, rhs: int, out_t: int) -> None:
        opts = _pack_activation_options(b, ActivationFunctionType.NONE)
        ops.append(_pack_operator(b, op_code_idx[BuiltinOperator.ADD], [lhs, rhs], [out_t], BuiltinOptions.AddOptions, opts))

    def emit_mul(lhs: int, rhs: int, out_t: int) -> None:
        opts = _pack_activation_options(b, ActivationFunctionType.NONE)
        ops.append(_pack_operator(b, op_code_idx[BuiltinOperator.MUL], [lhs, rhs], [out_t], BuiltinOptions.MulOptions, opts))

    def emit_logistic(in_t: int, out_t: int) -> None:
        ops.append(_pack_operator(b, op_code_idx[BuiltinOperator.LOGISTIC], [in_t], [out_t], BuiltinOptions.NONE, 0))

    def emit_concat(inputs: list[int], out_t: int, axis: int) -> None:
        opts = _pack_concat_options(b, axis, ActivationFunctionType.NONE)
        ops.append(_pack_operator(b, op_code_idx[BuiltinOperator.CONCATENATION], inputs, [out_t], BuiltinOptions.ConcatenationOptions, opts))

    # Build graph operators in topological order
    emit_reshape(t_slot_emb, t_shape_4d, t_x_flat, [NUM_SLOTS, D])
    emit_fc(t_x_flat, t_proj_w, t_proj_b, t_e_proj, ActivationFunctionType.RELU)
    emit_add(t_e_proj, t_slot_pos, t_h_slot)
    emit_reshape(t_slot_mask, t_shape_4_1, t_m_col, [NUM_SLOTS, 1])
    emit_mul(t_h_slot, t_m_col, t_h_masked)
    emit_reshape(t_h_masked, t_shape_1_4h, t_h_vec, [1, NUM_SLOTS * H])

    emit_fc(t_h_vec, t_ctx1_w, t_ctx1_b, t_ctx1, ActivationFunctionType.RELU)
    emit_fc(t_ctx1, t_ctx2_w, t_ctx2_b, t_ctx2, ActivationFunctionType.RELU)

    # Compatibility head
    emit_fc(t_ctx2, t_compat_w, t_compat_b, t_compat_logit, ActivationFunctionType.NONE)
    emit_logistic(t_compat_logit, t_compat_prob)
    emit_mul(t_compat_prob, t_scale_100, t_compat_score)

    # Mismatch head (MID)
    emit_fc(t_ctx2, t_g2s_w, t_g2s_b, t_g_flat, ActivationFunctionType.NONE)
    emit_reshape(t_g_flat, t_shape_4_h, t_g_expand, [NUM_SLOTS, H])
    emit_concat([t_h_masked, t_g_expand], t_mid_in, axis=1)
    emit_fc(t_mid_in, t_mid1_w, t_mid1_b, t_mid_h, ActivationFunctionType.RELU)
    emit_fc(t_mid_h, t_mid2_w, t_mid2_b, t_mid_logits, ActivationFunctionType.NONE)
    emit_logistic(t_mid_logits, t_mid_probs_col)
    emit_reshape(t_mid_probs_col, t_shape_1_4, t_mid_probs_row, [1, NUM_SLOTS])
    emit_mul(t_mid_probs_row, t_slot_mask, t_mismatch_probs)

    # Serialize buffers, tensors, op_codes, subgraph, signature_def, and root Model
    buf_offsets = [_pack_buffer(b, raw) for raw in buffers_raw]
    bufs_vec = _create_offset_vector(b, buf_offsets)

    tensor_offsets = [
        _pack_tensor(b, shape, ttype, buf_idx, name)
        for name, shape, ttype, buf_idx in tensors_spec
    ]
    tensors_vec = _create_offset_vector(b, tensor_offsets)

    sg_inputs = _create_int32_vector(b, [t_slot_emb, t_slot_mask])
    sg_outputs = _create_int32_vector(b, [t_compat_score, t_mismatch_probs])
    ops_vec = _create_offset_vector(b, ops)
    sg_name = b.CreateString("main")

    b.StartObject(5)
    b.PrependUOffsetTRelativeSlot(0, tensors_vec, 0)
    b.PrependUOffsetTRelativeSlot(1, sg_inputs, 0)
    b.PrependUOffsetTRelativeSlot(2, sg_outputs, 0)
    b.PrependUOffsetTRelativeSlot(3, ops_vec, 0)
    b.PrependUOffsetTRelativeSlot(4, sg_name, 0)
    sg_offset = b.EndObject()
    sgs_vec = _create_offset_vector(b, [sg_offset])

    opcode_offsets = [_pack_operator_code(b, code) for code in op_codes_order]
    opcodes_vec = _create_offset_vector(b, opcode_offsets)

    sig_off = _pack_signature_def(
        b,
        inputs=[("slot_embeddings", t_slot_emb), ("slot_mask", t_slot_mask)],
        outputs=[("compat_score", t_compat_score), ("mismatch_probs", t_mismatch_probs)],
        signature_key="serving_default",
        subgraph_index=0,
    )
    sigs_vec = _create_offset_vector(b, [sig_off])

    desc_off = b.CreateString(f"FitFolio VICTOR[MTL] compatibility & MID head ({D}-dim)")

    b.StartObject(8)
    b.PrependUint32Slot(0, TFLITE_SCHEMA_VERSION, 0)
    b.PrependUOffsetTRelativeSlot(1, opcodes_vec, 0)
    b.PrependUOffsetTRelativeSlot(2, sgs_vec, 0)
    b.PrependUOffsetTRelativeSlot(3, desc_off, 0)
    b.PrependUOffsetTRelativeSlot(4, bufs_vec, 0)
    b.PrependUOffsetTRelativeSlot(7, sigs_vec, 0)
    model_off = b.EndObject()

    b.Finish(model_off, file_identifier=TFLITE_FILE_IDENTIFIER)
    payload = bytes(b.Output())

    output_path.parent.mkdir(parents=True, exist_ok=True)
    output_path.write_bytes(payload)
    return payload


def _fb_read_vec_len(table: Table, field_offset: int) -> int:
    o = table.Offset(field_offset)
    return table.VectorLen(o) if o != 0 else 0


def _fb_read_table_vec(table: Table, field_offset: int) -> list[Table]:
    o = table.Offset(field_offset)
    if o == 0:
        return []
    n = table.VectorLen(o)
    base = table.Vector(o)
    out = []
    for i in range(n):
        pos = table.Indirect(base + i * 4)
        out.append(Table(table.Bytes, pos))
    return out


def _fb_read_i32_vec(table: Table, field_offset: int) -> list[int]:
    o = table.Offset(field_offset)
    if o == 0:
        return []
    n = table.VectorLen(o)
    base = table.Vector(o)
    return [table.Get(number_types.Int32Flags, base + i * 4) for i in range(n)]


def verify_tflite_model(
    tflite_path: Path,
    pytorch_model: VictorMtlHead | None,
    expected_embed_dim: int,
) -> dict[str, Any]:
    """Parses the generated .tflite FlatBuffer, validates schema v3 structure, and checks numerical parity."""
    raw = tflite_path.read_bytes()
    if len(raw) >= MAX_ASSET_BYTES:
        raise RuntimeError(f"Asset exceeds 3 MB limit: {len(raw)} bytes")
    if raw[4:8] != TFLITE_FILE_IDENTIFIER:
        raise RuntimeError(f"Missing TFL3 FlatBuffer identifier: {raw[4:8]!r}")

    root_pos = struct.unpack_from("<I", raw, 0)[0]
    model_t = Table(bytearray(raw), root_pos)
    version = model_t.Get(number_types.Uint32Flags, model_t.Offset(4) + model_t.Pos) if model_t.Offset(4) else 0
    if version != TFLITE_SCHEMA_VERSION:
        raise RuntimeError(f"Expected TFLite schema version 3, got {version}")

    op_codes_tables = _fb_read_table_vec(model_t, 6)
    subgraphs = _fb_read_table_vec(model_t, 8)
    buffers_tables = _fb_read_table_vec(model_t, 12)
    sigs = _fb_read_table_vec(model_t, 18)
    if len(subgraphs) != 1 or not buffers_tables or not sigs:
        raise RuntimeError("Invalid TFLite subgraphs/buffers/signatures structure")

    op_codes: list[int] = []
    for octbl in op_codes_tables:
        o3 = octbl.Offset(10)
        code = octbl.Get(number_types.Int32Flags, o3 + octbl.Pos) if o3 else 0
        op_codes.append(code)

    buffers: list[bytes] = []
    for bt in buffers_tables:
        o = bt.Offset(4)
        if o == 0:
            buffers.append(b"")
        else:
            n = bt.VectorLen(o)
            start = bt.Vector(o)
            buffers.append(bytes(raw[start : start + n]))
    if buffers[0] != b"":
        raise RuntimeError("Buffer[0] must be empty sentinel")

    sg = subgraphs[0]
    tensor_tables = _fb_read_table_vec(sg, 4)
    sg_inputs = _fb_read_i32_vec(sg, 6)
    sg_outputs = _fb_read_i32_vec(sg, 8)
    op_tables = _fb_read_table_vec(sg, 10)

    tensors_meta: list[tuple[str, list[int], int, int]] = []
    tensor_values: list[np.ndarray | None] = []
    for tt in tensor_tables:
        shape = _fb_read_i32_vec(tt, 4)
        o_type = tt.Offset(6)
        ttype = tt.Get(number_types.Int8Flags, o_type + tt.Pos) if o_type else TensorType.FLOAT32
        o_buf = tt.Offset(8)
        buf_idx = tt.Get(number_types.Uint32Flags, o_buf + tt.Pos) if o_buf else 0
        o_name = tt.Offset(10)
        tname = tt.String(o_name + tt.Pos).decode("utf-8") if o_name else ""
        tensors_meta.append((tname, shape, ttype, buf_idx))
        if buf_idx > 0 and buffers[buf_idx]:
            dtype = np.dtype("<f4") if ttype == TensorType.FLOAT32 else np.dtype("<i4")
            tensor_values.append(np.frombuffer(buffers[buf_idx], dtype=dtype).reshape(shape).copy())
        else:
            tensor_values.append(None)

    in0_shape = tensors_meta[sg_inputs[0]][1]
    in1_shape = tensors_meta[sg_inputs[1]][1]
    out0_shape = tensors_meta[sg_outputs[0]][1]
    out1_shape = tensors_meta[sg_outputs[1]][1]
    if in0_shape != [1, NUM_SLOTS, expected_embed_dim] or in1_shape != [1, NUM_SLOTS]:
        raise RuntimeError(f"Unexpected input shapes: {in0_shape}, {in1_shape}")
    if out0_shape != [1, 1] or out1_shape != [1, NUM_SLOTS]:
        raise RuntimeError(f"Unexpected output shapes: {out0_shape}, {out1_shape}")

    # Execute parsed TFLite FlatBuffer graph directly to confirm op semantics & numerical parity
    def eval_parsed_tflite(emb_in: np.ndarray, mask_in: np.ndarray) -> tuple[np.ndarray, np.ndarray]:
        vals = [v.copy() if v is not None else None for v in tensor_values]
        vals[sg_inputs[0]] = emb_in.astype(np.float32)
        vals[sg_inputs[1]] = mask_in.astype(np.float32)

        for ot in op_tables:
            o_op = ot.Offset(4)
            oc_idx = ot.Get(number_types.Uint32Flags, o_op + ot.Pos) if o_op else 0
            opcode = op_codes[oc_idx]
            ins = _fb_read_i32_vec(ot, 6)
            outs = _fb_read_i32_vec(ot, 8)
            o_opt_t = ot.Offset(10)
            opt_type = ot.Get(number_types.Uint8Flags, o_opt_t + ot.Pos) if o_opt_t else 0
            o_opt = ot.Offset(12)
            opt_tbl = Table(ot.Bytes, ot.Indirect(o_opt + ot.Pos)) if o_opt else None

            if opcode == BuiltinOperator.RESHAPE:
                new_shape = list(vals[ins[1]].astype(np.int64))
                vals[outs[0]] = vals[ins[0]].reshape(new_shape)
            elif opcode == BuiltinOperator.FULLY_CONNECTED:
                x = vals[ins[0]]
                w = vals[ins[1]]
                bias = vals[ins[2]]
                y = x @ w.T + bias
                act = 0
                if opt_tbl is not None and opt_type == BuiltinOptions.FullyConnectedOptions:
                    oa = opt_tbl.Offset(4)
                    act = opt_tbl.Get(number_types.Int8Flags, oa + opt_tbl.Pos) if oa else 0
                if act == ActivationFunctionType.RELU:
                    y = np.maximum(y, 0.0)
                vals[outs[0]] = y.astype(np.float32)
            elif opcode == BuiltinOperator.ADD:
                vals[outs[0]] = (vals[ins[0]] + vals[ins[1]]).astype(np.float32)
            elif opcode == BuiltinOperator.MUL:
                vals[outs[0]] = (vals[ins[0]] * vals[ins[1]]).astype(np.float32)
            elif opcode == BuiltinOperator.LOGISTIC:
                vals[outs[0]] = (1.0 / (1.0 + np.exp(-vals[ins[0]]))).astype(np.float32)
            elif opcode == BuiltinOperator.CONCATENATION:
                axis = 0
                if opt_tbl is not None and opt_type == BuiltinOptions.ConcatenationOptions:
                    oa = opt_tbl.Offset(4)
                    axis = opt_tbl.Get(number_types.Int32Flags, oa + opt_tbl.Pos) if oa else 0
                vals[outs[0]] = np.concatenate([vals[i] for i in ins], axis=axis).astype(np.float32)
            else:
                raise RuntimeError(f"Unsupported opcode during verification: {opcode}")

        return vals[sg_outputs[0]], vals[sg_outputs[1]]

    rng = np.random.default_rng(999)
    max_compat_diff = 0.0
    max_mid_diff = 0.0
    for has_layer in (True, False):
        test_emb = rng.normal(size=(1, NUM_SLOTS, expected_embed_dim)).astype(np.float32)
        for s in range(NUM_SLOTS):
            if s == 3 and not has_layer:
                test_emb[0, s] = 0.0
            else:
                test_emb[0, s] = _l2_normalize(test_emb[0, s])
        test_mask = np.array([[1.0, 1.0, 1.0, 1.0 if has_layer else 0.0]], dtype=np.float32)
        tfl_c, tfl_m = eval_parsed_tflite(test_emb, test_mask)
        if not (0.0 <= float(tfl_c[0, 0]) <= 100.0):
            raise RuntimeError(f"compat_score out of [0,100]: {tfl_c}")
        if np.any(tfl_m < 0.0) or np.any(tfl_m > 1.0):
            raise RuntimeError(f"mismatch_probs out of [0,1]: {tfl_m}")
        if not has_layer and float(tfl_m[0, 3]) != 0.0:
            raise RuntimeError(f"Absent layer mismatch must be 0.0, got {tfl_m[0, 3]}")

        if pytorch_model is not None:
            pytorch_model.eval()
            with torch.no_grad():
                pt_c, pt_m = pytorch_model(torch.from_numpy(test_emb), torch.from_numpy(test_mask))
            max_compat_diff = max(max_compat_diff, float(np.max(np.abs(tfl_c - pt_c.numpy()))))
            max_mid_diff = max(max_mid_diff, float(np.max(np.abs(tfl_m - pt_m.numpy()))))
            if max_compat_diff > 1e-4 or max_mid_diff > 1e-4:
                raise RuntimeError(
                    f"PyTorch vs TFLite parity check failed: compat_diff={max_compat_diff}, mid_diff={max_mid_diff}"
                )

    sha256 = hashlib.sha256(raw).hexdigest()
    return {
        "path": str(tflite_path),
        "size_bytes": len(raw),
        "max_allowed_bytes": MAX_ASSET_BYTES,
        "sha256": sha256,
        "schema_version": version,
        "embed_dim": expected_embed_dim,
        "tensor_count": len(tensors_meta),
        "operator_count": len(op_tables),
        "max_pytorch_compat_diff": round(max_compat_diff, 8),
        "max_pytorch_mid_diff": round(max_mid_diff, 8),
    }


def main() -> None:
    parser = argparse.ArgumentParser(description="Train & export FitFolio Phase 3 VICTOR[MTL] TFLite head.")
    parser.add_argument("--repo-root", type=Path, default=Path(__file__).resolve().parent.parent)
    parser.add_argument("--mode", choices=("synthetic", "polyvore", "shift15m"), default="synthetic")
    parser.add_argument("--dataset-dir", type=Path, default=None, help="Local dataset dir for polyvore or shift15m")
    parser.add_argument("--embed-dim", type=int, choices=(512, 768), default=768)
    parser.add_argument("--epochs", type=int, default=24)
    parser.add_argument("--batch-size", type=int, default=256)
    parser.add_argument("--lr", type=float, default=2.5e-3)
    parser.add_argument("--seed", type=int, default=42)
    parser.add_argument("--num-synthetic", type=int, default=6000)
    parser.add_argument(
        "--output",
        type=Path,
        default=None,
        help="Output .tflite path (default: <repo-root>/app/src/main/assets/victor_mtl_head.tflite)",
    )
    parser.add_argument("--verify-only", action="store_true", help="Only verify an existing .tflite output file")
    args = parser.parse_args()

    repo_root = args.repo_root.resolve()
    output_path = (args.output or (repo_root / "app" / "src" / "main" / "assets" / "victor_mtl_head.tflite")).resolve()

    if args.verify_only:
        report = verify_tflite_model(output_path, pytorch_model=None, expected_embed_dim=args.embed_dim)
        print(json.dumps({"verify": report}, indent=2))
        return

    if args.mode == "synthetic":
        x_emb, x_mask, y_compat, y_mid = build_synthetic_dataset(
            repo_root=repo_root,
            embed_dim=args.embed_dim,
            num_samples=args.num_synthetic,
            seed=args.seed,
        )
    else:
        if args.dataset_dir is None:
            raise SystemExit(f"--dataset-dir is required for --mode {args.mode}")
        x_emb, x_mask, y_compat, y_mid = load_offline_dataset(
            mode=args.mode,
            dataset_dir=args.dataset_dir.resolve(),
            embed_dim=args.embed_dim,
            seed=args.seed,
        )

    model, train_metrics = train_victor_head(
        x_emb=x_emb,
        x_mask=x_mask,
        y_compat=y_compat,
        y_mid=y_mid,
        embed_dim=args.embed_dim,
        epochs=args.epochs,
        batch_size=args.batch_size,
        lr=args.lr,
        seed=args.seed,
    )
    export_victor_to_tflite(model, output_path)
    verify_report = verify_tflite_model(output_path, pytorch_model=model, expected_embed_dim=args.embed_dim)

    print(
        json.dumps(
            {
                "mode": args.mode,
                "train_metrics": train_metrics,
                "tflite_verification": verify_report,
            },
            indent=2,
        )
    )


if __name__ == "__main__":
    main()
