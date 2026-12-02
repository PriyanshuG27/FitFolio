"""
Train and export FitFolio's supervised Multi-Task Vision Classifier (`garment_tagger_mtl.tflite`)
over L2-normalized 768-dim `Marqo-FashionSigLIP` embeddings + 3 continuous cutout visual descriptors
(`aspect_ratio/2`, `chroma_std*4`, `high_freq_lum*8`), predicting:
  - 30 FitFolio subcategories (matching `fashion_prompts_manifest.json` index order)
  - 3 patterns (`SOLID`, `SUBTLE`, `BUSY`)
  - 10 fabrics (`COTTON_KNIT` .. `LEATHER_DRESS`)
  - 4 fits (`SLIM`, `REGULAR`, `RELAXED_OVERSIZED`, `ATHLETIC`)

Uses real worn-garment crops (`Fashionpedia` val), retail studio photos (`ashraq/fashion-product-images-small`),
any cached `Marqo/polyvore` items, and the 144 `FFP2` text-prompt anchors.
Evaluates held-out accuracy vs zero-shot FFP2 before exporting Schema v3 `TFL3` FlatBuffer (< 2 MB).
"""

from __future__ import annotations

import json
import struct
import sys
from pathlib import Path
from typing import Any

import flatbuffers
import numpy as np
import torch
import torch.nn as nn
import torch.nn.functional as F

SCRIPT_DIR = Path(__file__).resolve().parent
REPO_ROOT = SCRIPT_DIR.parent
sys.path.insert(0, str(SCRIPT_DIR))
import build_victor_head as bvh  # noqa: E402

CACHE_DIR = REPO_ROOT / "datasets" / "encoded_cache"
ASSETS_DIR = REPO_ROOT / "app" / "src" / "main" / "assets"
OUTPUT_TFLITE = ASSETS_DIR / "garment_tagger_mtl.tflite"

# Legal FitFolio subcategories per Ashraq articleType
ASHRAQ_TO_LEGAL_SUBCATS: dict[str, list[str]] = {
    "Tshirts": ["Solid Crewneck Tee", "Oversized/Boxy Tee", "Gym Tee / Tank", "Polo", "Striped Shirt"],
    "Shirts": ["Casual Solid Shirt", "Striped Shirt", "Checked/Flannel Shirt", "Overshirt/Shacket"],
    "Tops": ["Solid Crewneck Tee", "Oversized/Boxy Tee", "Casual Solid Shirt", "Striped Shirt", "Gym Tee / Tank"],
    "Sweaters": ["Knit Pullover", "Sweatshirt"],
    "Sweatshirts": ["Pullover Hoodie", "Zip Hoodie", "Sweatshirt"],
    "Jackets": ["Overshirt/Shacket", "Denim Jacket", "Bomber/Puffer", "Wool/Structured Jacket"],
    "Jeans": ["Straight/Slim Jeans", "Baggy Jeans"],
    "Trousers": ["Straight-Fit Trousers", "Baggy Trousers", "Korean Pleated Pants", "Cargo Pants"],
    "Track Pants": ["Joggers/Track Pants"],
    "Lounge Pants": ["Joggers/Track Pants", "Baggy Trousers"],
    "Shorts": ["Shorts"],
    "Lounge Shorts": ["Shorts"],
    "Leggings": ["Joggers/Track Pants"],
    "Tracksuits": ["Joggers/Track Pants", "Sweatshirt"],
    "Casual Shoes": ["Minimalist Sneaker", "Two-Tone Sneaker", "Chunky Sneaker", "Chelsea/Leather Boots", "Loafers"],
    "Sports Shoes": ["Running/Sports Shoes", "Chunky Sneaker", "Two-Tone Sneaker"],
    "Formal Shoes": ["Loafers", "Chelsea/Leather Boots"],
    "Booties": ["Chelsea/Leather Boots"],
    "Flip Flops": ["Slides/Sandals"],
    "Sandals": ["Slides/Sandals"],
    "Sports Sandals": ["Slides/Sandals"],
    "Flats": ["Loafers", "Slides/Sandals"],
}

