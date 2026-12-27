# Scout — Complete Capability Audit (`v1.4.0-llm`)

**Repository:** `https://github.com/F4thih/Scout`  
**Package / Application ID:** `com.pocketcore.assistant` (`com.pocketcore.assistant.debug` for debug builds)  
**Target / Min SDK:** `minSdk = 26` (Android 8.0), `targetSdk = 35`, `compileSdk = 35`  
**Build Variants:** `standard` (models imported by user) and `full` (models bundled in `assets/bundled_models/`), each with `debug` and `release` + ABI splits (`arm64-v8a`, `armeabi-v7a`, `universal`).

---

## 1. Complete Feature Inventory

### A. AI Assistant & Chat
- **AI Studio (4-tab main app → `AI` tab)**:
  - *What it does:* Conversational chat with the on-device Gemma LLM, streaming token-by-token responses, Stop generation, Copy response, Save as Note, and quick chips (`Summarize Doc`, `Draft Reply`, `Action Plan`, `Proofread`).
  - *How to access:* Bottom bar → **AI**, or Home → **AI Studio**.
  - *Tech:* MediaPipe GenAI (`com.google.mediapipe:tasks-genai:0.10.22`), `LocalLlmManager.generateStream`.
  - *Offline:* 100% offline.
  - *Limitations:* Single-turn prompt per message (no multi-turn chat history array passed to Gemma in AI Studio); CPU inference on 4 GB RAM devices takes several seconds per reply.

### B. Context-Aware Assistant & Android Integration
- **Assistant Overlay (`AssistantOverlayActivity.kt`)**:
  - *What it does:* Translucent bottom-sheet overlay triggered via Android `ASSIST` / `VOICE_COMMAND` (power button / corner swipe), Quick Settings Tile (`PocketCoreTileService`), `ACTION_SEND` (Share Sheet), or `ACTION_PROCESS_TEXT` (selected text).
  - *Dynamic Smart Action Menu:*
    - **PDF / Document (shared or currently open in Document Studio via `ScoutContextEngine`)**: *Quick Summary*, *Key Points*, *Explain Simply*, *Important Dates*, *Action Items*, *Generate Qs*, plus follow-up Q&A (`Ask about this document...`) carrying prior answer context.
    - **Selected / Shared Text**: *Explain*, *Simplify*, *Summarise*, *Rewrite*, *Translate*, *Key Info*, plus follow-up Q&A.
    - **Shared Image (`image/*`)**: *Extract Text (OCR)* via offline ML Kit Text Recognition, and *Magic Eraser* shortcut; extracted OCR text becomes available for Gemma follow-up questions.
    - **No Context**: Quick-launch chips (*Pick Doc*, *Magic Eraser*, *Note*, *Alarm*) + command bar with offline speech recognition and TTS feedback.
  - *Offline:* 100% offline.
  - *Limitations:* Cannot inspect other apps' screens without explicit Share / Process Text / in-app context (by design, no AccessibilityService screen scraping).

### C. PDF & Document Handling
- **Document Studio (`DocumentStudioDialog.kt`, `DocumentParser.kt`)**:
  - *What it does:* Opens `PDF`, `DOCX`, `PPTX`, `XLSX`, `TXT`, and `CSV` via Android Storage Access Framework (SAF). Provides a **Reader** tab (white-background PDF page rendering + Prev/Next page navigation) and an **AI Studio** tab (*Quick Summary*, *Detailed Summary*, *Key Points*, *Ask PDF* with `[Page N]` citations and prior-answer context, *Stop*, *Copy*, *Save as Note*).
  - *How to access:* **Library → Documents → Open**, **Home → Documents**, **Tools → Photo & AI → Document Summarizer**, or Overlay → **Pick Doc**.
  - *Offline:* 100% offline (`com.tom-roush:pdfbox-android:2.0.27.0`).

