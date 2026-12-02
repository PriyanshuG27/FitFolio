"""Deterministic PC build script for FitFolio Phase 2 ML assets.

Generates and verifies:
1. ``app/src/main/assets/fashion_prompts_fp16.bin`` + ``fashion_prompts_manifest.json``
   using ``Marqo/marqo-fashionSigLIP`` (pinned commit ``c56244cc94f92419e8369fa71efdaf403b124ce8``)
   official ONNX text tower (768-dim L2-normalized IEEE-754 float16 matrix).
2. ``models/segformer_b0_clothes_int8.onnx`` (gitignored) exported & INT8-quantized
   from ``mattmdjaga/segformer_b0_clothes`` (pinned commit ``7142c7f9d2be9ee39a47bd2091ad9d5fbe61bb1b``).
3. ``models/phase2_models_manifest.json`` (gitignored) recording pinned HF URLs,
   I/O tensor specs, preprocessing constants, and verified SHA-256 checksums.
"""

from __future__ import annotations

import argparse
import hashlib
import html
import json
import os
import shutil
import string
import struct
import tempfile
from dataclasses import dataclass
from pathlib import Path
from typing import Any

# Disable HF Xet transport by default to prevent Windows stalling on large LFS files.
os.environ.setdefault("HF_HUB_DISABLE_XET", "1")
os.environ.setdefault("HF_HUB_DISABLE_SYMLINKS_WARNING", "1")

import ftfy
import numpy as np
import onnx
import onnxruntime as ort
import torch
from huggingface_hub import hf_hub_download
from onnxruntime.quantization import QuantType, quantize_dynamic
from onnxruntime.quantization.shape_inference import quant_pre_process
from PIL import Image, ImageDraw
from transformers import AutoModelForSemanticSegmentation, AutoTokenizer, SegformerImageProcessor

# Pinned Hugging Face model revisions (never track moving main branch).
MARQO_REPO_ID = "Marqo/marqo-fashionSigLIP"
MARQO_REVISION = "c56244cc94f92419e8369fa71efdaf403b124ce8"

SEGFORMER_REPO_ID = "mattmdjaga/segformer_b0_clothes"
SEGFORMER_REVISION = "7142c7f9d2be9ee39a47bd2091ad9d5fbe61bb1b"

XENOVA_SEGFORMER_REPO_ID = "Xenova/segformer_b0_clothes"
XENOVA_SEGFORMER_REVISION = "a2489ea8e7ec1ee912190546bad31a4906ccca76"

BINARY_MAGIC = b"FFP2"
BINARY_VERSION = 1
BINARY_HEADER_BYTES = 16
EMBEDDING_DIM = 768
TEXT_MAX_LENGTH = 64
MAX_COMBINED_ASSETS_BYTES = 250_000

_PUNCT_TABLE = str.maketrans("", "", string.punctuation)


@dataclass(frozen=True)
class PromptEntry:
    axis: str
    key: str
    prompt: str
    slot: str | None = None