FP_CAT_TO_LEGAL_SUBCATS: dict[int, list[str]] = {
    0: ["Casual Solid Shirt", "Striped Shirt", "Checked/Flannel Shirt", "Polo"],  # shirt, blouse
    1: ["Solid Crewneck Tee", "Oversized/Boxy Tee", "Gym Tee / Tank", "Pullover Hoodie", "Zip Hoodie", "Sweatshirt"],
    2: ["Knit Pullover", "Sweatshirt"],  # sweater
    3: ["Knit Pullover", "Overshirt/Shacket"],  # cardigan
    4: ["Overshirt/Shacket", "Denim Jacket", "Bomber/Puffer", "Wool/Structured Jacket"],  # jacket
    5: ["Wool/Structured Jacket", "Bomber/Puffer"],  # coat
    6: ["Straight-Fit Trousers", "Baggy Trousers", "Korean Pleated Pants", "Straight/Slim Jeans", "Baggy Jeans", "Cargo Pants", "Joggers/Track Pants"],  # pants
    7: ["Shorts"],  # shorts
    11: ["Minimalist Sneaker", "Two-Tone Sneaker", "Chunky Sneaker", "Running/Sports Shoes", "Chelsea/Leather Boots", "Loafers", "Slides/Sandals"],  # shoe
}


def load_ffp2_bank() -> tuple[dict[str, Any], np.ndarray]:
    manifest = json.loads((ASSETS_DIR / "fashion_prompts_manifest.json").read_text(encoding="utf-8"))
    raw = (ASSETS_DIR / "fashion_prompts_fp16.bin").read_bytes()
    magic, version, num_prompts, dim = struct.unpack_from("<4sIII", raw, 0)
    assert magic == b"FFP2" and version == 1 and dim == 768
    mat = np.frombuffer(raw[16:], dtype=np.float16).astype(np.float32).reshape(num_prompts, dim)
    norms = np.linalg.norm(mat, axis=1, keepdims=True)
    mat = mat / np.maximum(norms, 1e-6)
    return manifest, mat


def score_ffp2_axes(
    embeds: np.ndarray,
    manifest: dict[str, Any],
    prompt_mat: np.ndarray,
) -> tuple[dict[str, np.ndarray], np.ndarray]:
    row_scores = embeds @ prompt_mat.T  # (N, 144)
    out: dict[str, np.ndarray] = {}
    centroids = {}
    for axis in ("subcategory", "pattern", "fabric", "fit"):
        labels = manifest["axes"][axis]["labels"]
        scores = np.zeros((embeds.shape[0], len(labels)), dtype=np.float32)
        c_list = []
        for idx, grp in enumerate(labels):
            r_idx = grp["row_indices"]
            c = prompt_mat[r_idx].mean(axis=0)
            c = c / max(1e-6, float(np.linalg.norm(c)))
            c_list.append(c)
            c_dot = embeds @ c
            r_max = row_scores[:, r_idx].max(axis=1)
            scores[:, idx] = 0.65 * c_dot + 0.35 * r_max
        out[axis] = scores
        centroids[axis] = np.stack(c_list, axis=0)
    return out, row_scores


def norm_visual(v3: np.ndarray) -> np.ndarray:
    out = np.empty_like(v3, dtype=np.float32)
    out[:, 0] = np.clip(v3[:, 0], 0.2, 4.0) / 2.0
    out[:, 1] = np.clip(v3[:, 1], 0.0, 0.25) * 4.0
    out[:, 2] = np.clip(v3[:, 2], 0.0, 0.25) * 8.0
    return out


class GarmentTaggerMtl(nn.Module):
    def __init__(self, in_dim: int = 771, h1: int = 256, h2: int = 128) -> None:
        super().__init__()
        self.fc1 = nn.Linear(in_dim, h1)
        self.fc2 = nn.Linear(h1, h2)
        self.subcat = nn.Linear(h2, 30)
        self.pattern = nn.Linear(h2, 3)
        self.fabric = nn.Linear(h2, 10)
        self.fit = nn.Linear(h2, 4)

    def forward(self, x: torch.Tensor) -> tuple[torch.Tensor, torch.Tensor, torch.Tensor, torch.Tensor]:
        z = F.relu(self.fc1(x))
        z = F.relu(self.fc2(z))
        return self.subcat(z), self.pattern(z), self.fabric(z), self.fit(z)


