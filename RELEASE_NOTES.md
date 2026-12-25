# Scout v1.4.0-llm — Field Notes Release

> "This update took me around 10 hours to complete, even with AI-assisted coding. This is a vibe-coded project, and I'm still learning and building as I go. It's been a massive update, and I hope you enjoy exploring what I've built. Thank you for trying Scout and supporting the project."

---

## Which Download Should I Choose?

### Standard Edition *(Recommended for most users — smaller download, import AI models later)*
- **`scout-v1.4.0-llm-universal-release.apk`** (**177.17 MB**) — Works on both 64-bit (ARM64) and 32-bit (ARMv7) Android phones.
  - SHA-256: `fd4b4d61c6c5081d98fa8081ae02c27c5dfd05971c6c454e64d693c85e108bba`
- `scout-v1.4.0-llm-arm64-v8a-release.apk` (**62.28 MB**) — Modern 64-bit Android phones only.
  - SHA-256: `c0365726bd9d5927909d0d24ba82e5a3350c778eaa88b8b18f375675e7f03184`
- `scout-v1.4.0-llm-armeabi-v7a-release.apk` (**49.09 MB**) — Older 32-bit Android phones only.
  - SHA-256: `c943e9b508c123a7a9717a5dcb96101bfc07aa812212d33bd91e3b26317d5569`

### Full All-in-One Edition *(Everything pre-bundled — Gemma 3 1B + LaMa + MobileSAM included)*
- **`scout-v1.4.0-llm-full-universal-release.apk`** (**947.13 MB**) — Ready out of the box with all offline AI models included (works on ARM64 & ARMv7; requires ~2.5 GB free phone storage).
  - SHA-256: `9f1e2fbd65e65839c9eb2274c423e4bad9177938a24d7579ce8e8c04b33a0c52`

---

## What's New in v1.4.0-llm

- **Complete Field Notes UI Redesign**: New serif headings, dark & light themes, hairline list rows, bottom navigation, and bottom-sheet editors.
- **Offline AI Studio**: Local Gemma 3 1B inference via MediaPipe GenAI with streaming, stop generation, and Save as Note.
- **Document Studio + Offline OCR**: PDF, DOCX, PPTX, XLSX, TXT, and CSV support with page-by-page ML Kit OCR for scanned PDFs.
- **Magic Eraser + Photo Editor**: LaMa ONNX inpainting, MobileSAM tap-to-select & Find All, Move/Zoom mode (`1x–4x` pinch, 1-finger pan, double-tap reset), Crop, Adjust, Filters, and Undo/Redo.
- **Trigger Assistant Fixes**: Direct routing for Pick Doc, Magic Eraser, Note, and Alarm, including `onNewIntent` support.
- **100% Offline**: Zero `INTERNET` permission.