# Curated Phase 2 prompt bank covering all 30 canonical CategoryDefaults subcategories,
# 3 GarmentPattern values, 10 FabricClass values, and 4 GarmentFit values (144 rows total).
SUBCATEGORY_SPECS: tuple[tuple[str, str, tuple[str, ...]], ...] = (
    # TOP (11)
    (
        "Striped Shirt",
        "TOP",
        (
            "a studio product photo of a vertically striped button up shirt on a white background",
            "a flat lay photo of a horizontal striped casual collared woven shirt",
            "a photo of a pinstripe collared woven dress shirt with front buttons",
        ),
    ),
    (
        "Checked/Flannel Shirt",
        "TOP",
        (
            "a studio product photo of a plaid flannel button up shirt on a white background",
            "a photo of a tartan checkered woven collared shirt",
            "a flat lay photo of a gingham check casual button down shirt",
        ),
    ),
    (
        "Casual Solid Shirt",
        "TOP",
        (
            "a studio product photo of a solid plain oxford button down shirt on a white background",
            "a photo of a solid color long sleeve collared woven poplin shirt with full button front",
            "a flat lay photo of a minimalist solid camp collar button up shirt",
        ),
    ),
    (
        "Oversized/Boxy Tee",
        "TOP",
        (
            "a studio product photo of an oversized boxy drop shoulder t shirt on a white background",
            "a photo of a heavyweight loose wide fit streetwear crewneck tee",
            "a flat lay photo of a relaxed boxy fit cotton t shirt",
        ),
    ),
    (
        "Solid Crewneck Tee",
        "TOP",
        (
            "a studio product photo of a classic regular fit solid crewneck cotton t shirt on a white background",
            "a photo of a plain fitted everyday cotton crew neck short sleeve tee",
            "a flat lay photo of a basic solid short sleeve crewneck tee",
        ),
    ),
    (
        "Gym Tee / Tank",
        "TOP",
        (
            "a studio product photo of an athletic moisture wicking polyester gym training t shirt on a white background",
            "a photo of a sleeveless workout gym tank top singlet",
            "a photo of a performance dry fit sports running jersey tee",
        ),
    ),
    (
        "Polo",
        "TOP",
        (
            "a studio product photo of a classic pique cotton polo shirt with folded collar and buttoned neck placket on a white background",
            "a photo of a collared knit polo shirt with open button placket",
            "a flat lay photo of a smart casual collared golf polo shirt",
        ),
    ),
    (
        "Zip Hoodie",
        "TOP",
        (
            "a studio product photo of a full zip hooded fleece sweatshirt with metal front zipper on a white background",
            "a photo of an open front zip up hoodie jacket with drawstring hood",
            "a flat lay photo of a zippered cotton fleece hoodie",
        ),
    ),
    (
        "Pullover Hoodie",
        "TOP",
        (
            "a studio product photo of a pullover fleece hoodie with kangaroo pocket and drawstring hood on a white background",
            "a photo of a heavyweight hooded pullover fleece sweatshirt",
            "a flat lay photo of a casual cotton pullover hoodie",
        ),
    ),
    (
        "Sweatshirt",
        "TOP",
        (
            "a studio product photo of a crewneck fleece sweatshirt pullover on a white background",
            "a photo of a classic ribbed collar pullover crewneck sweatshirt",
            "a flat lay photo of a plain fleece crewneck jumper sweatshirt",
        ),
    ),
    (
        "Knit Pullover",
        "TOP",
        (
            "a studio product photo of a knitted wool or cotton pullover sweater on a white background",
            "a photo of a ribbed cable knit crewneck sweater",
            "a flat lay photo of a fine gauge knit jumper sweater",
        ),
    ),
    # BOTTOM (8)
    (
        "Straight-Fit Trousers",
        "BOTTOM",
        (
            "a studio product photo of straight fit tailored flat front chino trousers on a white background",
            "a photo of slim straight flat front dress pants slacks",
            "a flat lay photo of regular straight leg woven cotton chinos",
        ),
    ),
    (
        "Baggy Trousers",
        "BOTTOM",
        (
            "a studio product photo of wide leg baggy casual cotton twill trousers on a white background",
            "a photo of loose relaxed wide fit streetwear chino pants",
            "a flat lay photo of oversized wide leg woven twill trousers",
        ),
    ),
    (
        "Korean Pleated Pants",
        "BOTTOM",
        (
            "a studio product photo of double pleated wide leg Korean dress trousers on a white background",
            "a photo of tailored front pleat relaxed drape wool suiting slacks",
            "a flat lay photo of high waisted pleated wide tailored pants",
        ),
    ),
    (
        "Straight/Slim Jeans",
        "BOTTOM",
        (
            "a studio product photo of straight leg or slim fit five pocket denim jeans on a white background",
            "a photo of classic tapered washed blue black or grey denim jeans",
            "a flat lay photo of regular straight cut denim jeans",
        ),
    ),
    (
        "Baggy Jeans",
        "BOTTOM",
        (
            "a studio product photo of baggy loose wide leg denim jeans in blue black charcoal or washed denim on a white background",
            "a photo of oversized skater carpenter relaxed fit denim jeans",
            "a flat lay photo of wide leg slouchy streetwear denim jeans",
        ),
    ),
    (
        "Cargo Pants",
        "BOTTOM",
        (
            "a studio product photo of utility cargo pants with large side thigh flap pockets on a white background",
            "a photo of multi pocket tactical ripstop or twill cargo trousers",
            "a flat lay photo of relaxed fit military cargo pants",
        ),
    ),
    (
        "Joggers/Track Pants",
        "BOTTOM",
        (
            "a studio product photo of tapered athletic joggers sweatpants with elastic ankle cuffs on a white background",
            "a photo of sporty nylon or polyester track pants with drawstring waist",
            "a flat lay photo of fleece jogger sweatpants",
        ),
    ),
    (
        "Shorts",
        "BOTTOM",
        (
            "a studio product photo of casual knee length chino or denim shorts on a white background",
            "a photo of athletic gym running shorts",
            "a flat lay photo of everyday summer cotton shorts",
        ),
    ),
    # FOOTWEAR (7)
    (
        "Minimalist Sneaker",
        "FOOTWEAR",
        (
            "a studio product photo of minimalist clean monochrome low top leather court sneakers on a white background",
            "a photo of sleek plain single shade solid color minimalist sneakers",
            "a product photo of classic simple low profile casual leather trainers",
        ),
    ),
    (
        "Two-Tone Sneaker",
        "FOOTWEAR",
        (
            "a studio product photo of retro two tone colorblock leather sneakers with contrasting heel or stripe on a white background",
            "a photo of two color casual court sneakers with contrasting accent panel or stripe",
            "a product photo of contrast panel retro court sneakers",
        ),
    ),
    (
        "Chunky Sneaker",
        "FOOTWEAR",
        (
            "a studio product photo of chunky dad sneakers with thick sculpted outsole on a white background",
            "a photo of bulky retro streetwear platform sneakers",
            "a product photo of oversized thick sole fashion trainers",
        ),
    ),
    (
        "Running/Sports Shoes",
        "FOOTWEAR",
        (
            "a studio product photo of lightweight breathable mesh athletic running shoes on a white background",
            "a photo of technical gym cross training sports sneakers with cushioned midsole",
            "a product photo of cushioned performance marathon running trainers",
        ),
    ),
    (
        "Chelsea/Leather Boots",
        "FOOTWEAR",
        (
            "a studio product photo of leather or suede chelsea ankle boots with elastic side gusset on a white background",
            "a photo of classic leather lace up dress or work boots",
            "a product photo of sleek ankle height leather boots",
        ),
    ),
    (
        "Loafers",
        "FOOTWEAR",
        (
            "a studio product photo of classic slip on leather or suede penny loafers on a white background",
            "a photo of polished dress loafers or moccasin slip on shoes",
            "a product photo of tassel or horsebit leather loafers",
        ),
    ),
    (
        "Slides/Sandals",
        "FOOTWEAR",
        (
            "a studio product photo of slip on foam or leather pool slides on a white background",
            "a photo of open toe strapped summer sandals",
            "a product photo of casual slide sandals or footbed clogs",
        ),
    ),
    # LAYER (4)
    (
        "Overshirt/Shacket",
        "LAYER",
        (
            "a studio product photo of a heavyweight cotton twill overshirt shacket jacket with chest pockets on a white background",
            "a photo of a boxy utility workwear chore coat jacket",
            "a flat lay photo of an unbuttoned heavy twill shirt jacket layer",
        ),
    ),
    (
        "Denim Jacket",
        "LAYER",
        (
            "a studio product photo of a classic button up denim trucker jacket in blue black or washed denim on a white background",
            "a photo of a collared jean jacket with chest flap pockets",
            "a flat lay photo of a washed denim outerwear jacket",
        ),
    ),
    (
        "Bomber/Puffer",
        "LAYER",
        (
            "a studio product photo of a ribbed cuff nylon bomber flight jacket on a white background",
            "a photo of a quilted down puffer jacket outerwear",
            "a flat lay photo of a zip up padded bomber or varsity jacket",
        ),
    ),
    (
        "Wool/Structured Jacket",
        "LAYER",
        (
            "a studio product photo of a tailored wool overcoat blazer or structured trench jacket on a white background",
            "a photo of a formal structured wool blend tailored coat",
            "a flat lay photo of a collared structured wool jacket",
        ),
    ),
)