def export_tagger_tflite(model: GarmentTaggerMtl, out_path: Path) -> bytes:
    sd = {k: v.detach().cpu().numpy().astype(np.float32) for k, v in model.state_dict().items()}
    b = flatbuffers.Builder(1024 * 64)
    buffers_data: list[bytes] = [b""]

    def add_buf(arr: np.ndarray | None) -> int:
        if arr is None:
            buffers_data.append(b"")
        else:
            buffers_data.append(np.ascontiguousarray(arr, dtype="<f4").tobytes())
        return len(buffers_data) - 1

    # Inputs + weights + activations
    t_in = 0
    tensors: list[tuple[str, list[int], int, int]] = [
        ("features", [1, 771], bvh.TensorType.FLOAT32, add_buf(None)),
    ]

    def add_const(name: str, arr: np.ndarray) -> int:
        idx = len(tensors)
        tensors.append((name, list(arr.shape), bvh.TensorType.FLOAT32, add_buf(arr)))
        return idx

    def add_act(name: str, shape: list[int]) -> int:
        idx = len(tensors)
        tensors.append((name, shape, bvh.TensorType.FLOAT32, add_buf(None)))
        return idx

    fc1_w = add_const("fc1_w", sd["fc1.weight"])
    fc1_b = add_const("fc1_b", sd["fc1.bias"])
    h1_t = add_act("h1", [1, 256])

    fc2_w = add_const("fc2_w", sd["fc2.weight"])
    fc2_b = add_const("fc2_b", sd["fc2.bias"])
    h2_t = add_act("h2", [1, 128])

    sub_w = add_const("sub_w", sd["subcat.weight"])
    sub_b = add_const("sub_b", sd["subcat.bias"])
    sub_t = add_act("subcat_logits", [1, 30])

    pat_w = add_const("pat_w", sd["pattern.weight"])
    pat_b = add_const("pat_b", sd["pattern.bias"])
    pat_t = add_act("pattern_logits", [1, 3])

    fab_w = add_const("fab_w", sd["fabric.weight"])
    fab_b = add_const("fab_b", sd["fabric.bias"])
    fab_t = add_act("fabric_logits", [1, 10])

    fit_w = add_const("fit_w", sd["fit.weight"])
    fit_b = add_const("fit_b", sd["fit.bias"])
    fit_t = add_act("fit_logits", [1, 4])

    ops = [
        bvh._pack_operator(b, 0, [t_in, fc1_w, fc1_b], [h1_t], bvh.BuiltinOptions.FullyConnectedOptions, bvh._pack_fc_options(b, bvh.ActivationFunctionType.RELU)),
        bvh._pack_operator(b, 0, [h1_t, fc2_w, fc2_b], [h2_t], bvh.BuiltinOptions.FullyConnectedOptions, bvh._pack_fc_options(b, bvh.ActivationFunctionType.RELU)),
        bvh._pack_operator(b, 0, [h2_t, sub_w, sub_b], [sub_t], bvh.BuiltinOptions.FullyConnectedOptions, bvh._pack_fc_options(b, bvh.ActivationFunctionType.NONE)),
        bvh._pack_operator(b, 0, [h2_t, pat_w, pat_b], [pat_t], bvh.BuiltinOptions.FullyConnectedOptions, bvh._pack_fc_options(b, bvh.ActivationFunctionType.NONE)),
        bvh._pack_operator(b, 0, [h2_t, fab_w, fab_b], [fab_t], bvh.BuiltinOptions.FullyConnectedOptions, bvh._pack_fc_options(b, bvh.ActivationFunctionType.NONE)),
        bvh._pack_operator(b, 0, [h2_t, fit_w, fit_b], [fit_t], bvh.BuiltinOptions.FullyConnectedOptions, bvh._pack_fc_options(b, bvh.ActivationFunctionType.NONE)),
    ]

    bufs_vec = bvh._create_offset_vector(b, [bvh._pack_buffer(b, d) for d in buffers_data])
    tensors_vec = bvh._create_offset_vector(b, [bvh._pack_tensor(b, shp, tt, bi, nm) for nm, shp, tt, bi in tensors])
    sg_in = bvh._create_int32_vector(b, [t_in])
    sg_out = bvh._create_int32_vector(b, [sub_t, pat_t, fab_t, fit_t])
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

    opcodes_vec = bvh._create_offset_vector(b, [bvh._pack_operator_code(b, bvh.BuiltinOperator.FULLY_CONNECTED)])
    sig_off = bvh._pack_signature_def(
        b,
        inputs=[("features", t_in)],
        outputs=[
            ("subcat_logits", sub_t),
            ("pattern_logits", pat_t),
            ("fabric_logits", fab_t),
            ("fit_logits", fit_t),
        ],
        signature_key="serving_default",
        subgraph_index=0,
    )
    sigs_vec = bvh._create_offset_vector(b, [sig_off])
    desc_off = b.CreateString("FitFolio Supervised Garment Tagger MTL (Fashionpedia + Ashraq + FFP2)")

    b.StartObject(8)
    b.PrependUint32Slot(0, 3, 0)
    b.PrependUOffsetTRelativeSlot(1, opcodes_vec, 0)
    b.PrependUOffsetTRelativeSlot(2, sgs_vec, 0)
    b.PrependUOffsetTRelativeSlot(3, desc_off, 0)
    b.PrependUOffsetTRelativeSlot(4, bufs_vec, 0)
    b.PrependUOffsetTRelativeSlot(7, sigs_vec, 0)
    model_off = b.EndObject()
    b.Finish(model_off, file_identifier=b"TFL3")
    payload = bytes(b.Output())
    out_path.parent.mkdir(parents=True, exist_ok=True)
    out_path.write_bytes(payload)
    return payload


