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

## Set Scout as Your Default Digital Assistant

To launch Scout's Trigger Assistant overlay with your power button or corner swipe:

1. Open your phone's **Settings**.
2. Go to **Apps → Default apps → Digital assistant app** (on some phones: **Device assistance app**).
3. Tap **Default digital assistant app** and select **Scout**.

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

AI models are **not** bundled inside the APK. Download the models below on your phone, then import them inside Scout:

### 1. Offline AI Studio & PDF Summarizer (Gemma 3 1B)
- **Model**: `gemma3-1b-it-int4.task` (~529 MB, INT4 quantized for 3–4 GB RAM phones)
- **Direct Download**: [gemma3-1b-it-int4.task (Hugging Face)](https://huggingface.co/litert-community/Gemma3-1B-IT/resolve/main/gemma3-1b-it-int4.task?download=true) *(or browse [litert-community/Gemma3-1B-IT](https://huggingface.co/litert-community/Gemma3-1B-IT))*
- **How to set up**:
  1. Open Scout → **Settings** (top-right gear) → **AI & Device** → **Local AI Model**.
  2. Tap **Import Model (.task)** and select `gemma3-1b-it-int4.task`.
  3. Tap **Test Local AI Model** in **Tools → Photo & AI** to verify it loads cleanly.
  4. Use **AI** tab for chat, or **Library → Documents → Open** for **Quick Summary**, **Key Points**, and **Ask PDF** (with **Run OCR** for scanned PDFs).

### 2. Magic Eraser — AI Inpainting (LaMa ONNX)
- **Model**: `lama_fp32.onnx` (~196 MB, `512×512` input)
- **Direct Download**: [lama_fp32.onnx (Hugging Face — Carve/LaMa-ONNX)](https://huggingface.co/Carve/LaMa-ONNX/resolve/main/lama_fp32.onnx?download=true)
- **How to set up**:
  1. Open Scout → **Tools → Photo & AI → Image Inpainting AI (ONNX)**.
  2. Tap **Import ONNX Model** and select `lama_fp32.onnx`.
  3. Open **Magic Eraser**, pick a photo, brush over an object (or use **Auto**), and tap **Erase**.

### 3. Magic Eraser — Auto Object Selection (MobileSAM ONNX)
- **Models**: `mobile_sam_image_encoder.onnx` and `sam_mask_decoder_single.onnx`
- **Source**: Exported from [ChaoningZhang/MobileSAM](https://github.com/ChaoningZhang/MobileSAM)
- **How to set up**:
  1. Open **Magic Eraser**, pick a photo, and switch to the **Auto** tab.
  2. Import `mobile_sam_image_encoder.onnx` (**Encoder**) and `sam_mask_decoder_single.onnx` (**Decoder**).
  3. Tap any object on the photo to select it, or tap **Find All**, then tap **Erase Selected**.

### AI Performance Profiles
In **Settings → AI & Device → AI Performance Profile**, choose **Auto**, **Lite** (recommended for 3–4 GB RAM Phones), **Balanced**, or **Advanced**.