### D. OCR & Text Extraction
- **Offline Scanned PDF & Image OCR**:
  - *What it does:* Detects scanned PDFs with no embedded text and displays a **Run OCR** banner (page-by-page offline ML Kit Text Recognition). Also runs on shared images in `AssistantOverlayActivity`.
  - *Tech:* `com.google.mlkit:text-recognition:16.0.1` (bundled offline Latin recognizer).
  - *Limitations:* Proprietary Google binary SDK (see `THIRD_PARTY_NOTICES.md`), even though it executes 100% offline.

### E. AI Models & On-Device Inference
- **Local LLM (`LocalLlmManager.kt`)**: Gemma 3 1B INT4 (`gemma3-1b-it-int4.task`, ~529 MB). Auto-unloads after 2 minutes of inactivity and on `MainActivity.onStop()`.
- **LaMa Inpainting (`InpaintingModelManager.kt`)**: `lama_fp32.onnx` (~198 MB, `512×512` ONNX Runtime CPU).
- **MobileSAM Segmentation (`ObjectSegmentationManager.kt`)**: `mobile_sam_image_encoder.onnx` (~27 MB) + `sam_mask_decoder_single.onnx` (~16 MB).
- **Bundled Model Extraction (`BundledModelExtractor.kt`)**: In `full` builds, extracts all 4 models from `assets/bundled_models/` to `filesDir` on first launch and registers paths in `scout_prefs`. Exposes `isExtracting: StateFlow<Boolean>`.
- **AI Performance Profiles (`AiResourceCoordinator.kt`)**: `AUTO`, `LITE`, `BALANCED`, `ADVANCED` (selectable in **Settings → AI & Device** and **Tools → Photo & AI**). Enforces exclusive model residency on non-Advanced profiles.

### F. Magic Eraser & Object Removal (`MagicEraserEditor.kt`, `MagicEraserHelper.kt`)
- *What it does:* Removes unwanted objects from photos using either **Erase** (manual brush, Add/Deselect, Undo/Redo stroke, Clear) or **Auto** (MobileSAM tap-to-select + **Find All** multi-object masks + **Erase Selected**), powered by LaMa ONNX inpainting (with legacy pixel-neighborhood fallback if no ONNX model is imported).
- *Zoom & Pan:* Dedicated **Move / Zoom** toggle (`ZoomIn` icon in top bar) for 1-finger pan, 2-finger pinch (`1x–4x`), double-tap reset, and `100%` reset button.

### G. Photo Editor (`MagicEraserEditor.kt`)
- *What it does:* 6-tab editor (**Erase**, **Auto**, **Crop**, **Adjust**, **Filters**, **More**) with top-bar **Undo Edit / Redo Edit**, **Before / After** toggle, and **Save** (exports to `Pictures/Scout`).

### H. Notes & Productivity (`MainActivity.kt` → `NotesListView`, `NoteFullScreenDialog`, `PinLockDialog`)
- *What it does:* Encrypted local notes with search, image attachments, PIN lock, and in-editor AI chips (*Summarize*, *To-Do List*, *Polish* with *Apply to Note*). Locked notes require PIN verification before opening or deleting.

### I. Reminders & Alarms (`MainActivity.kt` → `RemindersListView`, `AlarmsGroupView`, `AlarmRingActivity.kt`)
- *What it does:* Offline Reminders (Upcoming/Completed, search, Repeat: Once/Daily/Weekly, native Date & Time pickers, auto-purge of passed one-time reminders) and Alarm Groups (create/rename/toggle/delete groups, per-alarm weekday chips `M T W T F S S`, full-screen `AlarmRingActivity` with `56.dp` Dismiss & Snooze 5 min).

### J. File Management & Backup (`BackupHelper`)
- *What it does:* SAF-based JSON export and restore of encrypted notes and reminders (**Settings → Backup & Restore**).

### K. Settings & Customisation (`AppSettingsView` in `MainActivity.kt`)
- *What it does:* Inline `ScoutSegmented` controls for **Appearance & Theme** (`System`, `Dark`, `Light`), **Assistant Trigger Input** (`Voice`, `Keyboard`), and **AI Performance Profile** (`Auto`, `Lite`, `Balanced`, `Advanced`), plus **Backup & Restore**, **Installed Modules**, and **Local AI Model** management.

