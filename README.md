# VTNS TTS

Android Text-to-Speech (`TextToSpeechService`) engine for **VoiceText (NeoSpeech) 16 kHz** concatenative voices, built with Jetpack Compose and a Rust synthesis core powered by [`vtns-rs`](https://github.com/wagwan-piffting-blud/vtns-rs).

> **Note:** This repository contains source code only. No proprietary VoiceText voice data, dictionaries, or prebuilt binaries are included—you import your own legitimately obtained voice folders or `.zip` archives inside the app.

## Features

- **Android System TTS Engine**: Registers as a standard Android TTS provider (`android.intent.action.TTS_SERVICE`, `CHECK_TTS_DATA`, `GET_SAMPLE_TEXT`, `CONFIGURE_ENGINE`, and `INSTALL_TTS_DATA`), working with TalkBack and Android Text-to-Speech settings.
- **ZIP & Folder Voice Importer**: Import single or multi-voice `.zip` archives (with ZIP path-traversal checks and fast random-access extraction when backed by a seekable file descriptor) or local folders via Android's document picker.
- **Voice Switching & Management**: Switch active voices, delete imported installs, and support multiple installations cleanly.
- **TalkBack-Friendly Speech Controls**:
  - **Rate** (`50%`–`400%`, default `100%`)
  - **Pitch** (`50%`–`200%`, default `100%`)
  - **Volume** (`0%`–`500%`, default `100%`)
  - **Sentence pause** (`0`–`2000 ms`, default `687 ms`)
  - **Comma pause** (`0`–`2000 ms`, default `200 ms`)
  - **Emphasis** (`-95`–`95`, default `0`)
  - **64-bit mode** toggle
  - **Use system TTS rate & pitch** toggle (default enabled)
  - Built-in **Speak** / **Stop** test controls and shortcut to Android TTS settings.

## Supported Voices & Formats

Engine support comes from [`animeshahilya/vtns-rs` (`android-perf-julie09`)](https://github.com/animeshahilya/vtns-rs/tree/android-perf-julie09):

- **English (`en-US`)**: `Paul`, `Kate`, `Julie` (`data-juli` / `data-julie`), `James` (`data-jame`)
- **Spanish (`es-US`)**: `Violeta` (`data-violeta`)
- **Bank eras**: `2004`, `2009`, and `2014` VoiceText `M16` voice banks

### Expected Voice Directory Layout

Each voice install discovered in a folder or `.zip` archive must include `data-common` alongside one or more `data-<voice>` directories containing `M16/dblist.idx`:

```text
<VoiceInstall>/
├── data-common/
│   └── ...
└── data-<voice>/        # e.g. data-paul, data-kate, data-juli, data-julie, data-jame, data-violeta
    └── M16/
        ├── dblist.idx
        └── ...
```

Archives containing several voice installs in nested subdirectories are also supported and isolated per install during import.

## Architecture

| Layer | Location | Role |
| --- | --- | --- |
| Android UI & Service | `app/src/main/java/com/animeshahilya/vtnstts/` | Compose Material 3 settings UI, TalkBack semantics, voice importer (`VoiceRepository`), `VtnsTtsService`, and engine lifecycle |
| JNI Bridge | `app/src/main/cpp/vtns_jni.c` | Lightweight C JNI wrapper forwarding voice discovery and `16 kHz` PCM streaming callbacks |
| Rust Core | `rust/src/lib.rs` | `vtns_core` `cdylib` exposing C FFI over `vtpaul` (`vtns-rs`) with LTO enabled |

## Building from Source

### Prerequisites

- **JDK 17**
- **Android SDK** (`minSdk 26`, `compileSdk 37`, `targetSdk 37`) and **Android NDK `30.0.16248370`**
- **CMake `3.22.1+`**
- **Rust toolchain** with Android targets and [`cargo-ndk`](https://github.com/bbqsrc/cargo-ndk):
  ```bash
  rustup target add aarch64-linux-android armv7-linux-androideabi
  cargo install cargo-ndk
  ```

### 1. Build the Rust Native Library (`libvtns_core.so`)

Gradle's CMake configuration expects prebuilt `libvtns_core.so` binaries under `app/src/main/jniLibs/<abi>/` with both an explicit `SONAME` and `16 KB` ELF page alignment (`max-page-size=16384`).

**PowerShell (Windows):**

```powershell
$env:ANDROID_NDK_HOME = "$env:LOCALAPPDATA\Android\Sdk\ndk\30.0.16248370"
$env:RUSTFLAGS = "-C link-arg=-Wl,-soname,libvtns_core.so -C link-arg=-Wl,-z,max-page-size=16384"

Set-Location rust
cargo ndk -t arm64-v8a -t armeabi-v7a -o ..\app\src\main\jniLibs build --release
```

**Bash (Linux/macOS):**

```bash
export ANDROID_NDK_HOME="${ANDROID_HOME}/ndk/30.0.16248370"
export RUSTFLAGS="-C link-arg=-Wl,-soname,libvtns_core.so -C link-arg=-Wl,-z,max-page-size=16384"

cd rust
cargo ndk -t arm64-v8a -t armeabi-v7a -o ../app/src/main/jniLibs build --release
```

### 2. Build & Test the Android App

```bash
# Run unit tests and build the debug APK (use .\gradlew.bat on Windows)
./gradlew :app:testDebugUnitTest :app:assembleDebug

# Build a release APK
./gradlew :app:assembleRelease
```

#### Release Signing (Optional)

To sign release builds, create a `keystore.properties` file in the repository root (ignored by git):

```properties
storeFile=keystore/release.jks
storePassword=your-store-password
keyAlias=your-key-alias
keyPassword=your-key-password
```

If `keystore.properties` is absent, `:app:assembleRelease` still succeeds and produces an unsigned release APK.

#### Developing Against a Local `vtns-rs` Checkout

By default, `rust/Cargo.toml` tracks the GitHub repository (`android-perf-julie09` branch). To iterate against a local clone without editing `rust/Cargo.toml`, add an untracked `.cargo/config.toml` override locally:

```toml
[patch."https://github.com/animeshahilya/vtns-rs"]
vtpaul = { path = "../../vtns-rs" }
```

## License & Credits

- Licensed under the **GNU General Public License v3.0 only (`GPL-3.0-only`)** — see [LICENSE](LICENSE).
- Powered by [`vtns-rs`](https://github.com/wagwan-piffting-blud/vtns-rs) (including Android & 2009 voice optimizations from [`animeshahilya/vtns-rs`](https://github.com/animeshahilya/vtns-rs/tree/android-perf-julie09)).