PATTERN_SPECS: tuple[tuple[str, tuple[str, ...]], ...] = (
    (
        "SOLID",
        (
            "a completely plain single solid color garment with smooth uniform unprinted fabric",
            "solid plain monochrome single color fabric with no pattern or print",
            "uniform solid color clothing item with plain smooth finish",
            "clean plain single shade solid textile garment",
        ),
    ),
    (
        "SUBTLE",
        (
            "a garment with thin vertical pinstripes or delicate micro check pattern",
            "subtle fine striped weave or small delicate tonal check",
            "clothing with fine pinstriped lines subtle grid check or delicate tonal stripes",
            "two tone contrast panel sneaker or fine pinstripe dress shirt",
        ),
    ),
    (
        "BUSY",
        (
            "a graphic t shirt or sweatshirt with bold front artwork or printed graphic",
            "clothing covered in a colorful plaid tartan gingham or floral all over print",
            "bold statement patterned garment with bright stripes camouflage or tie dye",
            "multi color patterned garment with prominent floral check or graphic print",
        ),
    ),
)

FABRIC_SPECS: tuple[tuple[str, tuple[str, ...]], ...] = (
    (
        "COTTON_KNIT",
        (
            "soft breathable jersey knit cotton t shirt or pique polo fabric",
            "fine knitted cotton pullover sweater yarn texture",
            "smooth lightweight combed cotton knitwear",
        ),
    ),
    (
        "DENIM",
        (
            "rugged diagonal twill cotton denim jeans fabric in blue black charcoal grey or washed grain",
            "heavyweight raw stonewashed or washed cotton denim jeans material",
            "classic diagonal weave denim jacket or baggy jeans cloth",
        ),
    ),
    (
        "CHINO_TWILL",
        (
            "smooth tightly woven cotton chino twill trouser or cargo fabric",
            "structured brushed cotton twill overshirt or chino pants weave",
            "matte woven cotton twill workwear fabric",
        ),
    ),
    (
        "OXFORD_POPLIN",
        (
            "crisp woven cotton oxford cloth or smooth poplin button down dress shirt fabric",
            "lightweight structured collared woven shirting textile",
            "basketweave oxford or striped cotton shirting material",
        ),
    ),
    (
        "FLEECE",
        (
            "thick warm brushed cotton fleece hoodie and sweatshirt fabric",
            "plush heavy french terry or soft fleece active loungewear",
            "cozy heavyweight fleece sweatshirt textile",
        ),
    ),
    (
        "POLY_ATHLETIC",
        (
            "smooth or matte synthetic polyester athletic mesh dry fit sportswear fabric",
            "lightweight synthetic nylon windbreaker or running track pant material",
            "breathable engineered knit mesh athletic running shoe upper",
        ),
    ),
    (
        "LEATHER_SUEDE",
        (
            "matte napped suede or tumbled casual sneaker leather upper",
            "soft brushed nubuck suede boots or casual leather shoes",
            "supple matte leather casual trainer material",
        ),
    ),
    (
        "CANVAS",
        (
            "heavy plain weave cotton canvas sneaker or padded utility jacket fabric",
            "durable woven canvas deck shoe or workwear textile",
            "textured heavy duck canvas fabric",
        ),
    ),
    (
        "WOOL",
        (
            "warm woven wool or flannel suiting trouser and overcoat fabric",
            "textured tailored wool blend blazer or pleated slack material",
            "thick felted or worsted wool outerwear fabric",
        ),
    ),
    (
        "LEATHER_DRESS",
        (
            "smooth glossy polished full grain dress leather for loafers and formal boots",
            "burnished formal calfskin leather dress shoe upper",
            "sleek shiny formal leather footwear material",
        ),
    ),
)

