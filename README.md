# Musiku Android

An Apple Music-inspired Android music player with **Lossless & Hi-Res FLAC** streaming, **Audio Lab** DSP suite, native **AAudio / OpenSL ES / Direct USB DAC** outputs, and synced word-by-word lyrics.

---

## Features

- **Lossless & Hi-Res Audio**: Streams 16-bit/44.1 kHz up to **24-bit/192 kHz FLAC** (with automatic fallback to YouTube Music when unavailable), separated lossless/lossy playback caching, a live **Lossless / Hi-Res Lossless** badge on Now Playing, and detailed stream/output diagnostics in **Info lagu**.
- **Audio Lab** (Apple Music UI):
  - **Equalizer**: Parametric curve graph editor, band sliders, custom presets, and AutoEQ headphone correction.
  - **Audio FX**: Spatial Audio, Reverb, Loudness, 8D Audio, and effect presets.
  - **3D Stage**: Native HRTF room simulation (`mochystage`).
  - **Mixer & Liveprog**: Modular effect buses, live meters, and sandboxed EEL2 Liveprog DSP scripts (`mochyfx`).
  - **Audio Output & Audio Pass**: Switchable output backends (**AudioTrack**, **AAudio** shared mode on Android 8.0+, **OpenSL ES**), plus **Audio Pass** exclusive / bit-perfect modes (*Song Rate*, *Bit-Perfect* on Android 14+, *Direct USB* via usbfs/libusb, *Exclusive USB/DAC*).
- **Apple Music-Inspired Interface**: Dark glass surfaces (`SF Pro Text`), synced word-by-word lyrics, Canvas & Apple Motion artwork support, Crossfade/Crossmix transitions, Spotify playlist import, and offline downloads.

---

## Tech Stack & Requirements

- **Min SDK**: Android 7.0 (API 24) · **Target/Compile SDK**: API 34
- **NDK**: `27.0.12077973` · **CMake**: `3.22.1`
- **Core Stack**: Kotlin, Jetpack Compose (Material 3), AndroidX Media3 (ExoPlayer), OkHttp, DataStore, Native C++17 (`mochypass`, `mochystage`, `mochyfx`)

### Build

```bash
# Debug build
./gradlew assembleDebug

# Release build (uses keystore.properties if present, otherwise unsigned)
./gradlew assembleRelease
```

---

## Credits & Acknowledgements

Musiku is built with deep appreciation for the projects, developers, and open-source communities whose work inspired or powered parts of this app:

- **Mochy (Mochy Music)** — Core **Audio Lab** DSP architecture, native C++ audio engines (3D Stage, Mixer/Liveprog, Audio FX, Audio Pass / Direct USB & Exclusive AAudio), and synced word-by-word lyrics animation concepts.
- **Convx** — iOS/Apple Music-style inset-grouped settings layout metrics, typography, and component patterns.
- **Musicfy** — Core player foundation, streaming/library architecture, and UI/UX inspiration.
- **Bitchord** — Design, audio feature inspiration, and reference.

### Open-Source & Third-Party Libraries

- [AndroidX Media3 / ExoPlayer](https://developer.android.com/media/media3) — Media playback, caching, and offline download engine
- [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor) — YouTube fallback stream extraction
- [JDSP4Linux](https://github.com/Audio4Linux/JDSP4Linux) / RootlessJamesDSP — EEL2 Liveprog engine & JamesDSP extensions
- [sndfilter](https://github.com/voidqk/sndfilter) — Progenitor 2 reverb
- [libusb](https://libusb.info/) — Optional USB audio backend (LGPL-2.1)

See [app/src/main/cpp/third_party/NOTICE.md](app/src/main/cpp/third_party/NOTICE.md) for full native third-party license details.
