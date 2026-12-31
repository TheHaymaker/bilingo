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

## Roadmap

### 1. TinyASR JNI Integration (On-Device Streaming ASR)
- Add `app/src/main/cpp/CMakeLists.txt` and enable `externalNativeBuild.cmake` in `app/build.gradle.kts`.
- Bundle or download quantized Spanish/English TinyASR model weights into app-private storage.
- Wire `AudioRecorder` (16 kHz mono 16-bit PCM) directly into `TinyAsrBridge.nativeFeed(pcm)` so spoken words align and light up `WordChip`s in real time during **Speaking** mode.
- Switch `TinyAsrBridge` methods to `external fun` backed by `tinyasr_jni.cpp`.

### 2. Gemini Live & Online Mode
- Connect `GeminiClient` (using the API key saved in `BilingoStore` / `bilingo.prefs`) to generate dynamic sentences, real-time bilingual explanations, and pronunciation coaching when online.
- Upgrade to the Gemini Multimodal Live WebSocket API for low-latency bidirectional voice conversations in Spanish and English, while keeping the offline `StreamingEngine` as an instant fallback.
