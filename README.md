# Scout — Offline Personal AI Assistant (`v1.4.0-llm`)

**Scout** is a 100% offline, privacy-first Android personal assistant. It declares **zero `INTERNET` permission** in its manifest—your notes, documents, photos, voice commands, and AI chats never leave your phone.

---

## Downloads (v1.4.0-llm)

| Build | Recommended For | Size | SHA-256 |
|---|---|---|---|
| **`scout-v1.4.0-llm-universal-release.apk`** *(Standard — Main Download)* | **Most users** (ARM64 & ARMv7; import AI models later) | **177.17 MB** | `fd4b4d61c6c5081d98fa8081ae02c27c5dfd05971c6c454e64d693c85e108bba` |
| **`scout-v1.4.0-llm-full-universal-release.apk`** *(Full All-in-One)* | **Everything pre-bundled** (Gemma + LaMa + MobileSAM; needs ~2.5 GB free space) | **947.13 MB** | `9f1e2fbd65e65839c9eb2274c423e4bad9177938a24d7579ce8e8c04b33a0c52` |
| `scout-v1.4.0-llm-arm64-v8a-release.apk` *(Standard)* | Modern 64-bit Android phones only | **62.28 MB** | `c0365726bd9d5927909d0d24ba82e5a3350c778eaa88b8b18f375675e7f03184` |
| `scout-v1.4.0-llm-armeabi-v7a-release.apk` *(Standard)* | Older 32-bit Android phones only | **49.09 MB** | `c943e9b508c123a7a9717a5dcb96101bfc07aa812212d33bd91e3b26317d5569` |

> **Not sure which one to pick?** Download **`scout-v1.4.0-llm-universal-release.apk`** (or the **Full** APK if you want all AI models pre-installed).

Download from the [GitHub Releases](https://github.com/F4thih/Scout/releases/latest) page.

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
In **Settings → AI & Device → AI Performance Profile**, choose **Auto**, **Lite** (recommended for 3–4 GB RAM phones like Moto G05), **Balanced**, or **Advanced**.

---

## Privacy & Permissions

- **Zero `INTERNET` permission**: Scout cannot send or receive data over the network.
- **Local Encryption**: Notes, reminders, and PINs are stored locally in Room SQLite with **AES-256-GCM** encryption backed by Android KeyStore.
- **Why permissions are requested**:
  - **Alarms & Notifications**: Schedule offline reminders and full-screen alarms.
  - **Microphone (optional)**: Offline speech recognition when you tap the mic button.
  - **Storage / Document Picker (SAF)**: Open only the files and photos you explicitly pick.

---

## Known Limitations

- Local LLM inference on 3–4 GB RAM phones runs on CPU and can take several seconds per response; models auto-unload after 2 minutes of inactivity to keep your phone responsive.
- The **Full All-in-One** APK (~947 MB) extracts bundled models to app storage on first launch and requires ~2.5 GB of free storage.

---

## Build from Source (Developers)

1. Install **JDK 17** and Android SDK (compileSdk 35, minSdk 26).
2. Clone the repository:
   ```bash
   git clone https://github.com/F4thih/Scout.git
   cd Scout
   ```
3. Build the Standard APKs:
   ```bash
   ./gradlew assembleStandardRelease
   ```
4. Run unit tests:
   ```bash
   ./gradlew testStandardDebugUnitTest
   ```

*(To build the Full Edition locally, place the 4 model files in `app/src/full/assets/bundled_models/` and run `./gradlew assembleFullRelease`.)*

---

## Contributing & License

- Contributions are welcome! See [CONTRIBUTING.md](CONTRIBUTING.md), [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md), and [SECURITY.md](SECURITY.md).
- Scout's source code is licensed under the **MIT License** ([LICENSE](LICENSE)).
- Third-party libraries and AI model licenses (including proprietary offline Google ML Kit Text Recognition and Gemma Terms of Use) are documented in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
