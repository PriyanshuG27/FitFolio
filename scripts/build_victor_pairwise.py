"""
Train and export FitFolio's upgraded Pairwise Cross-Slot Attention + Weakest-Piece MID
compatibility head (`victor_mtl_head.tflite`) over real `Marqo/polyvore` multi-slot outfits
and FitFolio rule priors.

Input/Output TFLite Contract (`serving_default`, Schema v3 `TFL3`, < 3 MB):
  Inputs:
    - `slot_embeddings`: float32[1, 4, 768]   (TOP, BOTTOM, FOOTWEAR, LAYER)
    - `slot_mask`:       float32[1, 4]        (1.0 present, 0.0 absent)
  Outputs:
    - `compat_score`:    float32[1, 1]        (0.0 .. 100.0)
    - `mismatch_probs`:  float32[1, 4]        (0.0 .. 1.0, exact 0.0 for masked slots)
"""

from __future__ import annotations

import json
import sys
import time
from collections import defaultdict
from pathlib import Path
from typing import Any

import flatbuffers
import numpy as np
import torch
import torch.nn as nn
import torch.nn.functional as F

torch.set_num_threads(4)

SCRIPT_DIR = Path(__file__).resolve().parent
REPO_ROOT = SCRIPT_DIR.parent
sys.path.insert(0, str(SCRIPT_DIR))
import build_victor_head as bvh  # noqa: E402

CACHE_DIR = REPO_ROOT / "datasets" / "encoded_cache"
ASSETS_DIR = REPO_ROOT / "app" / "src" / "main" / "assets"
DEFAULT_OUTPUT = ASSETS_DIR / "victor_mtl_head.tflite"

SLOT_NAMES = ("TOP", "BOTTOM", "FOOTWEAR", "LAYER")
PAIRS = ((0, 1), (0, 2), (0, 3), (1, 2), (1, 3), (2, 3))

POLYVORE_CAT_TO_SLOT: dict[str, tuple[int, bool]] = {
    # (slot_idx, is_one_piece)
    **{
        c: (0, False)
        for c in (
            "Tops", "T-Shirts", "Blouses", "Sweaters", "Tank Tops", "Shirts",
            "Sweatshirts & Hoodies", "Sweatshirts", "Tunics", "Polos", "Camisoles",
            "Crop Tops", "Knitwear", "Hoodies", "Cardigan Sweaters", "Turtlenecks",
            "Long Sleeve Tops", "Short Sleeve Tops", "Sleeveless Tops", "Button-Down Shirts",
        )
    },
    **{
        c: (1, False)
        for c in (
            "Skinny Jeans", "Shorts", "Knee Length Skirts", "Pants", "Jeans", "Trousers",
            "Skirts", "Mini Skirts", "Maxi Skirts", "Leggings", "Boyfriend Jeans",
            "Bootcut Jeans", "Flare Jeans", "Straight-Leg Jeans", "Chinos",
            "Sweatpants & Joggers", "Wide-Leg Pants", "Culottes", "Denim Shorts", "Midi Skirts",
        )
    },
    **{
        c: (1, True)
        for c in (
            "Day Dresses", "Cocktail Dresses", "Dresses", "Maxi Dresses", "Mini Dresses",
            "Midi Dresses", "Jumpsuits & Rompers", "Formal Dresses", "Casual Dresses", "Gowns",
        )
    },
    **{
        c: (2, False)
        for c in (
            "Pumps", "Sandals", "Ankle Booties", "Sneakers", "Flats", "Boots", "Heels",
            "Loafers", "Wedges", "Oxfords", "Booties", "Platforms", "Slides",
            "Espadrilles", "Knee-High Boots", "Shoes", "Running Shoes", "Flat Sandals",
        )
    },
    **{
        c: (3, False)
        for c in (
            "Jackets", "Coats", "Blazers", "Cardigans", "Vests", "Outerwear",
            "Leather Jackets", "Denim Jackets", "Trench Coats", "Bomber Jackets",
            "Parkas", "Denim", "Wool Coats",
        )
    },
}


def _build_fixed_matrices(d_slot: int) -> dict[str, np.ndarray]:
    """Deterministic selector/expander matrices (out_dim, in_dim) matching TFLite FC layout."""
    slot_eye = np.eye(4, dtype=np.float32)
    pair_eye = np.eye(6, dtype=np.float32)

    mask_exp_192 = np.zeros((4 * d_slot, 4), dtype=np.float32)
    for s in range(4):
        mask_exp_192[s * d_slot : (s + 1) * d_slot, s] = 1.0

    sel_left = np.zeros((6 * d_slot, 4 * d_slot), dtype=np.float32)
    sel_right = np.zeros((6 * d_slot, 4 * d_slot), dtype=np.float32)
    sel_diff = np.zeros((6 * d_slot, 4 * d_slot), dtype=np.float32)
    sel_ml_6 = np.zeros((6, 4), dtype=np.float32)
    sel_mr_6 = np.zeros((6, 4), dtype=np.float32)
    exp_pair_288 = np.zeros((6 * d_slot, 6), dtype=np.float32)
    exp_pair_192 = np.zeros((6 * 32, 6), dtype=np.float32)

    eye_d = np.eye(d_slot, dtype=np.float32)
    for p_idx, (si, sj) in enumerate(PAIRS):
        r0, r1 = p_idx * d_slot, (p_idx + 1) * d_slot
        sel_left[r0:r1, si * d_slot : (si + 1) * d_slot] = eye_d
        sel_right[r0:r1, sj * d_slot : (sj + 1) * d_slot] = eye_d
        sel_diff[r0:r1, si * d_slot : (si + 1) * d_slot] = eye_d
        sel_diff[r0:r1, sj * d_slot : (sj + 1) * d_slot] = -eye_d
        sel_ml_6[p_idx, si] = 1.0
        sel_mr_6[p_idx, sj] = 1.0
        exp_pair_288[r0:r1, p_idx] = 1.0
        exp_pair_192[p_idx * 32 : (p_idx + 1) * 32, p_idx] = 1.0

    return {
        "slot_eye": slot_eye,
        "pair_eye": pair_eye,
        "mask_exp_192": mask_exp_192,
        "sel_left": sel_left,
        "sel_right": sel_right,
        "sel_diff": sel_diff,
        "sel_ml_6": sel_ml_6,
        "sel_mr_6": sel_mr_6,
        "exp_pair_288": exp_pair_288,
        "exp_pair_192": exp_pair_192,
    }


