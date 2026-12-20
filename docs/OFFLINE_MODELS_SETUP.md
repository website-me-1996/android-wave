# التثبيت المحلي للنماذج (Offline Models Setup) — تطبيق موجة (WAVE)

يعمل محرك الذكاء الاصطناعي في تطبيق **موجة** بالكامل على الجهاز دون أي اتصال سحابي أو مفاتيح API.
لتقليل حجم ملف APK الأساسي، لا يتم تضمين أوزان النماذج الضخمة مباشرةً داخل مستودع الكود؛ وفي حال غيابها يوضح التطبيق ذلك بشفافية في شاشة **الخصوصية والذكاء المحلي** ويعتمد على المحلل الدلالي الاحتياطي المحلي حتى يتم تثبيت ملفات ONNX.

---

## 1. نموذج التضمين الدلالي: Multilingual E5 Small (INT8 ONNX)

- **الترخيص:** MIT License (`intfloat/multilingual-e5-small`).
- **الأبعاد:** 384 بُعدًا، يدعم العربية (الفصحى والمصرية) والإنجليزية والمحتوى المختلط.

### خطوات التحويل الكمي (INT8) على جهاز التطوير:

```bash
pip install optimum[onnxruntime] transformers onnxruntime

# 1. تصدير النموذج إلى صيغة ONNX
optimum-cli export onnx \
  --model intfloat/multilingual-e5-small \
  --task feature-extraction \
  ./e5_small_onnx

# 2. التحويل الكمي INT8 المناسب لمعالجات ARM64 في Android
optimum-cli onnxruntime quantize \
  --onnx_model ./e5_small_onnx \
  --avx2 \
  -o ./e5_small_int8_out
```

أعد تسمية ملف النموذج الناتج إلى:
- `e5_small_int8.onnx`
- وملف المفردات إلى `e5_vocab.txt` (رمز واحد في كل سطر).

---

## 2. نموذج استخراج النصوص من الصور: PaddleOCR (عربي وإنجليزي ONNX)

- **الترخيص:** Apache License 2.0 (PaddleOCR).
- حوّل نموذج التعرف العربي (`arabic_PP-OCRv3_rec` أو `arabic_PP-OCRv4_rec`) عبر `paddle2onnx`:

```bash
pip install paddle2onnx
paddle2onnx \
  --model_dir ./arabic_PP-OCRv3_rec_infer \
  --model_filename inference.pdmodel \
  --params_filename inference.pdiparams \
  --save_file paddle_ocr_rec_ar.onnx \
  --opset_version 14
```

المرفقات المطلوبة:
- `paddle_ocr_rec_ar.onnx`
- `arabic_dict.txt` (قاموس الأحرف العربية والإنجليزية المرفق مع PaddleOCR).

---

## 3. طرق التثبيت دون اتصال داخل تطبيق موجة

### الطريقة أ (مباشرة من داخل التطبيق — بدون أذونات تخزين واسعة):
1. انسخ ملفات `.onnx` و `.txt` إلى مجلد `Downloads` على هاتف Android.
2. افتح تطبيق **موجة** -> **الإعدادات** -> **الخصوصية والذكاء المحلي**.
3. اضغط على **استيراد** بجانب النموذج المطلوب واختر الملف عبر منتقي الملفات الرسمي في Android (SAF).
4. يتحقق التطبيق تلقائيًا ويحمّل النموذج عبر `ONNX Runtime Mobile` فورًا.

### الطريقة ب (التضمين المسبق داخل حزمة APK عند البناء):
ضع الملفات داخل المجلد:
`app/src/main/assets/models/`
- `e5_small_int8.onnx`
- `e5_vocab.txt`
- `paddle_ocr_rec_ar.onnx`
- `arabic_dict.txt`

ثم أعد بناء الحزمة. سينسخها `LocalModelRegistry` تلقائيًا عند أول تشغيل إلى مجلد التطبيق الخاص.

---

## 4. إشعارات التراخيص مفتوحة المصدر

- **ONNX Runtime Mobile**: MIT License — Microsoft Corporation.
- **Multilingual E5 Small**: MIT License — Microsoft / intfloat.
- **PaddleOCR**: Apache License 2.0 — PaddlePaddle Authors.