FIT_SPECS: tuple[tuple[str, tuple[str, ...]], ...] = (
    (
        "SLIM",
        (
            "slim fit tailored narrow cut silhouette close to the body",
            "skinny tapered fitted garment with narrow sleeves or slim leg",
            "tailored trim slim silhouette",
        ),
    ),
    (
        "REGULAR",
        (
            "classic regular standard straight cut balanced everyday fit",
            "balanced normal fit neither tight nor oversized including standard low top sneakers",
            "traditional standard straight leg shirt or regular cut",
        ),
    ),
    (
        "RELAXED_OVERSIZED",
        (
            "oversized boxy drop shoulder baggy relaxed wide leg fit",
            "loose slouchy wide cut streetwear tee hoodie or baggy jeans silhouette",
            "roomy wide drape relaxed tailored fit",
        ),
    ),
    (
        "ATHLETIC",
        (
            "athletic performance sport cut built for gym movement running or tapered trackwear",
            "ergonomic activewear fit workout jersey track pants or running shoe silhouette",
            "streamlined athletic training and running cut",
        ),
    ),
)


def sha256_file(path: Path) -> str:
    """Compute lowercase SHA-256 hex digest of a file."""
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1 << 20), b""):
            digest.update(chunk)
    return digest.hexdigest()


def clean_canonicalize_marqo(text: str) -> str:
    """Exact text normalization matching Marqo/marqo-fashionSigLIP ``_clean_canonicalize``."""
    cleaned = html.unescape(html.unescape(ftfy.fix_text(text))).strip()
    cleaned = cleaned.replace("_", " ").translate(_PUNCT_TABLE).lower()
    return " ".join(cleaned.split()).strip()


def build_prompt_entries() -> list[PromptEntry]:
    """Assemble the ordered prompt bank across all 4 FitFolio tagging axes."""
    entries: list[PromptEntry] = []
    for subcat, slot, prompts in SUBCATEGORY_SPECS:
        for prompt in prompts:
            entries.append(PromptEntry(axis="subcategory", key=subcat, prompt=prompt, slot=slot))
    for key, prompts in PATTERN_SPECS:
        for prompt in prompts:
            entries.append(PromptEntry(axis="pattern", key=key, prompt=prompt))
    for key, prompts in FABRIC_SPECS:
        for prompt in prompts:
            entries.append(PromptEntry(axis="fabric", key=key, prompt=prompt))
    for key, prompts in FIT_SPECS:
        for prompt in prompts:
            entries.append(PromptEntry(axis="fit", key=key, prompt=prompt))
    return entries


def hf_resolve_url(repo_id: str, revision: str, filename: str) -> str:
    """Construct pinned Hugging Face resolve URL."""
    return f"https://huggingface.co/{repo_id}/resolve/{revision}/{filename}"


