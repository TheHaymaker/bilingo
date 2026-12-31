# Bilingo

**Bilingo** is a stacked bilingual (**Spanish ↔ English**) reading and speaking practice app built with Kotlin, Jetpack Compose, and Material 3.

## What It Does

- **Stacked Bilingual View**: Displays the primary-language sentence in a large top card with the secondary-language equivalent stacked underneath.
- **Word-by-Word Reveal**: Tapping **Read aloud** (Reading mode: Spanish → English) or **Start speaking** (Speaking mode: English → Spanish) streams tokens word-by-word, lighting up each `WordChip` from muted grey to accent color with a spring scale animation.
- **One-Tap Flip**: Tap the bottom **Flip** floating action button to instantly swap primary/secondary languages and toggle between **Reading** and **Speaking** modes.
- **Offline Demo Mode**: Ships with a pure-Kotlin `StreamingEngine` containing 8 curated Spanish/English sentence pairs—no API key or network connection required.
- **Ready-to-Wire Skeletons**: Includes `GeminiClient` (streaming HTTP client backed by `BilingoStore`), `AudioRecorder` (16 kHz mono PCM16 `AudioRecord` capture), and `TinyAsrBridge` + reference JNI C/C++ files (`app/src/main/cpp/tinyasr_jni.{h,cpp}`).

## Requirements

- **Gradle 8.9**
- **Android Gradle Plugin (AGP) 8.7.3**
- **Kotlin 2.0.21**
- **JDK 17**
- **Android SDK 35** (`minSdk 26`, `targetSdk 35`)

## Opening in Android Studio

1. Launch **Android Studio** (Ladybug / 2024.2 or newer recommended).
2. Choose **File → Open...** and select the `bilingo` directory.
3. Let Gradle sync finish (Android Studio reads `gradle/wrapper/gradle-wrapper.properties` and uses Gradle 8.9 + JDK 17).
4. Select an Android emulator or connected device (API 26+) and click **Run**.

## Building the Debug APK

If the Gradle wrapper script (`./gradlew`) is not yet generated in your clone, generate it once with Gradle 8.9 installed:

```bash
gradle wrapper --gradle-version 8.9
```

Then build the debug APK:

```bash
./gradlew assembleDebug
```

The APK will be written to:

```text
app/build/outputs/apk/debug/app-debug.apk
```

## Installing on a Phone

### Option 1: Install via ADB (USB or Wireless Debugging)

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### Option 2: Sideload Directly on the Phone

1. Copy `app/build/outputs/apk/debug/app-debug.apk` to your Android phone (via USB, Drive, AirDrop alternative, etc.).
2. Open the APK from your phone's Files app.
3. When prompted, allow **Install unknown apps** for the Files app in Android Settings and tap **Install**.

## Wiring

Bilingo ships **with TinyASR compiled in** (`libtinyasr_jni.so`, arm64-v8a) and the INT4 EN/ES model bundled in `assets/`, plus the Gemini (SSE + Live WebSocket) paths.

### On-Device Speech (TinyASR) — the default path

- **Read aloud** (Reading mode, ES → EN): mic audio (16 kHz mono PCM) streams through `AudioRecorder` → `TinyAsrBridge.nativePush` (TinyASR `es` session). Recognized Spanish words are matched against the sentence and the English `WordChip`s light up progressively; the live transcript is shown as "Heard: …".
- **Start speaking** (Speaking mode, EN → ES): TinyASR `en` session transcribes your English (shown in the top card, "Heard on-device"). The Spanish translation streams underneath: via Gemini when an API key is saved, otherwise matched against the built-in sentence bank offline.
- The model is extracted once to `filesDir/tinyasr/` and loaded with `tinyasr_load_file` (streams tensors, low RAM); the capture thread is pinned to big cores and worker threads set via `tinyasr_set_threads`.
- If the `.so` is missing or the model fails to load, the app falls back to the offline `StreamingEngine` demo automatically.

### Gemini (optional, requires a key)

- Tap **Key** in the top bar to save your Gemini API key (persisted in `BilingoStore` / `bilingo.prefs`).
- **Live** toggle + Speaking mode → `GeminiClient.streamCoach(...)` (`gemini-2.0-flash:streamGenerateContent` SSE) streams a colloquial Spanish translation/coaching note.
- **Live Voice Mic (Gemini Live WS)** → `GeminiLiveClient` opens a `BidiGenerateContent` WebSocket (`gemini-2.5-flash-native-audio-preview`), streaming 16 kHz PCM audio chunks and rendering captions.

### Building `libtinyasr_jni.so` (`arm64-v8a`) — already committed

The prebuilt `.so` lives at `app/src/main/jniLibs/arm64-v8a/libtinyasr_jni.so` and Gradle packages it automatically. To rebuild it:

1. TinyASR source at `~/tinyasr-src` (`git clone https://github.com/dkaraush/tinyasr`), Rust with `rustup target add aarch64-linux-android`, Android NDK, CMake 3.22+.
2. Run:

```bash
export ANDROID_NDK_HOME="$HOME/Library/Android/sdk/ndk/<version>"
./app/src/main/cpp/build_native.sh
```

The script builds `libtinyasr.a` (`--features c-api`) for `aarch64-linux-android`, stages headers, and compiles `tinyasr_jni.cpp` into `libtinyasr_jni.so` via the NDK toolchain.

### Offline translation (OPUS-MT, no network)

On-device neural machine translation for off-script speech uses quantized ONNX OPUS-MT models via
ONNX Runtime (`com.microsoft.onnxruntime:onnxruntime-android`), with Google SentencePiece
(`libspm_jni.so`) for tokenization:

- `app/src/main/java/com/bilingo/mt/OfflineTranslator.kt` — greedy Marian decode (encoder →
  autoregressive decoder, `decoder_start=65000`, `eos=0`, `vocab=65001`), lazily loads the
  direction in use and evicts the other to bound RAM.
- `app/src/main/java/com/bilingo/mt/SpmBridge.kt` + `app/src/main/cpp/spm/spm_jni.cpp` —
  SentencePiece encode/decode JNI (built with `app/src/main/cpp/spm/build_spm.sh`).
- Bundled assets `app/src/main/assets/mt/{es-en,en-es}/` — `encoder_model_quantized.onnx`,
  `decoder_model_quantized.onnx`, `source.spm`, `target.spm`, `vocab.json` (Xenova/opus-mt-es-en
  and opus-mt-en-es; ~110 MB per direction).

Flow: Reading mode off-script (Spanish speech) → es→en; Speaking mode off-script (English speech)
→ en→es. Uses Gemini when an API key is set, otherwise the on-device model. The 221 MB of models +
ORT/SentencePiece make the debug APK ~390 MB.

### Model assets

`app/src/main/assets/en-es-it-pt.tzf` (37 MB, INT4 multilingual EN/ES/IT/PT model from dkaraush/tinyasr `models/`) and `app/src/main/assets/silero_vad.onnx` (2.2 MB VAD) — committed in the repo.

## Roadmap

- Streaming word-level alignment of the spoken Spanish with the English chips (uses TinyASR word timestamps).
- Gemini Live audio-out playback scaffold (`onAudioPcm` is already wired for an `AudioTrack` sink).
- Dynamic sentence generation from Gemini for endless practice.