class VictorPairwiseMtlHead(nn.Module):
    """
    Pairwise Cross-Slot Attention + Leave-One-Out Weakest-Piece MID network.
    Uses strictly [RESHAPE, CONCATENATION, FULLY_CONNECTED, MUL, LOGISTIC] with
    identical-shape elementwise ops so PyTorch <-> TFLite Schema v3 matches < 1e-5.
    """

    D_SLOT = 48
    D_H1 = 96
    D_PAIR_H = 48
    D_PAIR_E = 32

    def __init__(self, embed_dim: int = 768, dropout: float = 0.15) -> None:
        super().__init__()
        self.embed_dim = embed_dim
        mats = _build_fixed_matrices(self.D_SLOT)
        for name, arr in mats.items():
            self.register_buffer(name, torch.from_numpy(arr))

        # Shared slot visual encoder + 4-dim slot role one-hot conditioning
        self.enc1 = nn.Linear(embed_dim + 4, self.D_H1)
        self.enc2 = nn.Linear(self.D_H1, self.D_SLOT)

        # Shared pairwise cross-slot interaction encoder + 6-dim pair type one-hot
        self.pair1 = nn.Linear(2 * self.D_SLOT + 6, self.D_PAIR_H)
        self.pair2 = nn.Linear(self.D_PAIR_H, self.D_PAIR_E)
        self.pair_gate = nn.Linear(self.D_PAIR_E, 1)

        # Multi-task global compatibility + Weakest-Piece MID heads
        joint_dim = 4 * self.D_SLOT + 6 * self.D_PAIR_E + 6 * self.D_PAIR_E + 4 + 6 + 6  # 592
        self.drop = nn.Dropout(dropout)
        self.compat1 = nn.Linear(joint_dim, 128)
        self.compat2 = nn.Linear(128, 64)
        self.compat_out = nn.Linear(64, 1)

        self.mid1 = nn.Linear(joint_dim, 96)
        self.mid_out = nn.Linear(96, 4)

    def forward_logits(
        self,
        slot_embeddings: torch.Tensor,
        slot_mask: torch.Tensor,
    ) -> tuple[torch.Tensor, torch.Tensor]:
        b_size = slot_embeddings.shape[0]
        d = self.D_SLOT

        # 1. Per-slot projection conditioned on role one-hot
        emb_4 = slot_embeddings.reshape(b_size * 4, self.embed_dim)
        slot_oh = self.slot_eye.unsqueeze(0).expand(b_size, 4, 4).reshape(b_size * 4, 4)
        enc_in = torch.cat([emb_4, slot_oh], dim=1)
        z0 = F.relu(self.enc1(enc_in))
        h0 = F.relu(self.enc2(z0))
        h_flat = h0.reshape(b_size, 4 * d)
        mask_192 = F.linear(slot_mask, self.mask_exp_192)
        h_masked = h_flat * mask_192

        # 2. All 6 pairwise cross-slot bilinear + squared-diff interactions
        p_left = F.linear(h_masked, self.sel_left)
        p_right = F.linear(h_masked, self.sel_right)
        p_diff = F.linear(h_masked, self.sel_diff)

        m_left_6 = F.linear(slot_mask, self.sel_ml_6)
        m_right_6 = F.linear(slot_mask, self.sel_mr_6)
        p_mask_6 = m_left_6 * m_right_6
        p_mask_288 = F.linear(p_mask_6, self.exp_pair_288)

        p_prod = (p_left * p_right).reshape(b_size * 6, d)
        p_sq = ((p_diff * p_diff) * p_mask_288).reshape(b_size * 6, d)
        pair_oh = self.pair_eye.unsqueeze(0).expand(b_size, 6, 6).reshape(b_size * 6, 6)

        pair_raw = torch.cat([p_prod, p_sq, pair_oh], dim=1)
        p_e1 = F.relu(self.pair1(pair_raw))
        p_e2 = F.relu(self.pair2(p_e1))
        p_mask_192 = F.linear(p_mask_6, self.exp_pair_192)
        pair_e_masked = p_e2.reshape(b_size, 6 * self.D_PAIR_E) * p_mask_192

        # 3. Pairwise attention gate
        alpha_logits = self.pair_gate(pair_e_masked.reshape(b_size * 6, self.D_PAIR_E))
        alpha_flat = torch.sigmoid(alpha_logits).reshape(b_size, 6)
        w_pair = alpha_flat * p_mask_6
        w_pair_192 = F.linear(w_pair, self.exp_pair_192)
        pair_attended = pair_e_masked * w_pair_192

        # 4. Joint heads
        joint = torch.cat(
            [h_masked, pair_e_masked, pair_attended, slot_mask, p_mask_6, w_pair],
            dim=1,
        )
        joint_reg = self.drop(joint)
        c1 = F.relu(self.compat1(joint_reg))
        c2 = F.relu(self.compat2(self.drop(c1)))
        compat_logit = self.compat_out(c2)

        m1 = F.relu(self.mid1(joint_reg))
        mid_logits = self.mid_out(m1)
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