def bake_fashion_prompts(
    assets_dir: Path,
    local_files_only: bool = False,
) -> dict[str, Any]:
    """Encode prompts with Marqo-FashionSigLIP text ONNX and write binary + manifest."""
    entries = build_prompt_entries()
    canonical_texts = [clean_canonicalize_marqo(e.prompt) for e in entries]

    for fname in ("tokenizer.json", "tokenizer_config.json", "special_tokens_map.json", "spiece.model"):
        hf_hub_download(MARQO_REPO_ID, fname, revision=MARQO_REVISION, local_files_only=local_files_only)
    text_onnx_path = Path(
        hf_hub_download(
            MARQO_REPO_ID,
            "onnx/text_model.onnx",
            revision=MARQO_REVISION,
            local_files_only=local_files_only,
        )
    )

    tokenizer = AutoTokenizer.from_pretrained(
        MARQO_REPO_ID,
        revision=MARQO_REVISION,
        local_files_only=True,
    )
    sess_opts = ort.SessionOptions()
    sess_opts.intra_op_num_threads = 4
    sess_opts.inter_op_num_threads = 1
    text_sess = ort.InferenceSession(
        str(text_onnx_path),
        sess_options=sess_opts,
        providers=["CPUExecutionProvider"],
    )

    encoded = tokenizer(
        canonical_texts,
        padding="max_length",
        truncation=True,
        max_length=TEXT_MAX_LENGTH,
        return_tensors="np",
    )
    input_ids = encoded["input_ids"].astype(np.int64, copy=False)

    # Batch deterministically on CPU to keep memory flat.
    chunks: list[np.ndarray] = []
    batch_size = 32
    for start in range(0, len(entries), batch_size):
        out = text_sess.run(["text_embeds"], {"input_ids": input_ids[start : start + batch_size]})[0]
        chunks.append(out.astype(np.float64))
    raw_embeds = np.vstack(chunks)
    if raw_embeds.shape != (len(entries), EMBEDDING_DIM):
        raise RuntimeError(f"Unexpected text_embeds shape {raw_embeds.shape}")

    norms = np.linalg.norm(raw_embeds, axis=1, keepdims=True)
    if np.any(norms <= 0.0) or not np.all(np.isfinite(raw_embeds)):
        raise RuntimeError("Non-finite or zero-norm embedding produced by text tower")
    unit_fp32 = (raw_embeds / norms).astype(np.float32)

    # Convert to little-endian IEEE-754 binary16 and verify unit-norm preservation.
    matrix_fp16 = unit_fp32.astype(np.dtype("<f2"))
    roundtrip = matrix_fp16.astype(np.float32)
    fp16_norms = np.linalg.norm(roundtrip, axis=1)
    max_norm_err = float(np.max(np.abs(fp16_norms - 1.0)))
    if max_norm_err >= 5e-3 or not np.all(np.isfinite(roundtrip)):
        raise RuntimeError(f"Float16 unit-norm check failed: max_norm_err={max_norm_err}")

    assets_dir.mkdir(parents=True, exist_ok=True)
    bin_path = assets_dir / "fashion_prompts_fp16.bin"
    manifest_path = assets_dir / "fashion_prompts_manifest.json"

    header = struct.pack("<4sIII", BINARY_MAGIC, BINARY_VERSION, len(entries), EMBEDDING_DIM)
    if len(header) != BINARY_HEADER_BYTES:
        raise AssertionError(f"Expected {BINARY_HEADER_BYTES}-byte header, got {len(header)}")
    bin_bytes = header + matrix_fp16.tobytes(order="C")
    bin_path.write_bytes(bin_bytes)
    bin_sha256 = sha256_file(bin_path)

    # Build axis grouping tables and verify inter-label centroid separation.
    axes_payload: dict[str, Any] = {}
    prompt_records: list[dict[str, Any]] = []
    label_rows: dict[str, dict[str, list[int]]] = {
        "subcategory": {},
        "pattern": {},
        "fabric": {},
        "fit": {},
    }
    subcat_slots: dict[str, str] = {}

    for idx, entry in enumerate(entries):
        label_rows[entry.axis].setdefault(entry.key, []).append(idx)
        if entry.slot is not None:
            subcat_slots[entry.key] = entry.slot
        record: dict[str, Any] = {
            "row_index": idx,
            "axis": entry.axis,
            "key": entry.key,
            "prompt": entry.prompt,
        }
        if entry.slot is not None:
            record["slot"] = entry.slot
        prompt_records.append(record)

    for axis_name in ("subcategory", "pattern", "fabric", "fit"):
        labels_list: list[dict[str, Any]] = []
        centroids: list[np.ndarray] = []
        keys_order = list(label_rows[axis_name].keys())
        for key in keys_order:
            row_idxs = label_rows[axis_name][key]
            item: dict[str, Any] = {"key": key, "row_indices": row_idxs}
            if axis_name == "subcategory":
                item["slot"] = subcat_slots[key]
            labels_list.append(item)
            c = np.mean(roundtrip[row_idxs], axis=0)
            c /= np.linalg.norm(c)
            centroids.append(c)
        c_mat = np.vstack(centroids)
        sim = c_mat @ c_mat.T
        np.fill_diagonal(sim, -1.0)
        max_inter_sim = float(np.max(sim))
        if max_inter_sim >= 0.96:
            raise RuntimeError(f"Degenerate label similarity in axis {axis_name}: {max_inter_sim:.4f}")
        axes_payload[axis_name] = {
            "label_count": len(labels_list),
            "max_inter_label_cosine": round(max_inter_sim, 4),
            "labels": labels_list,
        }

    manifest: dict[str, Any] = {
        "format": "FFP2",
        "version": BINARY_VERSION,
        "model_id": MARQO_REPO_ID,
        "model_revision": MARQO_REVISION,
        "dim": EMBEDDING_DIM,
        "dtype": "float16_le",
        "header_bytes": BINARY_HEADER_BYTES,
        "num_prompts": len(entries),
        "bin_file": bin_path.name,
        "bin_size_bytes": len(bin_bytes),
        "bin_sha256": bin_sha256,
        "normalization": "l2_unit",
        "pooling": "mean_then_l2_or_max_by_key",
        "vision_preprocessing": {
            "input_name": "pixel_values",
            "input_shape": [1, 3, 224, 224],
            "input_dtype": "float32",
            "output_name": "image_embeds",
            "output_shape": [1, EMBEDDING_DIM],
            "output_normalized": False,
            "background_hex": "#FFFFFF",
            "channel_order": "RGB",
            "layout": "NCHW",
            "rescale_factor": 1.0 / 255.0,
            "mean": [0.5, 0.5, 0.5],
            "std": [0.5, 0.5, 0.5],
        },
        "axes": axes_payload,
        "prompts": prompt_records,
    }

    pretty_text = json.dumps(manifest, indent=2) + "\n"
    pretty_bytes = len(pretty_text.encode("utf-8"))
    if len(bin_bytes) + pretty_bytes <= MAX_COMBINED_ASSETS_BYTES:
        manifest_text = pretty_text
    else:
        manifest_text = json.dumps(manifest, separators=(",", ":")) + "\n"

    manifest_path.write_text(manifest_text, encoding="utf-8")
    manifest_size = manifest_path.stat().st_size
    combined_size = len(bin_bytes) + manifest_size
    if combined_size > MAX_COMBINED_ASSETS_BYTES:
        raise RuntimeError(
            f"Combined asset size {combined_size} exceeds {MAX_COMBINED_ASSETS_BYTES} bytes"
        )

    return {
        "bin_path": str(bin_path),
        "bin_size_bytes": len(bin_bytes),
        "bin_sha256": bin_sha256,
        "manifest_path": str(manifest_path),
        "manifest_size_bytes": manifest_size,
        "manifest_sha256": sha256_file(manifest_path),
        "combined_size_bytes": combined_size,
        "num_prompts": len(entries),
        "dim": EMBEDDING_DIM,
        "max_fp16_norm_err": max_norm_err,
        "text_onnx_sha256": sha256_file(text_onnx_path),
        "text_onnx_size_bytes": text_onnx_path.stat().st_size,
    }


