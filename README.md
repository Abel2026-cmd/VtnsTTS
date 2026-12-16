# VTNS TTS

Android Text-to-Speech (`TextToSpeechService`) engine for **VoiceText (NeoSpeech) 16 kHz** concatenative voices, built with Jetpack Compose and a Rust synthesis core powered by [`vtns-rs`](https://github.com/wagwan-piffting-blud/vtns-rs).

> **Note:** This repository contains source code only. No proprietary VoiceText voice data, dictionaries, or prebuilt binaries are included—you import your own legitimately obtained voice folders or `.zip` archives inside the app.

## Origin, Fork Changes & What VTNS TTS Adds

This project builds on [`wagwan-piffting-blud/vtns-rs`](https://github.com/wagwan-piffting-blud/vtns-rs) via our fork [`animeshahilya/vtns-rs`](https://github.com/animeshahilya/vtns-rs) ([upstream PR #8](https://github.com/wagwan-piffting-blud/vtns-rs/pull/8)).

### 1. Upstream Base (`wagwan-piffting-blud/vtns-rs`)

Upstream provides the core pure-Rust VoiceText/NeoSpeech synthesis engine (`vtpaul`), producing bit-identical `16 kHz` output to the original Windows DLLs alongside a desktop CLI (`vtpaul`), a Tauri desktop GUI (`gui/`), and desktop system-voice adapters (Windows SAPI 5, Linux `speech-dispatcher`, and macOS Spoken Content). Upstream does not target Android or include an Android `TextToSpeechService`, voice archive importer, or JNI layer.

### 2. Changes Added in the `vtns-rs` Fork (PR #8)

Compared to `wagwan-piffting-blud/vtns-rs`, our fork adds Android runtime support, broader March 2009 voice database compatibility, and performance/memory optimizations. Audio output was identical before and after the optimizations in 3,344 texts at three settings each for `Julie (2014)`, `Paul (2004)`, and March 2009 `Julie (2009)`; the other voices were not checked. The fork's README [summarizes the changes](https://github.com/animeshahilya/vtns-rs#changes-from-the-animeshahilya-fork):

- **March 2009 (`Era::Paul09`) compatibility (`80b4ed4`)**: Allows missing `tppdict_eng` (`hash*_eng_tpp`) tables on `ver.2009` / `tree2` databases (such as March 2009 `Julie` M16 builds that ship `engttsdict_emb` and `chc_sort.txt2`), falling back to an empty `HashDict`.
- **Android runtime & binary footprint (`d6eb67f`)**: Reads `/proc/self/status` `VmHWM` on `target_os = "android"` in `peak_rss_kb()` and enables `strip = "symbols"` in release builds.
- **2004 cold-load, Shorten decode & PSOLA optimizations (`fe36e16`)**:
  - Skips unused 2009 class/lexicon tables for 2004 voices and packs sort keys into `u64` buckets / `u128` keys.
  - Stores `Cls04` units in flat CSR arrays with reusable `Selector04` / `Word04` / `Scratch04` buffers, hoisted target invariants, and faster binary-search / contiguity lookups.
  - Upgrades `Shorten` `BitReader` to a 64-bit bit buffer, specializes prediction modes, reuses caller decode/OLA/PSOLA buffers, and trims intermediate `Vec` allocations across text normalization, `Rec60`/`Ptab`, and `tree2`.
- **2009 unit-selection, class storage & thread-local scratch reuse (`d8e6902`)**:
  - Stores `Classes::half_keys` inline as `[u8; 11]` with `u128`-packed heapsort (`nr_heapsort2_packed`) and bucketed era construction.
  - Introduces zero-allocation 2009 unit-selection spans (`select_phrase09_fast`), hoisted target-cost invariants, binary-search class lookups, and in-place beam pruning.
  - Reuses thread-local linguistic, prosody, unit-selection, and PSOLA/wave scratch buffers (`WaveScratch`, `SelectorState`) across utterances.
- **Clean state for every request (`b9ea8e6`)**: Resets the reused decode window, candidate pool, and 2009 class-list buffer at the start of each request, so nothing from one utterance can reach the next.

**Measured on Pixel 11 Pro (`arm64`, `vtpaul bench-text` on March 2009 `Julie (2009)`, `728,692` units, `1,000` texts), before the per-request reset in `b9ea8e6`:**
- Synthesis time improved from `4.373s (1572.2x RT)` to **`3.988s (1724.1x RT)`**
- Peak RSS dropped from `57.5 MB` to **`49.0 MB`**
- Cold model load: **`0.201s`** with verified bit-identical output hashes

### 3. Built on Top in `VtnsTTS` (This Repository)

Everything in this repository is new Android application, JNI, and storage plumbing built over `vtpaul`:

- **Android System `TextToSpeechService` (`VtnsTtsService`, `CheckVoiceData`, `GetSampleText`)**: Integrates VTNS TTS as a standard Android system voice provider for TalkBack and third-party apps, with optional passthrough of system speech rate and pitch.
- **Rust `cdylib` (`vtns_core`) & C JNI Bridge (`vtns_jni.c`)**: Non-panicking (`catch_unwind`) C FFI wrapping `Engine` and `EngineSpa` with UTF-8 to Windows-1252 conversion, multi-line incremental streaming, `2048`-sample `16 kHz` mono PCM callback delivery, `LTO`, and `16 KB` ELF page alignment (`-Wl,-z,max-page-size=16384`).
- **Fast Single-Pass ZIP & Folder Voice Importer (`VoiceRepository`)**: Automatically detects single or nested multi-voice installs, rejects ZIP path traversal, and extracts seekable `.zip` descriptors via `ZipFile` over `/proc/self/fd/<fd>` with `256 KB` buffers (`ZipInputStream` fallback)—importing a `590.8 MB` `julie-big.zip` archive on Pixel 11 Pro in **`5.25s`** (down from `12.04s`).
- **TalkBack-First Material 3 UI (`MainActivity`)**: Jetpack Compose UI with dynamic colors (Android 12+), single-readout preference rows, slider `stateDescription` feedback, voice switching/deletion, and live Speak/Stop previewing.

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

Engine support comes from [`animeshahilya/vtns-rs`](https://github.com/animeshahilya/vtns-rs):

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

By default, `rust/Cargo.toml` tracks the `main` branch of the fork on GitHub, and `rust/Cargo.lock` pins the exact commit. Run `cargo update -p vtpaul` in `rust/` to move to the latest one, then rebuild the native library. To iterate against a local clone without editing `rust/Cargo.toml`, add an untracked `.cargo/config.toml` override locally:

```toml
[patch."https://github.com/animeshahilya/vtns-rs"]
vtpaul = { path = "../../vtns-rs" }
```

## License & Credits

- Licensed under the **GNU General Public License v3.0 only (`GPL-3.0-only`)** — see [LICENSE](LICENSE).
- Powered by [`vtns-rs`](https://github.com/wagwan-piffting-blud/vtns-rs) (including Android & 2009 voice optimizations from [`animeshahilya/vtns-rs`](https://github.com/animeshahilya/vtns-rs)).