def _l2(v: np.ndarray) -> np.ndarray:
    n = float(np.linalg.norm(v))
    return (v / max(1e-6, n)).astype(np.float32)


def load_polyvore_outfits() -> tuple[list[dict[int, np.ndarray]], dict[int, list[np.ndarray]]]:
    """Load all cached Polyvore shard .npz files, group across shards by set_id."""
    shard_paths = sorted(CACHE_DIR.glob("polyvore_shard_*.npz"))
    if not shard_paths:
        return [], {0: [], 1: [], 2: [], 3: []}

    by_set: dict[str, dict[int, tuple[np.ndarray, bool]]] = defaultdict(dict)
    pool: dict[int, list[np.ndarray]] = {0: [], 1: [], 2: [], 3: []}
    total_items = 0

    for sp in shard_paths:
        d = np.load(sp)
        embeds = d["embeds"].astype(np.float32)
        norms = np.linalg.norm(embeds, axis=1, keepdims=True)
        embeds = embeds / np.maximum(norms, 1e-6)
        sids = d["set_id"].tolist()
        cats = d["category"].tolist()
        total_items += len(embeds)
        for emb, sid, cat in zip(embeds, sids, cats):
            mapped = POLYVORE_CAT_TO_SLOT.get(str(cat))
            if mapped is None:
                continue
            slot_idx, is_one_piece = mapped
            pool[slot_idx].append(emb)
            cur = by_set[str(sid)].get(slot_idx)
            # Prefer regular pants/skirts over one-piece dresses when an outfit also has a separate TOP
            if cur is None or (cur[1] and not is_one_piece):
                by_set[str(sid)][slot_idx] = (emb, is_one_piece)

    outfits: list[dict[int, np.ndarray]] = []
    for slot_map in by_set.values():
        cleaned: dict[int, np.ndarray] = {}
        # Drop TOP if outfit's BOTTOM slot is actually a dress/jumpsuit & no separate bottom exists, OR skip ambiguous dress+top
        for s_idx, (emb, _is_op) in slot_map.items():
            cleaned[s_idx] = emb
        if len(cleaned) >= 2:
            outfits.append(cleaned)

    print(
        f"Loaded {len(shard_paths)} Polyvore shards ({total_items} items) -> {len(outfits)} multi-slot outfits "
        f"(pools: TOP={len(pool[0])}, BOT={len(pool[1])}, FOOT={len(pool[2])}, LAYER={len(pool[3])})",
        flush=True,
    )
    return outfits, pool