def export_segformer_int8(
    models_dir: Path,
    local_files_only: bool = False,
) -> dict[str, Any]:
    """Export and INT8-quantize ``mattmdjaga/segformer_b0_clothes`` to ``models/``."""
    models_dir.mkdir(parents=True, exist_ok=True)
    int8_path = models_dir / "segformer_b0_clothes_int8.onnx"

    model = AutoModelForSemanticSegmentation.from_pretrained(
        SEGFORMER_REPO_ID,
        revision=SEGFORMER_REVISION,
        local_files_only=local_files_only,
    )
    model.eval()
    processor = SegformerImageProcessor.from_pretrained(
        SEGFORMER_REPO_ID,
        revision=SEGFORMER_REVISION,
        local_files_only=local_files_only,
    )

    dummy = torch.zeros(1, 3, 512, 512, dtype=torch.float32)
    with tempfile.TemporaryDirectory(prefix="segformer_export_") as tmp:
        tmp_dir = Path(tmp)
        fp32_path = tmp_dir / "segformer_b0_clothes_fp32.onnx"
        prep_path = tmp_dir / "segformer_b0_clothes_prep.onnx"

        torch.onnx.export(
            model,
            (dummy,),
            str(fp32_path),
            input_names=["pixel_values"],
            output_names=["logits"],
            opset_version=17,
            do_constant_folding=True,
            dynamo=False,
        )
        quant_pre_process(str(fp32_path), str(prep_path), skip_symbolic_shape=False)
        quantize_dynamic(
            model_input=str(prep_path),
            model_output=str(int8_path),
            per_channel=True,
            reduce_range=True,
            weight_type=QuantType.QUInt8,
        )

    onnx_model = onnx.load(str(int8_path))
    onnx.checker.check_model(onnx_model)

    # Verify parity against PyTorch FP32 reference on structured gradient input.
    probe = torch.linspace(-1.5, 1.5, 1 * 3 * 512 * 512, dtype=torch.float32).reshape(1, 3, 512, 512)
    with torch.no_grad():
        pt_logits = model(pixel_values=probe).logits.numpy()

    sess = ort.InferenceSession(str(int8_path), providers=["CPUExecutionProvider"])
    ort_logits = sess.run(["logits"], {"pixel_values": probe.numpy()})[0]
    if ort_logits.shape != (1, 18, 128, 128):
        raise RuntimeError(f"Unexpected SegFormer INT8 output shape {ort_logits.shape}")
    argmax_agree = float(np.mean(np.argmax(pt_logits, axis=1) == np.argmax(ort_logits, axis=1)))
    if argmax_agree < 0.99:
        raise RuntimeError(f"SegFormer INT8 argmax agreement too low: {argmax_agree:.4f}")

    id2label = {str(k): str(v) for k, v in model.config.id2label.items()}
    return {
        "source_repo_id": SEGFORMER_REPO_ID,
        "source_revision": SEGFORMER_REVISION,
        "local_onnx_path": str(int8_path),
        "local_onnx_size_bytes": int8_path.stat().st_size,
        "local_onnx_sha256": sha256_file(int8_path),
        "quantization": "dynamic_quint8_per_channel_reduce_range",
        "opset": 17,
        "input_name": "pixel_values",
        "input_shape": [1, 3, 512, 512],
        "input_dtype": "float32",
        "output_name": "logits",
        "output_shape": [1, 18, 128, 128],
        "output_dtype": "float32",
        "preprocessing": {
            "size": [int(processor.size["height"]), int(processor.size["width"])],
            "channel_order": "RGB",
            "layout": "NCHW",
            "rescale_factor": 1.0 / 255.0,
            "mean": [float(v) for v in processor.image_mean],
            "std": [float(v) for v in processor.image_std],
        },
        "id2label": id2label,
        "pt_vs_int8_argmax_agreement": argmax_agree,
    }