def main() -> None:
    manifest, prompt_mat = load_ffp2_bank()
    subcat_keys = [g["key"] for g in manifest["axes"]["subcategory"]["labels"]]
    subcat_to_idx = {k: i for i, k in enumerate(subcat_keys)}
    pat_keys = [g["key"] for g in manifest["axes"]["pattern"]["labels"]]
    pat_to_idx = {k: i for i, k in enumerate(pat_keys)}
    fab_keys = [g["key"] for g in manifest["axes"]["fabric"]["labels"]]
    fab_to_idx = {k: i for i, k in enumerate(fab_keys)}
    fit_keys = [g["key"] for g in manifest["axes"]["fit"]["labels"]]
    fit_to_idx = {k: i for i, k in enumerate(fit_keys)}

    X_list, y_sub, y_pat, y_fab, y_fit, sample_w, domains = [], [], [], [], [], [], []

    def add_dataset(embeds: np.ndarray, vis3: np.ndarray, legal_lists: list[list[str]], text_hints: list[str], domain_tag: str) -> None:
        scores, _ = score_ffp2_axes(embeds, manifest, prompt_mat)
        sub_s, pat_s, fab_s, fit_s = scores["subcategory"], scores["pattern"], scores["fabric"], scores["fit"]
        feats = np.concatenate([embeds.astype(np.float32), norm_visual(vis3)], axis=1)
        for i in range(len(embeds)):
            legal = [subcat_to_idx[k] for k in legal_lists[i] if k in subcat_to_idx]
            if not legal:
                continue
            txt = text_hints[i].lower()
            s_vec = sub_s[i].copy()
            # Metadata keyword supervision boosts
            kw_map = [
                ("polo", "Polo", 0.05),
                ("flannel", "Checked/Flannel Shirt", 0.05),
                ("check", "Checked/Flannel Shirt", 0.04),
                ("plaid", "Checked/Flannel Shirt", 0.04),
                ("stripe", "Striped Shirt", 0.04),
                ("zip", "Zip Hoodie", 0.04),
                ("hood", "Pullover Hoodie", 0.03),
                ("cargo", "Cargo Pants", 0.06),
                ("pleat", "Korean Pleated Pants", 0.05),
                ("chino", "Straight-Fit Trousers", 0.05),
                ("oversiz", "Oversized/Boxy Tee", 0.04),
                ("baggy", "Baggy Jeans", 0.04),
                ("slim", "Straight/Slim Jeans", 0.03),
                ("denim", "Denim Jacket", 0.04),
                ("bomber", "Bomber/Puffer", 0.06),
                ("puffer", "Bomber/Puffer", 0.06),
                ("blazer", "Wool/Structured Jacket", 0.06),
                ("wool", "Wool/Structured Jacket", 0.04),
                ("chelsea", "Chelsea/Leather Boots", 0.06),
                ("boot", "Chelsea/Leather Boots", 0.05),
                ("loafer", "Loafers", 0.06),
                ("run", "Running/Sports Shoes", 0.04),
                ("sport", "Running/Sports Shoes", 0.03),
            ]
            for kw, target_k, boost in kw_map:
                if kw in txt and target_k in subcat_to_idx and subcat_to_idx[target_k] in legal:
                    s_vec[subcat_to_idx[target_k]] += boost
            best_sub = max(legal, key=lambda idx: float(s_vec[idx]))
            # Fabric keyword refinement
            fb_vec = fab_s[i].copy()
            if ("jean" in txt or "denim" in txt) and "DENIM" in fab_to_idx:
                fb_vec[fab_to_idx["DENIM"]] += 0.04
            if ("wool" in txt or "knit" in txt) and "WOOL" in fab_to_idx:
                fb_vec[fab_to_idx["WOOL"]] += 0.03
            if ("fleece" in txt or "hoodie" in txt or "sweatshirt" in txt) and "FLEECE" in fab_to_idx:
                fb_vec[fab_to_idx["FLEECE"]] += 0.04
            if ("leather" in txt or "boot" in txt or "loafer" in txt) and "LEATHER_DRESS" in fab_to_idx:
                fb_vec[fab_to_idx["LEATHER_DRESS"]] += 0.03

            X_list.append(feats[i])
            y_sub.append(best_sub)
            y_pat.append(int(np.argmax(pat_s[i])))
            y_fab.append(int(np.argmax(fb_vec)))
            y_fit.append(int(np.argmax(fit_s[i])))
            sample_w.append(1.0)
            domains.append(domain_tag)

    # Load Fashionpedia worn crops
    fp = np.load(CACHE_DIR / "fashionpedia_val_crops.npz")
    fp_embeds = fp["embeds"].astype(np.float32)
    fp_vis = fp["visual"].astype(np.float32)
    fp_cats = fp["fp_cat"].tolist()
    fp_legal = [FP_CAT_TO_LEGAL_SUBCATS.get(int(c), []) for c in fp_cats]
    add_dataset(fp_embeds, fp_vis, fp_legal, ["" for _ in fp_cats], "fp")

    # Load Ashraq studio product items
    ash = np.load(CACHE_DIR / "ashraq_items.npz")
    ash_embeds = ash["embeds"].astype(np.float32)
    ash_vis = ash["visual"].astype(np.float32)
    ash_arts = ash["articleType"].tolist()
    ash_names = ash["displayName"].tolist()
    ash_usages = ash["usage"].tolist()
    ash_legal = [ASHRAQ_TO_LEGAL_SUBCATS.get(a, []) for a in ash_arts]
    ash_hints = [f"{a} {u} {n}" for a, u, n in zip(ash_arts, ash_usages, ash_names)]
    add_dataset(ash_embeds, ash_vis, ash_legal, ash_hints, "ashraq")

    X = np.stack(X_list, axis=0)
    Y_sub = np.array(y_sub, dtype=np.int64)
    Y_pat = np.array(y_pat, dtype=np.int64)
    Y_fab = np.array(y_fab, dtype=np.int64)
    Y_fit = np.array(y_fit, dtype=np.int64)
    DOM = np.array(domains)

    # Stratified 80/20 split over real images
    rng = np.random.default_rng(42)
    perm = rng.permutation(len(X))
    val_n = int(0.2 * len(X))
    val_idx, tr_idx = perm[:val_n], perm[val_n:]

    # Build FFP2 prompt anchors for training so synthetic text-prompt queries stay aligned
    anchor_X, anchor_sub, anchor_pat, anchor_fab, anchor_fit = [], [], [], [], []
    default_vis = np.array([0.5, 0.2, 0.2], dtype=np.float32)
    for grp in manifest["axes"]["subcategory"]["labels"]:
        si = subcat_to_idx[grp["key"]]
        for r in grp["row_indices"]:
            anchor_X.append(np.concatenate([prompt_mat[r], default_vis]))
            anchor_sub.append(si)
            anchor_pat.append(0)
            anchor_fab.append(0)
            anchor_fit.append(1)

    X_train = np.concatenate([X[tr_idx], np.stack(anchor_X)], axis=0)
    y_sub_tr = np.concatenate([Y_sub[tr_idx], np.array(anchor_sub, dtype=np.int64)])
    y_pat_tr = np.concatenate([Y_pat[tr_idx], np.array(anchor_pat, dtype=np.int64)])
    y_fab_tr = np.concatenate([Y_fab[tr_idx], np.array(anchor_fab, dtype=np.int64)])
    y_fit_tr = np.concatenate([Y_fit[tr_idx], np.array(anchor_fit, dtype=np.int64)])

    torch.manual_seed(42)
    model = GarmentTaggerMtl()
    opt = torch.optim.AdamW(model.parameters(), lr=2.5e-3, weight_decay=2e-4)
    sched = torch.optim.lr_scheduler.CosineAnnealingLR(opt, T_max=45)

    # Inverse-sqrt class weights to prevent popular classes from crushing tail classes
    sub_counts = np.bincount(y_sub_tr, minlength=30).astype(np.float32) + 1.0
    sub_weights = torch.tensor(1.0 / np.sqrt(sub_counts / sub_counts.mean()), dtype=torch.float32)

    X_tr_t = torch.from_numpy(X_train)
    ys_t = torch.from_numpy(y_sub_tr)
    yp_t = torch.from_numpy(y_pat_tr)
    yfb_t = torch.from_numpy(y_fab_tr)
    yft_t = torch.from_numpy(y_fit_tr)

    model.train()
    batch = 256
    for epoch in range(45):
        order = torch.randperm(len(X_tr_t))
        for start in range(0, len(order), batch):
            bidx = order[start:start + batch]
            bx = X_tr_t[bidx].clone()
            bx[:, :768] = F.normalize(bx[:, :768] + 0.02 * torch.randn_like(bx[:, :768]), dim=1)
            ls, lp, lfb, lft = model(bx)
            loss = (
                F.cross_entropy(ls, ys_t[bidx], weight=sub_weights, label_smoothing=0.05)
                + 0.45 * F.cross_entropy(lp, yp_t[bidx], label_smoothing=0.03)
                + 0.55 * F.cross_entropy(lfb, yfb_t[bidx], label_smoothing=0.03)
                + 0.45 * F.cross_entropy(lft, yft_t[bidx], label_smoothing=0.03)
            )
            opt.zero_grad()
            loss.backward()
            opt.step()
        sched.step()

    model.eval()
    with torch.no_grad():
        Xv = torch.from_numpy(X[val_idx])
        ls, lp, lfb, lft = model(Xv)
        mtl_sub_probs = F.softmax(ls, dim=1).numpy()
        mtl_pat_acc = float((lp.argmax(dim=1).numpy() == Y_pat[val_idx]).mean())
        mtl_fab_acc = float((lfb.argmax(dim=1).numpy() == Y_fab[val_idx]).mean())
        mtl_fit_acc = float((lft.argmax(dim=1).numpy() == Y_fit[val_idx]).mean())

    val_scores, _ = score_ffp2_axes(X[val_idx, :768], manifest, prompt_mat)
    ffp2_sub = val_scores["subcategory"]
    blended_sub = ffp2_sub + 0.022 * np.log(np.clip(mtl_sub_probs, 1e-4, 1.0))

    print(f"Dataset size: real={len(X)} (FP={int((DOM=='fp').sum())}, Ashraq={int((DOM=='ashraq').sum())}), val={val_n}")
    print(f"Val FFP2 ZeroShot Subcat Top1={float((np.argmax(ffp2_sub, axis=1)==Y_sub[val_idx]).mean()):.4f}")
    print(f"Val Supervised MTL Subcat Top1={float((np.argmax(mtl_sub_probs, axis=1)==Y_sub[val_idx]).mean()):.4f} | Pattern={mtl_pat_acc:.4f} Fabric={mtl_fab_acc:.4f} Fit={mtl_fit_acc:.4f}")
    print(f"Val Ensemble Subcat Top1={float((np.argmax(blended_sub, axis=1)==Y_sub[val_idx]).mean()):.4f}")

    payload = export_tagger_tflite(model, OUTPUT_TFLITE)
    print(f"Exported {OUTPUT_TFLITE.name}: {len(payload)} bytes ({len(payload)/1024:.1f} KB), magic={payload[4:8]!r}")


if __name__ == "__main__":
    main()