def build_split_examples(
    outfits: list[dict[int, np.ndarray]],
    split_pool: dict[int, np.ndarray],
    seed: int,
    neg_per_pos: int = 2,
    subset_aug: bool = True,
) -> tuple[np.ndarray, np.ndarray, np.ndarray, np.ndarray, np.ndarray, list[tuple[dict[int, np.ndarray], int, np.ndarray]]]:
    """
    Create balanced positive, subset positive, clean FITB single-slot negatives (filtering >0.82 cosine
    near-duplicates), and multi-slot mismatch negatives for one disjoint split.
    Also emits clean 4-way FITB test bundles for benchmark evaluation.
    """
    rng = np.random.default_rng(seed)
    x_e, x_m, y_c, y_mid, weights = [], [], [], [], []
    fitb_tasks: list[tuple[dict[int, np.ndarray], int, np.ndarray]] = []

    def sample_distinct(slot_idx: int, orig_emb: np.ndarray, k: int) -> list[np.ndarray]:
        candidates = split_pool[slot_idx]
        picked: list[np.ndarray] = []
        tries = 0
        while len(picked) < k and tries < k * 12 and len(candidates) > 0:
            tries += 1
            cand = candidates[int(rng.integers(0, len(candidates)))]
            if float(np.dot(cand, orig_emb)) < 0.80:
                picked.append(cand)
        while len(picked) < k and len(candidates) > 0:
            picked.append(candidates[int(rng.integers(0, len(candidates)))])
        return picked

    def pack(slot_dict: dict[int, np.ndarray], compat: float, mismatches: list[int], w: float = 1.0) -> None:
        e = np.zeros((4, 768), dtype=np.float32)
        m = np.zeros((4,), dtype=np.float32)
        mid = np.zeros((4,), dtype=np.float32)
        for s_idx, vec in slot_dict.items():
            e[s_idx] = vec
            m[s_idx] = 1.0
        for s_idx in mismatches:
            if s_idx in slot_dict:
                mid[s_idx] = 1.0
        x_e.append(e)
        x_m.append(m)
        y_c.append([compat])
        y_mid.append(mid)
        weights.append(w)

    for outfit in outfits:
        slots = sorted(outfit.keys())
        # Full positive
        pack(outfit, 1.0, [], 1.0)

        # Subset positive (remove LAYER or one slot if >= 3 slots) for missing-slot robustness
        if subset_aug and len(slots) >= 3:
            drop_slot = 3 if 3 in outfit else int(slots[int(rng.integers(0, len(slots)))])
            sub = {k: v for k, v in outfit.items() if k != drop_slot}
            pack(sub, 1.0, [], 0.85)

        # Single-slot FITB negatives (explicit weakest-piece MID target!)
        for n_idx in range(neg_per_pos):
            corrupt_slot = int(slots[int(rng.integers(0, len(slots)))])
            if len(split_pool[corrupt_slot]) == 0:
                continue
            decoys = sample_distinct(corrupt_slot, outfit[corrupt_slot], 1)
            if not decoys:
                continue
            neg = dict(outfit)
            neg[corrupt_slot] = decoys[0]
            pack(neg, 0.0, [corrupt_slot], 1.0)

            # Build 4-choice FITB task once per outfit
            if n_idx == 0 and len(split_pool[corrupt_slot]) >= 3:
                d3 = sample_distinct(corrupt_slot, outfit[corrupt_slot], 3)
                if len(d3) == 3:
                    fitb_tasks.append((outfit, corrupt_slot, np.stack(d3, axis=0)))

        # Multi-slot random clash negative (2 slots swapped on >= 3-slot outfits)
        if len(slots) >= 3:
            s_pair = rng.choice(slots, size=2, replace=False).tolist()
            neg2 = dict(outfit)
            bad_s = []
            for s in s_pair:
                if len(split_pool[s]) > 0:
                    neg2[s] = sample_distinct(s, outfit[s], 1)[0]
                    bad_s.append(int(s))
            if bad_s:
                pack(neg2, 0.0, bad_s, 0.85)

    return (
        np.stack(x_e, axis=0),
        np.stack(x_m, axis=0),
        np.asarray(y_c, dtype=np.float32),
        np.stack(y_mid, axis=0),
        np.asarray(weights, dtype=np.float32),
        fitb_tasks,
    )


def compute_roc_auc(y_true: np.ndarray, y_score: np.ndarray) -> float:
    order = np.argsort(-y_score)
    y_sorted = y_true[order]
    n_pos = float((y_sorted > 0.5).sum())
    n_neg = float((y_sorted <= 0.5).sum())
    if n_pos == 0.0 or n_neg == 0.0:
        return 0.5
    tps = np.cumsum(y_sorted > 0.5)
    fps = np.cumsum(y_sorted <= 0.5)
    tpr = np.concatenate([[0.0], tps / n_pos])
    fpr = np.concatenate([[0.0], fps / n_neg])
    return float(np.trapezoid(tpr, fpr))


@torch.no_grad()
def evaluate_split(
    model: VictorPairwiseMtlHead,
    x_e: np.ndarray,
    x_m: np.ndarray,
    y_c: np.ndarray,
    y_mid: np.ndarray,
    fitb_tasks: list[tuple[dict[int, np.ndarray], int, np.ndarray]],
) -> dict[str, float]:
    model.eval()
    scores_all, mids_all = [], []
    for i in range(0, len(x_e), 512):
        be = torch.from_numpy(x_e[i : i + 512])
        bm = torch.from_numpy(x_m[i : i + 512])
        sc, md = model(be, bm)
        scores_all.append(sc.squeeze(1).numpy() / 100.0)
        mids_all.append(md.numpy())
    probs = np.concatenate(scores_all)
    mids = np.concatenate(mids_all)
    yt = y_c.squeeze(1)

    auc = compute_roc_auc(yt, probs)
    acc = float(((probs >= 0.5).astype(np.float32) == yt).mean())

    # Weakest-piece MID Top-1 Accuracy on single-slot negative outfits (exactly one active slot == 1.0)
    single_mask = (y_mid.sum(axis=1) == 1.0) & (yt < 0.5)
    if single_mask.any():
        true_bad = np.argmax(y_mid[single_mask], axis=1)
        masked_mids = mids[single_mask] * x_m[single_mask] - (1.0 - x_m[single_mask]) * 1e3
        pred_bad = np.argmax(masked_mids, axis=1)
        mid_top1 = float((pred_bad == true_bad).mean())
    else:
        mid_top1 = 0.0

    # 4-way Polyvore FITB Accuracy
    fitb_correct = 0
    fitb_total = len(fitb_tasks)
    if fitb_total > 0:
        batch_e = np.zeros((fitb_total * 4, 4, 768), dtype=np.float32)
        batch_m = np.zeros((fitb_total * 4, 4), dtype=np.float32)
        for ti, (outfit, target_slot, decoys) in enumerate(fitb_tasks):
            base_e = np.zeros((4, 768), dtype=np.float32)
            base_m = np.zeros((4,), dtype=np.float32)
            for s, v in outfit.items():
                base_e[s] = v
                base_m[s] = 1.0
            batch_e[ti * 4 + 0] = base_e
            batch_m[ti * 4 + 0] = base_m
            for di in range(3):
                cand_e = base_e.copy()
                cand_e[target_slot] = decoys[di]
                batch_e[ti * 4 + 1 + di] = cand_e
                batch_m[ti * 4 + 1 + di] = base_m
        fitb_scores = []
        for i in range(0, len(batch_e), 512):
            sc, _ = model(torch.from_numpy(batch_e[i : i + 512]), torch.from_numpy(batch_m[i : i + 512]))
            fitb_scores.append(sc.squeeze(1).numpy())
        fs = np.concatenate(fitb_scores).reshape(fitb_total, 4)
        fitb_correct = int((np.argmax(fs, axis=1) == 0).sum())

    return {
        "auc": auc,
        "compat_acc": acc,
        "mid_top1": mid_top1,
        "fitb_acc": float(fitb_correct / max(1, fitb_total)),
        "fitb_n": float(fitb_total),
    }