def verify_hf_vision_and_xenova(
    assets_dir: Path,
    local_files_only: bool = False,
) -> dict[str, Any]:
    """Verify pinned HF ONNX downloads and run binary matrix + vision ONNX smoke check."""
    vision_variants: dict[str, Any] = {}
    for fname in ("onnx/vision_model_q4f16.onnx", "onnx/vision_model_int8.onnx"):
        local_path = Path(
            hf_hub_download(
                MARQO_REPO_ID,
                fname,
                revision=MARQO_REVISION,
                local_files_only=local_files_only,
            )
        )
        sess = ort.InferenceSession(str(local_path), providers=["CPUExecutionProvider"])
        inputs = [(i.name, list(i.shape), i.type) for i in sess.get_inputs()]
        outputs = [(o.name, list(o.shape), o.type) for o in sess.get_outputs()]
        vision_variants[fname] = {
            "url": hf_resolve_url(MARQO_REPO_ID, MARQO_REVISION, fname),
            "size_bytes": local_path.stat().st_size,
            "sha256": sha256_file(local_path),
            "inputs": inputs,
            "outputs": outputs,
            "local_cache_path": str(local_path),
        }

    xenova_path = Path(
        hf_hub_download(
            XENOVA_SEGFORMER_REPO_ID,
            "onnx/model_quantized.onnx",
            revision=XENOVA_SEGFORMER_REVISION,
            local_files_only=local_files_only,
        )
    )
    xenova_sess = ort.InferenceSession(str(xenova_path), providers=["CPUExecutionProvider"])
    xenova_info = {
        "repo_id": XENOVA_SEGFORMER_REPO_ID,
        "revision": XENOVA_SEGFORMER_REVISION,
        "url": hf_resolve_url(XENOVA_SEGFORMER_REPO_ID, XENOVA_SEGFORMER_REVISION, "onnx/model_quantized.onnx"),
        "size_bytes": xenova_path.stat().st_size,
        "sha256": sha256_file(xenova_path),
        "inputs": [(i.name, list(i.shape), i.type) for i in xenova_sess.get_inputs()],
        "outputs": [(o.name, list(o.shape), o.type) for o in xenova_sess.get_outputs()],
        "local_cache_path": str(xenova_path),
    }

    # Verify binary header + float16 decoding + end-to-end vision->prompt scoring.
    bin_bytes = (assets_dir / "fashion_prompts_fp16.bin").read_bytes()
    manifest = json.loads((assets_dir / "fashion_prompts_manifest.json").read_text(encoding="utf-8"))
    magic, version, num_prompts, dim = struct.unpack_from("<4sIII", bin_bytes, 0)
    if magic != BINARY_MAGIC or version != BINARY_VERSION or dim != EMBEDDING_DIM:
        raise RuntimeError(f"Invalid header in fashion_prompts_fp16.bin: {(magic, version, num_prompts, dim)}")
    expected_len = BINARY_HEADER_BYTES + num_prompts * dim * 2
    if len(bin_bytes) != expected_len:
        raise RuntimeError(f"Length mismatch: expected {expected_len}, got {len(bin_bytes)}")

    mat = np.frombuffer(bin_bytes, dtype=np.dtype("<f2"), offset=BINARY_HEADER_BYTES).reshape(num_prompts, dim).astype(np.float32)

    # Synthetic white-bg black crewneck tee test image.
    img = Image.new("RGB", (224, 224), (255, 255, 255))
    draw = ImageDraw.Draw(img)
    draw.polygon(
        [(65, 50), (159, 50), (190, 90), (168, 110), (152, 95), (152, 190), (72, 190), (72, 95), (56, 110), (34, 90)],
        fill=(20, 20, 20),
    )
    arr = ((np.asarray(img, dtype=np.float32) / 255.0) - 0.5) / 0.5
    pixel_values = np.transpose(arr, (2, 0, 1))[None, ...]

    q4_sess = ort.InferenceSession(vision_variants["onnx/vision_model_q4f16.onnx"]["local_cache_path"], providers=["CPUExecutionProvider"])
    i8_sess = ort.InferenceSession(vision_variants["onnx/vision_model_int8.onnx"]["local_cache_path"], providers=["CPUExecutionProvider"])
    v_q4 = q4_sess.run(["image_embeds"], {"pixel_values": pixel_values})[0][0]
    v_i8 = i8_sess.run(["image_embeds"], {"pixel_values": pixel_values})[0][0]
    v_q4 /= np.linalg.norm(v_q4)
    v_i8 /= np.linalg.norm(v_i8)

    sub_scores_q4 = {}
    for entry in manifest["axes"]["subcategory"]["labels"]:
        sub_scores_q4[entry["key"]] = float(np.max(mat[entry["row_indices"]] @ v_q4))
    top_subcat = max(sub_scores_q4.items(), key=lambda kv: kv[1])

    # Remove local_cache_path before persisting manifest.
    for info in vision_variants.values():
        info.pop("local_cache_path", None)
    xenova_info.pop("local_cache_path", None)

    return {
        "marqo_vision_onnx": vision_variants,
        "xenova_segformer_onnx": xenova_info,
        "smoke_test": {
            "q4f16_vs_int8_cosine": round(float(np.dot(v_q4, v_i8)), 6),
            "synthetic_black_tee_top1_subcategory": top_subcat[0],
            "synthetic_black_tee_top1_score": round(top_subcat[1], 4),
        },
    }


