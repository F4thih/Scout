# Scout — Offline Personal AI Assistant (`v1.4.0-llm`)

**Scout** is a 100% offline, privacy-first Android personal assistant. It declares **zero `INTERNET` permission** in its manifest—your notes, documents, photos, voice commands, and AI chats never leave your phone.

---

## Downloads (v1.4.0-llm)

| Build | Recommended For | Size | SHA-256 |
|---|---|---|---|
| **`scout-v1.4.0-llm-universal-release.apk`** *(Main Download)* | **Everyone** (supports both 64-bit ARM64 & 32-bit ARMv7 phones) | **177.17 MB** | `fd4b4d61c6c5081d98fa8081ae02c27c5dfd05971c6c454e64d693c85e108bba` |
| `scout-v1.4.0-llm-arm64-v8a-release.apk` | Modern 64-bit Android phones (smaller download) | **62.28 MB** | `c0365726bd9d5927909d0d24ba82e5a3350c778eaa88b8b18f375675e7f03184` |
| `scout-v1.4.0-llm-armeabi-v7a-release.apk` | Older 32-bit Android phones | **49.09 MB** | `c943e9b508c123a7a9717a5dcb96101bfc07aa812212d33bd91e3b26317d5569` |

> **Not sure which one to pick?** Download **`scout-v1.4.0-llm-universal-release.apk`**.

### Why is the APK larger now?
Scout bundles native C++ engines for **MediaPipe GenAI** (local LLM), **ONNX Runtime** (LaMa inpainting & MobileSAM segmentation), and **ML Kit Text Recognition** (offline OCR for scanned PDFs). The Universal APK includes native libraries for multiple CPU architectures so it works out of the box on almost any Android phone; the ARM64 and ARMv7 builds include only one architecture each to save space.

---

## Beginner Installation Guide

1. **Download** `scout-v1.4.0-llm-universal-release.apk` from the GitHub Release page.
2. **Open the `.apk` file** from your browser downloads or Files app.
3. If prompted, tap **Settings** → enable **Allow from this source** (Install unknown apps) for your browser or Files app, then go back and tap **Install**.
4. **Common issues**:
   - *"App not installed as package appears to be invalid"*: Re-download the APK or use the **Universal** build.
   - *"App not installed"*: Uninstall any older debug build (`com.pocketcore.assistant.debug`) if you are switching to the release build, or free up ~300 MB of storage.

---

## Features

- **Field Notes UI**: Editorial serif headings, warm dark & light themes, hairline list rows, and bottom navigation (`Home`, `AI`, `Library`, `Tools`).
- **Offline AI Studio**: Chat with an on-device Gemma model, stream replies, stop generation, copy, or save replies directly as Notes.
- **Document Studio & Offline OCR**: Open PDF, DOCX, PPTX, XLSX, TXT, and CSV files. Includes page-by-page **Offline OCR** for scanned PDFs, **Quick Summary**, **Key Points**, and **Ask PDF**.
- **Magic Eraser & Photo Editor**: Remove unwanted objects with **LaMa ONNX** inpainting and **MobileSAM** tap-to-select / **Find All** segmentation, plus **Move / Zoom** (`1x–4x` pinch & pan), **Crop**, **Adjust** (brightness, contrast, saturation), **Filters**, and **Undo/Redo**.
- **Notes, Reminders & Alarms**: AES-256-GCM encrypted Notes with PIN lock and photo attachments; offline Reminders; Alarm groups with repeat days and full-screen Alarm Ring screen.
- **Trigger Assistant Overlay**: Quick-launch overlay with **Pick Doc**, **Magic Eraser**, **Note**, and **Alarm** shortcuts.
- **Backup & Restore**: Export and import encrypted notes and reminders as JSON.

---

## AI Model Setup (Optional, Downloaded Separately)

AI models are **not** bundled inside the APK. Import them inside Scout via **Settings → AI & Device → Local AI Model** or **Tools → Photo & AI**:

1. **Local LLM (Gemma 3 1B INT4)**:
   - Source: [litert-community/Gemma3-1B-IT](https://huggingface.co/litert-community/Gemma3-1B-IT)
   - Import the `.task` file via **Local AI Model → Import**.
2. **Magic Eraser Inpainting (LaMa ONNX)**:
   - Import a `512×512` `lama_fp32.onnx` model via **Tools → Photo & AI → Image Inpainting AI (ONNX)**.
3. **Auto Object Selection (MobileSAM ONNX)**:
   - Import `mobile_sam_image_encoder.onnx` and `sam_mask_decoder_single.onnx` inside **Magic Eraser → Auto**.

### AI Performance Profiles
In **Settings → AI & Device → AI Performance Profile**, choose **Auto**, **Lite** (recommended for 3–4 GB RAM phones like Moto G05), **Balanced**, or **Advanced**.