### L. Privacy & Security
- **Zero `INTERNET` permission** in `AndroidManifest.xml`.
- **AES-256-GCM** encryption backed by Android KeyStore (`SecurityHelper`) for notes, reminders, command logs, and Note PINs.

---

## 2. Implementation Status

| Feature | Status | Evidence |
|---|---|---|
| **Field Notes UI (Home, AI, Library, Tools, Settings)** | **Fully implemented and verified** | Source + Moto G05 (`ZY32LDQ5FP`) Dark/Light/font-scale screenshots |
| **Trigger Assistant Routing (`onNewIntent`, Pick Doc, Magic Eraser, Note, Alarm)** | **Implemented, compiled, installed** | `MainActivity.kt`, `AssistantOverlayActivity.kt`, `ScoutScreens.kt` |
| **Context-Aware Overlay (PDF, Selected Text, Image OCR, Follow-up Q&A)** | **Implemented & unit-tested; needs on-device QA** | `AssistantOverlayActivity.kt`, `assembleStandardDebug` + `testStandardDebugUnitTest` passed |
| **Magic Eraser Move / Zoom Toggle** | **Implemented, compiled, installed** | `MagicEraserEditor.kt` |
| **Full Edition Bundled Model Extraction** | **Implemented & built (`assembleFullRelease`)** | `BundledModelExtractor.kt` |
| **Legacy `CommandView` / `MagicEraserDialog` in `MainActivity.kt`** | **Unreachable legacy code** | Retained per instructions |

---

## 3. Technical Architecture

- **Language & UI:** Kotlin `2.0.21`, Jetpack Compose (BOM `2024.10.01`, Material 3), `FontFamily.Serif` + Sans-Serif (`Theme.kt`, `ScoutDesignSystem.kt`).
- **Architecture:** Single-`Activity` (`MainActivity`) with `AssistantViewModel` + Room SQLite (`PocketCoreDatabase`), plus `AssistantOverlayActivity` (`singleInstance`) and `AlarmRingActivity`.
- **AI & Media Engines:** MediaPipe GenAI `0.10.22`, ONNX Runtime Android `1.20.0`, ML Kit Text Recognition `16.0.1`, PDFBox Android `2.0.27.0`.
- **Offline Guarantee:** `AndroidManifest.xml` declares **0 `INTERNET` permissions**.

---

## 4. Known Limitations & Technical Bottlenecks

1. **`isMinifyEnabled = false` & Debug Keystore Signing:** Release builds are currently unminified and signed with the `debug` keystore (`app/build.gradle.kts`), which can trigger Play Protect warnings on some devices.
2. **`MainActivity.kt` Size (~3,380 lines):** `NotesListView`, `RemindersListView`, `AlarmsGroupView`, `AppSettingsView`, `AiHubView`, and unreachable legacy `CommandView` / `MagicEraserDialog` still live in `MainActivity.kt`.
3. **Synchronous Bitmap Decoding in Notes:** `NoteFullScreenDialog` decodes attached images with `BitmapFactory.decodeFile(path)` without `inSampleSize` downsampling.
4. **Release Keystore:** Not yet configured for production signing.

---

## 5. Suggested Future Improvements

1. **Enable R8/ProGuard (`isMinifyEnabled = true`, `isShrinkResources = true`)** and configure a **dedicated `.jks` release keystore**.
2. **Split `MainActivity.kt`** into `NotesScreen.kt`, `ToolsScreen.kt`, and `SettingsScreen.kt` and remove dead legacy composables.
3. **Room FTS4/FTS5 Full-Text Search** across Notes and cached Document text.
4. **Receipt / Document Quick-Scan** in Tools (Camera/Photo → ML Kit OCR → Gemma structured Note/Reminder).
5. **Scheduled Automatic Local Backups** via `WorkManager` to a user-selected SAF folder.