def main() -> None:
    parser = argparse.ArgumentParser(description="Build FitFolio Phase 2 ML assets and verify checksums.")
    parser.add_argument("--repo-root", type=Path, default=Path(__file__).resolve().parent.parent)
    parser.add_argument("--local-files-only", action="store_true", help="Use cached HF artifacts only.")
    parser.add_argument("--skip-segformer", action="store_true", help="Skip SegFormer ONNX export.")
    args = parser.parse_args()

    repo_root = args.repo_root.resolve()
    assets_dir = repo_root / "app" / "src" / "main" / "assets"
    models_dir = repo_root / "models"

    prompt_report = bake_fashion_prompts(assets_dir=assets_dir, local_files_only=args.local_files_only)
    segformer_report = None if args.skip_segformer else export_segformer_int8(
        models_dir=models_dir, local_files_only=args.local_files_only
    )
    hf_report = verify_hf_vision_and_xenova(assets_dir=assets_dir, local_files_only=args.local_files_only)

    models_dir.mkdir(parents=True, exist_ok=True)
    full_report = {
        "prompts": prompt_report,
        "segformer_local_export": segformer_report,
        "hf_models": hf_report,
    }
    models_manifest_path = models_dir / "phase2_models_manifest.json"
    models_manifest_path.write_text(json.dumps(full_report, indent=2) + "\n", encoding="utf-8")

    # Sanity clean any stale temp folders inside models/
    for stray in models_dir.iterdir():
        if stray.is_dir():
            shutil.rmtree(str(stray), ignore_errors=True)

    print(json.dumps(full_report, indent=2))


if __name__ == "__main__":
    main()