def export_pairwise_tflite(model: VictorPairwiseMtlHead, output_path: Path) -> bytes:
    """
    Pure-Python Schema v3 (`TFL3`) FlatBuffer exporter using strictly
    [FULLY_CONNECTED, MUL, RESHAPE, CONCATENATION, LOGISTIC].
    """
    model.eval()
    sd = {k: v.detach().cpu().numpy().astype(np.float32) for k, v in model.state_dict().items()}
    b = flatbuffers.Builder(1024 * 256)

    buffers_data: list[bytes] = [b""]

    def add_buf(arr: np.ndarray | None, dtype: str = "<f4") -> int:
        if arr is None:
            buffers_data.append(b"")
        else:
            buffers_data.append(np.ascontiguousarray(arr, dtype=dtype).tobytes())
        return len(buffers_data) - 1

    # Op code indices
    op_codes_order = [
        bvh.BuiltinOperator.FULLY_CONNECTED,  # 0
        bvh.BuiltinOperator.MUL,              # 1
        bvh.BuiltinOperator.RESHAPE,          # 2
        bvh.BuiltinOperator.CONCATENATION,    # 3
        bvh.BuiltinOperator.LOGISTIC,         # 4
    ]
    OP_FC, OP_MUL, OP_RESHAPE, OP_CONCAT, OP_SIGMOID = 0, 1, 2, 3, 4

    tensors_spec: list[tuple[str, list[int], int, int]] = [
        ("slot_embeddings", [1, 4, model.embed_dim], bvh.TensorType.FLOAT32, add_buf(None)),
        ("slot_mask", [1, 4], bvh.TensorType.FLOAT32, add_buf(None)),
    ]
    t_emb, t_mask = 0, 1

    def const_f(name: str, arr: np.ndarray) -> int:
        idx = len(tensors_spec)
        tensors_spec.append((name, list(arr.shape), bvh.TensorType.FLOAT32, add_buf(arr, "<f4")))
        return idx

    def const_i(name: str, shp: list[int]) -> int:
        arr = np.asarray(shp, dtype=np.int32)
        idx = len(tensors_spec)
        tensors_spec.append((name, list(arr.shape), bvh.TensorType.INT32, add_buf(arr, "<i4")))
        return idx

    def act(name: str, shp: list[int]) -> int:
        idx = len(tensors_spec)
        tensors_spec.append((name, shp, bvh.TensorType.FLOAT32, add_buf(None)))
        return idx

    ops: list[int] = []

    def op_reshape(in_t: int, shp: list[int], name: str) -> int:
        s_t = const_i(f"{name}_shp", shp)
        out_t = act(name, shp)
        ops.append(
            bvh._pack_operator(
                b, OP_RESHAPE, [in_t, s_t], [out_t],
                bvh.BuiltinOptions.ReshapeOptions, bvh._pack_reshape_options(b, shp),
            )
        )
        return out_t

    def op_fc(
        in_t: int,
        w_np: np.ndarray,
        b_np: np.ndarray | None,
        activation: int,
        out_rows: int,
        name: str,
    ) -> int:
        w_t = const_f(f"{name}_w", w_np)
        if b_np is None:
            b_np = np.zeros((w_np.shape[0],), dtype=np.float32)
        b_t = const_f(f"{name}_b", b_np)
        out_t = act(name, [out_rows, int(w_np.shape[0])])
        ops.append(
            bvh._pack_operator(
                b, OP_FC, [in_t, w_t, b_t], [out_t],
                bvh.BuiltinOptions.FullyConnectedOptions, bvh._pack_fc_options(b, activation),
            )
        )
        return out_t

    def op_concat(in_ts: list[int], axis: int, out_shp: list[int], name: str) -> int:
        out_t = act(name, out_shp)
        ops.append(
            bvh._pack_operator(
                b, OP_CONCAT, in_ts, [out_t],
                bvh.BuiltinOptions.ConcatenationOptions, bvh._pack_concat_options(b, axis),
            )
        )
        return out_t

    def op_mul(a_t: int, b_t: int, out_shp: list[int], name: str) -> int:
        out_t = act(name, out_shp)
        ops.append(
            bvh._pack_operator(
                b, OP_MUL, [a_t, b_t], [out_t],
                bvh.BuiltinOptions.MulOptions, bvh._pack_activation_options(b, bvh.ActivationFunctionType.NONE),
            )
        )
        return out_t

    def op_sigmoid(in_t: int, out_shp: list[int], name: str) -> int:
        out_t = act(name, out_shp)
        ops.append(bvh._pack_operator(b, OP_SIGMOID, [in_t], [out_t]))
        return out_t

    RELU = bvh.ActivationFunctionType.RELU
    NONE_ACT = bvh.ActivationFunctionType.NONE
    d = model.D_SLOT

    # 1. Shared slot encoder + role one-hot
    emb_4 = op_reshape(t_emb, [4, model.embed_dim], "emb_4")
    slot_oh_t = const_f("slot_oh", sd["slot_eye"])
    enc_in = op_concat([emb_4, slot_oh_t], axis=1, out_shp=[4, model.embed_dim + 4], name="enc_in")
    z0 = op_fc(enc_in, sd["enc1.weight"], sd["enc1.bias"], RELU, 4, "enc1")
    h0 = op_fc(z0, sd["enc2.weight"], sd["enc2.bias"], RELU, 4, "enc2")
    h_flat = op_reshape(h0, [1, 4 * d], "h_flat")
    mask_192 = op_fc(t_mask, sd["mask_exp_192"], None, NONE_ACT, 1, "mask_192")
    h_masked = op_mul(h_flat, mask_192, [1, 4 * d], "h_masked")

    # 2. Pairwise cross-slot interactions
    p_left = op_fc(h_masked, sd["sel_left"], None, NONE_ACT, 1, "p_left")
    p_right = op_fc(h_masked, sd["sel_right"], None, NONE_ACT, 1, "p_right")
    p_diff = op_fc(h_masked, sd["sel_diff"], None, NONE_ACT, 1, "p_diff")

    m_l6 = op_fc(t_mask, sd["sel_ml_6"], None, NONE_ACT, 1, "m_l6")
    m_r6 = op_fc(t_mask, sd["sel_mr_6"], None, NONE_ACT, 1, "m_r6")
    p_mask_6 = op_mul(m_l6, m_r6, [1, 6], "p_mask_6")
    p_mask_288 = op_fc(p_mask_6, sd["exp_pair_288"], None, NONE_ACT, 1, "p_mask_288")

    p_prod_flat = op_mul(p_left, p_right, [1, 6 * d], "p_prod_flat")
    p_sq_raw = op_mul(p_diff, p_diff, [1, 6 * d], "p_sq_raw")
    p_sq_flat = op_mul(p_sq_raw, p_mask_288, [1, 6 * d], "p_sq_flat")

    p_prod_6 = op_reshape(p_prod_flat, [6, d], "p_prod_6")
    p_sq_6 = op_reshape(p_sq_flat, [6, d], "p_sq_6")
    pair_oh_t = const_f("pair_oh", sd["pair_eye"])
    pair_raw = op_concat([p_prod_6, p_sq_6, pair_oh_t], axis=1, out_shp=[6, 2 * d + 6], name="pair_raw")

    p_e1 = op_fc(pair_raw, sd["pair1.weight"], sd["pair1.bias"], RELU, 6, "pair1")
    p_e2 = op_fc(p_e1, sd["pair2.weight"], sd["pair2.bias"], RELU, 6, "pair2")
    p_e2_flat = op_reshape(p_e2, [1, 6 * model.D_PAIR_E], "p_e2_flat")
    p_mask_192 = op_fc(p_mask_6, sd["exp_pair_192"], None, NONE_ACT, 1, "p_mask_192")
    pair_e_masked = op_mul(p_e2_flat, p_mask_192, [1, 6 * model.D_PAIR_E], "pair_e_masked")

    # 3. Pairwise attention gate
    pair_e_6 = op_reshape(pair_e_masked, [6, model.D_PAIR_E], "pair_e_6")
    alpha_logits = op_fc(pair_e_6, sd["pair_gate.weight"], sd["pair_gate.bias"], NONE_ACT, 6, "pair_gate")
    alpha_sig = op_sigmoid(alpha_logits, [6, 1], "alpha_sig")
    alpha_flat = op_reshape(alpha_sig, [1, 6], "alpha_flat")
    w_pair = op_mul(alpha_flat, p_mask_6, [1, 6], "w_pair")
    w_pair_192 = op_fc(w_pair, sd["exp_pair_192"], None, NONE_ACT, 1, "w_pair_192")
    pair_attended = op_mul(pair_e_masked, w_pair_192, [1, 6 * model.D_PAIR_E], "pair_attended")

    # 4. Global compatibility + Weakest-Piece MID heads
    joint_dim = 4 * d + 6 * model.D_PAIR_E + 6 * model.D_PAIR_E + 4 + 6 + 6
    joint = op_concat(
        [h_masked, pair_e_masked, pair_attended, t_mask, p_mask_6, w_pair],
        axis=1,
        out_shp=[1, joint_dim],
        name="joint",
    )

    c1 = op_fc(joint, sd["compat1.weight"], sd["compat1.bias"], RELU, 1, "compat1")
    c2 = op_fc(c1, sd["compat2.weight"], sd["compat2.bias"], RELU, 1, "compat2")
    c_logit = op_fc(c2, sd["compat_out.weight"], sd["compat_out.bias"], NONE_ACT, 1, "compat_logit")
    c_prob = op_sigmoid(c_logit, [1, 1], "compat_prob")
    const_100 = const_f("scale_100", np.array([[100.0]], dtype=np.float32))
    t_compat_score = op_mul(c_prob, const_100, [1, 1], "compat_score")

    m1 = op_fc(joint, sd["mid1.weight"], sd["mid1.bias"], RELU, 1, "mid1")
    m_logit = op_fc(m1, sd["mid_out.weight"], sd["mid_out.bias"], NONE_ACT, 1, "mid_logit")
    m_prob = op_sigmoid(m_logit, [1, 4], "mid_prob")
    t_mismatch_probs = op_mul(m_prob, t_mask, [1, 4], "mismatch_probs")

    bufs_vec = bvh._create_offset_vector(b, [bvh._pack_buffer(b, raw) for raw in buffers_data])
    tensors_vec = bvh._create_offset_vector(
        b, [bvh._pack_tensor(b, shp, tt, bi, nm) for nm, shp, tt, bi in tensors_spec]
    )
    sg_in = bvh._create_int32_vector(b, [t_emb, t_mask])
    sg_out = bvh._create_int32_vector(b, [t_compat_score, t_mismatch_probs])
    ops_vec = bvh._create_offset_vector(b, ops)
    sg_name = b.CreateString("main")

    b.StartObject(5)
    b.PrependUOffsetTRelativeSlot(0, tensors_vec, 0)
    b.PrependUOffsetTRelativeSlot(1, sg_in, 0)
    b.PrependUOffsetTRelativeSlot(2, sg_out, 0)
    b.PrependUOffsetTRelativeSlot(3, ops_vec, 0)
    b.PrependUOffsetTRelativeSlot(4, sg_name, 0)
    sg_off = b.EndObject()
    sgs_vec = bvh._create_offset_vector(b, [sg_off])

    opcodes_vec = bvh._create_offset_vector(b, [bvh._pack_operator_code(b, c) for c in op_codes_order])
    sig_off = bvh._pack_signature_def(
        b,
        inputs=[("slot_embeddings", t_emb), ("slot_mask", t_mask)],
        outputs=[("compat_score", t_compat_score), ("mismatch_probs", t_mismatch_probs)],
        signature_key="serving_default",
        subgraph_index=0,
    )
    sigs_vec = bvh._create_offset_vector(b, [sig_off])
    desc_off = b.CreateString("FitFolio VICTOR Pairwise Cross-Slot Attention + Weakest-Piece MID (Polyvore)")

    b.StartObject(8)
    b.PrependUint32Slot(0, bvh.TFLITE_SCHEMA_VERSION, 0)
    b.PrependUOffsetTRelativeSlot(1, opcodes_vec, 0)
    b.PrependUOffsetTRelativeSlot(2, sgs_vec, 0)
    b.PrependUOffsetTRelativeSlot(3, desc_off, 0)
    b.PrependUOffsetTRelativeSlot(4, bufs_vec, 0)
    b.PrependUOffsetTRelativeSlot(7, sigs_vec, 0)
    model_off = b.EndObject()
    b.Finish(model_off, file_identifier=bvh.TFLITE_FILE_IDENTIFIER)
    payload = bytes(b.Output())
    output_path.parent.mkdir(parents=True, exist_ok=True)
    output_path.write_bytes(payload)
    return payload


