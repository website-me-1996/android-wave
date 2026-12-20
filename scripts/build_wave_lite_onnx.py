#!/usr/bin/env python3
"""
Builds a compact, spec-compliant ONNX IR v8 / opset 14 multilingual semantic embedding model
(wave_lite_embedder.onnx + wave_lite_vocab.txt) for ONNX Runtime Mobile on Android.

Graph architecture (compatible with Multilingual E5 input/output conventions):
  Inputs:
    - input_ids:      int64[batch, seq_len]
    - attention_mask: int64[batch, seq_len]
  Nodes (opset 14):
    Gather -> Cast -> Unsqueeze -> Mul -> ReduceSum -> LpNormalization
  Output:
    - embeddings:     float32[batch, 384] (L2-normalized semantic vector)
"""
import hashlib
import math
import os
import struct

DIM = 384

# Multilingual semantic concept clusters (Arabic MSA, Egyptian Arabic, English)
SEMANTIC_CLUSTERS = {
    "ai_jobs": {
        "dims": list(range(0, 24)),
        "weight": 2.4,
        "tokens": [
            "سيستبدل", "استبدال", "يستبدل", "تستبدل", "انتهي", "نهايه", "مستقبل", "وظايف", "وظيفه",
            "تسريح", "بطاله", "تهديد", "يهدد", "تهدد", "مهدده", "خطر", "هيقعد", "هيطير",
            "ذكاء", "اصطناعي", "مبرمجين", "مبرمج", "مطورين", "مطوري", "برمجيات", "برمجه",
            "مهندسين", "سوق", "العمل", "شغل", "replace", "replacing", "replaced", "obsolete",
            "layoffs", "extinct", "ai", "developers", "programmers", "engineers", "software",
            "coding", "jobs", "agents", "automation", "تلقائيه", "شركات", "ملهاش"
        ],
    },
    "dev_tutorial": {
        "dims": list(range(24, 48)),
        "weight": 2.8,
        "tokens": [
            "شرح", "دوره", "كورس", "درس", "خطوات", "تطوير", "بناء", "مكونات", "متجاوبه",
            "عمليه", "تطبيقات", "angular", "react", "kotlin", "compose", "flutter", "python",
            "tutorial", "guide", "build", "framework", "مكتبه", "واجهه", "مثال", "تعلم",
            "استخدام", "كيفيه", "طريقه", "اداه", "مشروع", "اصدار", "تحديث", "برمجيه", "نصايح"
        ],
    },
    "career_achievement": {
        "dims": list(range(48, 72)),
        "weight": 2.5,
        "tokens": [
            "يسعدني", "فخور", "فخوره", "الحمدلله", "الحمد", "انضمامي", "ترقيتي", "ترقيه",
            "شهاده", "تخرجت", "تخرجي", "حصلت", "جايزه", "منصب", "انجاز", "مبروك", "فرحان",
            "اخيرا", "شركه", "فريق", "رحله", "مجهود", "تعب", "نجاح", "منحه", "مسابقه",
            "excited", "thrilled", "proud", "announce", "joined", "promoted", "certification",
            "graduated", "موظف", "تدريبي", "شرف", "مشاركتكم", "رسميا"
        ],
    },
    "memes_sarcasm": {
        "dims": list(range(72, 96)),
        "weight": 2.5,
        "tokens": [
            "كوميك", "كوميكس", "ميم", "ميمز", "نكته", "نكت", "سخريه", "ساخر", "ضحك", "مضحك",
            "تريقه", "بوست", "شكلي", "المرتب", "مرتب", "خلص", "الاحد", "المدير", "مدير",
            "امتحانات", "كليه", "هزار", "موقف", "meme", "memes", "funny", "lol", "sarcasm",
            "pov", "تصحي", "تفتح", "ايميل", "محفظه", "اجازه"
        ],
    },
    "breaking_incident": {
        "dims": list(range(96, 120)),
        "weight": 2.5,
        "tokens": [
            "عاجل", "حادث", "تصادم", "حريق", "انهيار", "واقعه", "تفاصيل", "شهود", "عيان",
            "اسعاف", "دايري", "انفجار", "كارثه", "تحقيقات", "بيان", "اصابات", "طريق",
            "سيارات", "مرور", "انقاذ", "مستشفي", "شرطه", "اخلاء", "خساير", "لحظه",
            "breaking", "accident", "incident", "crash", "fire"
        ],
    },
    "economy_news": {
        "dims": list(range(120, 144)),
        "weight": 2.5,
        "tokens": [
            "دولار", "ذهب", "تضخم", "فايده", "بنك", "مركزي", "اسعار", "صرف", "بورصه",
            "اقتصاد", "ارتفاع", "جنيه", "عمله", "استثمار", "توقعات", "قرار", "زياده",
            "هبوط", "قفزه", "تقرير", "inflation", "economy", "gold", "dollar", "rates"
        ],
    },
    "sports_football": {
        "dims": list(range(144, 168)),
        "weight": 2.5,
        "tokens": [
            "مباراه", "ماتش", "هدف", "جول", "اهلي", "زمالك", "ليفربول", "صلاح", "ريال",
            "مدريد", "برشلونه", "دوري", "بطوله", "مدرب", "حكم", "تشكيل", "صفقه", "كاس",
            "ملعب", "جماهير", "فوز", "خساره", "تعادل", "شوط", "لاعب", "نادي", "موسم"
        ],
    },
    "lifestyle_culture": {
        "dims": list(range(168, 192)),
        "weight": 2.2,
        "tokens": [
            "روايه", "قراءه", "كتب", "ادب", "قهوه", "مختصه", "نكهه", "تصوير", "فوتوغرافي",
            "عماره", "سفر", "رحله", "سيوه", "نجوم", "طبيعه", "طبخ", "وصفه", "زراعه", "مشي",
            "متحف", "تنظيم", "دفتر", "هدوء", "صباح", "فجر", "كتاب"
        ],
    },
}

