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

Bilingo ships with both the **offline demo engine** (`StreamingEngine`) and real **TinyASR (on-device STT)** + **Gemini (SSE + Live WebSocket)** paths wired into the app.

### Offline Demo vs. Live Mode

- **Default (No API Key)**: The app runs completely offline on `StreamingEngine` with word-by-word `WordChip` reveal animations and the one-tap **Flip** FAB.
- **Live Mode**: Tap **Key** in the top bar to save your Gemini API key (persisted locally in `BilingoStore` / `bilingo.prefs`) and switch the **Live** toggle **ON**.
  - In **Speaking** mode (`English → Spanish`), tapping **Start speaking (Live)** streams natural, colloquial Spanish translations and idiomatic coaching notes from `GeminiClient.streamCoach(...)` (`gemini-2.0-flash:streamGenerateContent` over SSE, with a non-streaming `coachOnce` fallback) directly onto the secondary card.
  - Tapping **Live Voice Mic (Gemini Live WS)** opens a bidirectional OkHttp WebSocket via `GeminiLiveClient` (`BidiGenerateContent`, `gemini-2.5-flash-native-audio-preview`), captures 16 kHz mono PCM16 frames through `AudioRecorder`, and streams audio chunks (`audio/pcm;rate=16000`) while rendering incoming captions in real time.

### TinyASR JNI Bridge

- `app/src/main/java/com/bilingo/jni/TinyAsrBridge.kt` loads `libtinyasr_jni.so` inside a guarded `runCatching { System.loadLibrary("tinyasr_jni") }` initializer so the APK still builds and runs cleanly even when the native `.so` has not been compiled yet.
- Model assets (`app/src/main/assets/en-es-it-pt.tzf` and `app/src/main/assets/silero_vad.onnx`) are loaded on demand via `TinyAsrBridge.loadFromAssets(context)` and passed to `tinyasr_load` in `app/src/main/cpp/tinyasr_jni.cpp`.
- During Live voice capture, if `libtinyasr_jni.so` is present, PCM16 chunks are also pushed to `TinyAsrBridge.nativePush(...)` (converted to `[-1, 1]` float samples in C++) to display on-device transcripts alongside Gemini's coaching output.

### Building `libtinyasr_jni.so` (`arm64-v8a`)

The native `.so` is built manually by `app/src/main/cpp/build_native.sh` (not invoked by Gradle) so standard APK builds require zero NDK/Rust setup.

1. Ensure the TinyASR Rust repository is available at `~/tinyasr-src` (or set `TINYASR_SRC=/path/to/tinyasr-src`).
2. Install Rust (`rustup`, `cargo`), Android NDK (r25+), and CMake 3.22+.
3. Run the manual build script:

```bash
export ANDROID_NDK_HOME="$HOME/Library/Android/sdk/ndk/<version>"
./app/src/main/cpp/build_native.sh
```

What `build_native.sh` does:
1. Installs the Rust `aarch64-linux-android` target and builds `libtinyasr.a` (`cargo build --release --target aarch64-linux-android --features c-api`).
2. Stages `libtinyasr.a` into `app/src/main/jniLibs/arm64-v8a/` and `tinyasr.h` into `app/src/main/cpp/include/`.
3. Invokes CMake (`app/src/main/cpp/CMakeLists.txt`) with the Android NDK toolchain to compile `tinyasr_jni.cpp` against `libtinyasr.a` and drop the resulting `libtinyasr_jni.so` into:

```text
app/src/main/jniLibs/arm64-v8a/libtinyasr_jni.so
```

Once `libtinyasr_jni.so` is in `app/src/main/jniLibs/arm64-v8a/`, Gradle automatically packages it into the APK on the next build.

## Roadmap

### 1. TinyASR JNI Integration (On-Device Streaming ASR)
- Add `app/src/main/cpp/CMakeLists.txt` and enable `externalNativeBuild.cmake` in `app/build.gradle.kts`.
- Bundle or download quantized Spanish/English TinyASR model weights into app-private storage.
- Wire `AudioRecorder` (16 kHz mono 16-bit PCM) directly into `TinyAsrBridge.nativeFeed(pcm)` so spoken words align and light up `WordChip`s in real time during **Speaking** mode.
- Switch `TinyAsrBridge` methods to `external fun` backed by `tinyasr_jni.cpp`.

### 2. Gemini Live & Online Mode
- Connect `GeminiClient` (using the API key saved in `BilingoStore` / `bilingo.prefs`) to generate dynamic sentences, real-time bilingual explanations, and pronunciation coaching when online.
- Upgrade to the Gemini Multimodal Live WebSocket API for low-latency bidirectional voice conversations in Spanish and English, while keeping the offline `StreamingEngine` as an instant fallback.