def main() -> None:
    t0 = time.perf_counter()
    outfits, _ = load_polyvore_outfits()
    if len(outfits) < 200:
        raise RuntimeError(f"Expected >= 200 Polyvore outfits, found {len(outfits)}")

    # Strict set-disjoint 80 / 10 / 10 split
    rng = np.random.default_rng(42)
    perm = rng.permutation(len(outfits))
    n_val = max(100, int(0.10 * len(outfits)))
    n_test = max(100, int(0.10 * len(outfits)))
    val_outfits = [outfits[i] for i in perm[:n_val]]
    test_outfits = [outfits[i] for i in perm[n_val : n_val + n_test]]
    tr_outfits = [outfits[i] for i in perm[n_val + n_test :]]

    def pool_from(subset: list[dict[int, np.ndarray]]) -> dict[int, np.ndarray]:
        p: dict[int, list[np.ndarray]] = {0: [], 1: [], 2: [], 3: []}
        for o in subset:
            for s, v in o.items():
                p[s].append(v)
        return {s: np.stack(vs, axis=0) if vs else np.zeros((0, 768), dtype=np.float32) for s, vs in p.items()}

    tr_e, tr_m, tr_c, tr_mid, tr_w, _ = build_split_examples(tr_outfits, pool_from(tr_outfits), seed=11, neg_per_pos=2, subset_aug=True)
    va_e, va_m, va_c, va_mid, va_w, va_fitb = build_split_examples(val_outfits, pool_from(val_outfits), seed=22, neg_per_pos=1, subset_aug=False)
    te_e, te_m, te_c, te_mid, te_w, te_fitb = build_split_examples(test_outfits, pool_from(test_outfits), seed=33, neg_per_pos=1, subset_aug=False)

    # Blend FitFolio domain rules synthetic prior (weight 0.30) so rule constraints remain respected
    syn_e, syn_m, syn_c, syn_mid = bvh.build_synthetic_dataset(REPO_ROOT, 768, num_samples=6000, seed=101)
    syn_perm = rng.permutation(len(syn_e))
    s_n_val = int(0.15 * len(syn_e))
    syn_va_idx, syn_tr_idx = syn_perm[:s_n_val], syn_perm[s_n_val:]

    X_e_tr = np.concatenate([tr_e, syn_e[syn_tr_idx]], axis=0)
    X_m_tr = np.concatenate([tr_m, syn_m[syn_tr_idx]], axis=0)
    Y_c_tr = np.concatenate([tr_c, syn_c[syn_tr_idx]], axis=0)
    Y_mid_tr = np.concatenate([tr_mid, syn_mid[syn_tr_idx]], axis=0)
    W_tr = np.concatenate([tr_w, np.full((len(syn_tr_idx),), 0.30, dtype=np.float32)], axis=0)

    print(
        f"Train={len(X_e_tr)} (Poly={len(tr_e)}, Syn={len(syn_tr_idx)}) | "
        f"PolyVal={len(va_e)} (FITB={len(va_fitb)}) | PolyTest={len(te_e)} (FITB={len(te_fitb)})",
        flush=True,
    )

    torch.manual_seed(42)
    model = VictorPairwiseMtlHead(embed_dim=768, dropout=0.15)
    opt = torch.optim.AdamW(model.parameters(), lr=1.5e-3, weight_decay=5e-4)
    epochs = 28
    sched = torch.optim.lr_scheduler.CosineAnnealingLR(opt, T_max=epochs)

    te_emb = torch.from_numpy(X_e_tr)
    te_msk = torch.from_numpy(X_m_tr)
    ty_c = torch.from_numpy(Y_c_tr)
    ty_m = torch.from_numpy(Y_mid_tr)
    tw = torch.from_numpy(W_tr)

    best_score = -1.0
    best_state: dict[str, torch.Tensor] | None = None
    batch = 256

    for epoch in range(epochs):
        model.train()
        order = torch.randperm(len(te_emb))
        for start in range(0, len(order), batch):
            idx = order[start : start + batch]
            be = te_emb[idx].clone()
            bm = te_msk[idx]
            # Mild unit-sphere embedding jitter for out-of-domain robustness
            noise = torch.randn_like(be) * 0.015
            be = F.normalize(be + noise, dim=2) * bm.unsqueeze(2)
            bw = tw[idx]

            c_logit, m_logits = model.forward_logits(be, bm)
            loss_c = (F.binary_cross_entropy_with_logits(c_logit, ty_c[idx], reduction="none").squeeze(1) * bw).mean()
            # Masked per-slot BCE weighted up slightly for negatives
            pos_neg_m = 1.0 + 1.5 * ty_m[idx]
            loss_m_elem = F.binary_cross_entropy_with_logits(m_logits, ty_m[idx], weight=pos_neg_m, reduction="none") * bm
            loss_m = ((loss_m_elem.sum(dim=1) / torch.clamp(bm.sum(dim=1), min=1.0)) * bw).mean()

            loss = loss_c + 1.25 * loss_m
            opt.zero_grad()
            loss.backward()
            torch.nn.utils.clip_grad_norm_(model.parameters(), 2.0)
            opt.step()
        sched.step()

        if epoch == 0 or (epoch + 1) % 2 == 0 or epoch == epochs - 1:
            vm = evaluate_split(model, va_e, va_m, va_c, va_mid, va_fitb)
            sel = 0.45 * vm["auc"] + 0.35 * vm["fitb_acc"] + 0.20 * vm["mid_top1"]
            print(
                f"Epoch {epoch+1:2d} ({time.perf_counter()-t0:.1f}s) | Val AUC={vm['auc']:.4f} Acc={vm['compat_acc']:.4f} "
                f"FITB={vm['fitb_acc']:.4f} MID_Top1={vm['mid_top1']:.4f}",
                flush=True,
            )
            if sel > best_score:
                best_score = sel
                best_state = {k: v.detach().cpu().clone() for k, v in model.state_dict().items()}

    if best_state is not None:
        model.load_state_dict(best_state)

    test_metrics = evaluate_split(model, te_e, te_m, te_c, te_mid, te_fitb)
    syn_metrics = evaluate_split(model, syn_e[syn_va_idx], syn_m[syn_va_idx], syn_c[syn_va_idx], syn_mid[syn_va_idx], [])
    print(
        f"FINAL Polyvore Test -> AUC={test_metrics['auc']:.4f}, Acc={test_metrics['compat_acc']:.4f}, "
        f"FITB_4way={test_metrics['fitb_acc']:.4f} (n={int(test_metrics['fitb_n'])}), MID_Top1={test_metrics['mid_top1']:.4f}",
        flush=True,
    )
    print(
        f"FINAL Synthetic Rule Val -> AUC={syn_metrics['auc']:.4f}, Acc={syn_metrics['compat_acc']:.4f}, MID_Top1={syn_metrics['mid_top1']:.4f}",
        flush=True,
    )

    payload = export_pairwise_tflite(model, DEFAULT_OUTPUT)
    meta = bvh.verify_tflite_model(DEFAULT_OUTPUT, model, 768)
    print("TFLite Verification:", json.dumps(meta, indent=2), flush=True)
    print(f"Completed in {time.perf_counter() - t0:.1f}s ({len(payload)/1024:.1f} KB)", flush=True)


if __name__ == "__main__":
    main()