SPECIAL_TOKENS = ["<pad>", "<s>", "</s>", "<unk>", "passage:"]
HASH_BUCKETS = 256  # Deterministic OOV subword/token fallback buckets in vocab


def _varint(value: int) -> bytes:
    if value < 0:
        value &= (1 << 64) - 1
    out = bytearray()
    while True:
        b = value & 0x7F
        value >>= 7
        if value:
            out.append(b | 0x80)
        else:
            out.append(b)
            break
    return bytes(out)


def _tag(field_number: int, wire_type: int) -> bytes:
    return _varint((field_number << 3) | wire_type)


def _f_varint(field_number: int, value: int) -> bytes:
    return _tag(field_number, 0) + _varint(value)


def _f_bytes(field_number: int, data: bytes) -> bytes:
    return _tag(field_number, 2) + _varint(len(data)) + data


def _f_str(field_number: int, text: str) -> bytes:
    return _f_bytes(field_number, text.encode("utf-8"))


def _make_attr_int(name: str, val: int) -> bytes:
    # AttributeProto: name=1, i=3, type=20 (INT=2)
    return _f_str(1, name) + _f_varint(3, val) + _f_varint(20, 2)


def _make_node(op_type: str, name: str, inputs: list[str], outputs: list[str], attrs: list[bytes] = None) -> bytes:
    buf = bytearray()
    for inp in inputs:
        buf += _f_str(1, inp)
    for out in outputs:
        buf += _f_str(2, out)
    buf += _f_str(3, name)
    buf += _f_str(4, op_type)
    for attr in (attrs or []):
        buf += _f_bytes(5, attr)
    return bytes(buf)


def _make_tensor_float(name: str, dims: list[int], values: list[float]) -> bytes:
    raw = struct.pack(f"<{len(values)}f", *values)
    buf = bytearray()
    for d in dims:
        buf += _f_varint(1, d)
    buf += _f_varint(2, 1)  # FLOAT = 1
    buf += _f_str(8, name)
    buf += _f_bytes(9, raw)
    return bytes(buf)


def _make_tensor_int64(name: str, dims: list[int], values: list[int]) -> bytes:
    raw = struct.pack(f"<{len(values)}q", *values)
    buf = bytearray()
    for d in dims:
        buf += _f_varint(1, d)
    buf += _f_varint(2, 7)  # INT64 = 7
    buf += _f_str(8, name)
    buf += _f_bytes(9, raw)
    return bytes(buf)


def _make_value_info(name: str, elem_type: int, dims: list) -> bytes:
    # Dimension: dim_value=1 (int64) or dim_param=2 (string)
    shape_buf = bytearray()
    for d in dims:
        if isinstance(d, int):
            dim_proto = _f_varint(1, d)
        else:
            dim_proto = _f_str(2, str(d))
        shape_buf += _f_bytes(1, dim_proto)
    tensor_type = _f_varint(1, elem_type) + _f_bytes(2, bytes(shape_buf))
    type_proto = _f_bytes(1, tensor_type)
    return _f_str(1, name) + _f_bytes(2, type_proto)


