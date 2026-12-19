# Third-Party Notices & Licenses

Scout's own source code is licensed under the **MIT License** (see `LICENSE`). Scout also uses third-party libraries and optional AI models with their own licenses:

## Open-Source Libraries

- **AndroidX / Jetpack Compose / Material 3 / Room / Lifecycle / WorkManager** — Apache License 2.0
- **Kotlin Standard Library & Coroutines** — Apache License 2.0
- **Google MediaPipe GenAI (`com.google.mediapipe:tasks-genai`)** — Apache License 2.0
- **ONNX Runtime Android (`com.microsoft.onnxruntime:onnxruntime-android`)** — MIT License
- **Apache PDFBox Android (`com.tom-roush:pdfbox-android`)** — Apache License 2.0

## Proprietary / Non-FOSS Components

- **Google ML Kit Text Recognition (`com.google.mlkit:text-recognition`)** — Subject to the **Google APIs Terms of Service** (proprietary binary SDK, even though it runs offline on-device).

## Optional Separately Downloaded AI Models

These models are **not** bundled in the APK and are downloaded separately by the user:

- **Gemma 3 1B IT (`gemma3-1b-it-int4.task`)** — Governed by the **Gemma Terms of Use** (not an OSI-approved FOSS license).
- **LaMa ONNX (`lama_fp32.onnx`)** — Based on [saic-mdal/lama](https://github.com/advimman/lama) (Apache License 2.0).
- **MobileSAM (`mobile_sam_image_encoder.onnx`, `sam_mask_decoder_single.onnx`)** — Based on [ChaoningZhang/MobileSAM](https://github.com/ChaoningZhang/MobileSAM) (Apache License 2.0).