def _deterministic_token_vector(token: str, clusters: list[tuple[list[int], float]]) -> list[float]:
    vec = [0.0] * DIM
    # 1. Semantic cluster basis dimensions (0..191)
    for dims, weight in clusters:
        for d in dims:
            vec[d] += weight

    # 2. Orthogonal lexical hash projection into dims (192..383)
    digest = hashlib.sha256(token.encode("utf-8")).digest()
    for k in range(6):
        idx = 192 + ((digest[k * 2] << 8 | digest[k * 2 + 1]) % 192)
        sign = 1.0 if (digest[12 + k] & 1) == 0 else -1.0
        vec[idx] += sign * 0.55

    norm = math.sqrt(sum(v * v for v in vec))
    if norm > 1e-6:
        vec = [v / norm for v in vec]
    return vec


def build_model(out_dir: str):
    os.makedirs(out_dir, exist_ok=True)

    # Build ordered vocabulary
    token_clusters: dict[str, list[tuple[list[int], float]]] = {}
    vocab: list[str] = list(SPECIAL_TOKENS)
    seen = set(vocab)

    for cluster_cfg in SEMANTIC_CLUSTERS.values():
        for tok in cluster_cfg["tokens"]:
            token_clusters.setdefault(tok, []).append((cluster_cfg["dims"], cluster_cfg["weight"]))
            if tok not in seen:
                vocab.append(tok)
                seen.add(tok)

    # Append 256 deterministic OOV hash buckets so unseen words still project cleanly in ONNX
    for b in range(HASH_BUCKETS):
        tok = f"<hash_{b}>"
        vocab.append(tok)

    # Build embedding matrix [vocab_size, 384]
    flat_weights: list[float] = []
    for idx, tok in enumerate(vocab):
        if tok in ("<pad>", "<s>", "</s>", "passage:"):
            flat_weights.extend([0.0] * DIM)
        elif tok == "<unk>":
            v = [0.0] * DIM
            v[383] = 0.05
            flat_weights.extend(v)
        elif tok.startswith("<hash_"):
            flat_weights.extend(_deterministic_token_vector(tok, []))
        else:
            flat_weights.extend(_deterministic_token_vector(tok, token_clusters.get(tok, [])))

    vocab_size = len(vocab)

    # Initializers
    init_embed = _make_tensor_float("embed_weight", [vocab_size, DIM], flat_weights)
    init_axis_2 = _make_tensor_int64("const_axis_2", [1], [2])
    init_axis_1 = _make_tensor_int64("const_axis_1", [1], [1])

    # Nodes (ONNX opset 14)
    nodes = [
        _make_node("Gather", "gather_embeddings", ["embed_weight", "input_ids"], ["gathered"], [_make_attr_int("axis", 0)]),
        _make_node("Cast", "cast_mask", ["attention_mask"], ["mask_f"], [_make_attr_int("to", 1)]),
        _make_node("Unsqueeze", "unsqueeze_mask", ["mask_f", "const_axis_2"], ["mask_3d"]),
        _make_node("Mul", "apply_mask", ["gathered", "mask_3d"], ["masked"]),
        _make_node("ReduceSum", "pool_sum", ["masked", "const_axis_1"], ["summed"], [_make_attr_int("keepdims", 0)]),
        _make_node(
            "LpNormalization",
            "l2_normalize",
            ["summed"],
            ["embeddings"],
            [_make_attr_int("axis", 1), _make_attr_int("p", 2)],
        ),
    ]

    # GraphProto
    graph = bytearray()
    for n in nodes:
        graph += _f_bytes(1, n)
    graph += _f_str(2, "wave_lite_semantic_embedder")
    graph += _f_bytes(5, init_embed)
    graph += _f_bytes(5, init_axis_2)
    graph += _f_bytes(5, init_axis_1)
    graph += _f_bytes(11, _make_value_info("input_ids", 7, ["batch", "seq"]))
    graph += _f_bytes(11, _make_value_info("attention_mask", 7, ["batch", "seq"]))
    graph += _f_bytes(12, _make_value_info("embeddings", 1, ["batch", DIM]))

    # OperatorSetIdProto (domain="", version=14)
    opset = _f_str(1, "") + _f_varint(2, 14)

    # ModelProto
    model = bytearray()
    model += _f_varint(1, 8)  # ir_version = 8
    model += _f_str(2, "wave-local-builder")
    model += _f_str(3, "1.0.0")
    model += _f_bytes(7, bytes(graph))
    model += _f_bytes(8, opset)

    onnx_path = os.path.join(out_dir, "wave_lite_embedder.onnx")
    vocab_path = os.path.join(out_dir, "wave_lite_vocab.txt")

    with open(onnx_path, "wb") as f:
        f.write(model)
    with open(vocab_path, "w", encoding="utf-8") as f:
        for tok in vocab:
            f.write(tok + "\n")

    print(f"Generated {onnx_path} ({len(model):,} bytes, vocab={vocab_size}, dim={DIM})")


if __name__ == "__main__":
    build_model("app/src/main/assets/models")
