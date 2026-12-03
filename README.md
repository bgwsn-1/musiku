<div align="center">
  <img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher_round.png" width="112" alt="Musiku Logo" />
  <h1>Musiku</h1>
  <p>
    <strong>An Apple Music-inspired Android music player</strong><br />
    Lossless &amp; Hi-Res FLAC streaming, Audio Lab DSP suite, Direct USB DAC output,<br />
    Motion Artwork, and word-by-word synced lyrics with automatic romanization.
  </p>

  <p>
    <a href="https://github.com/bgwsn-1/musiku/releases/latest">
      <img src="https://img.shields.io/github/v/release/bgwsn-1/musiku?style=flat-square&color=FA586A&label=Release" alt="Latest Release" />
    </a>
    <img src="https://img.shields.io/badge/Android-7.0%2B%20(API%2024)-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 7.0+" />
    <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin & Jetpack Compose" />
    <img src="https://img.shields.io/badge/License-GPL--3.0-blue?style=flat-square" alt="GPL-3.0" />
  </p>

  <p>
    <a href="#features">Features</a> •
    <a href="#audio-lab">Audio Lab</a> •
    <a href="#build">Build</a> •
    <a href="#credits--acknowledgements">Credits</a>
  </p>
</div>

---

## Features

<table>
  <tr>
    <td width="50%" valign="top">
      <h3>Lossless &amp; Hi-Res Audio</h3>
      <ul>
        <li>Streams <strong>16-bit/44.1 kHz</strong> up to <strong>24-bit/192 kHz FLAC</strong> with automatic YouTube Music fallback.</li>
        <li>Separated lossless/lossy playback caching and live <strong>Lossless / Hi-Res</strong> badges on Now Playing.</li>
        <li>Live sample rate (kHz), bit depth, latency, and bitrate readout in <strong>Info lagu</strong>.</li>
      </ul>
    </td>
    <td width="50%" valign="top">
      <h3>Lyrics &amp; Motion Artwork</h3>
      <ul>
        <li>Word-by-word &amp; syllable-synced lyrics (Apple Music priority, BetterLyrics, lrc.red, LRCLIB) with duet alignment.</li>
        <li>Automatic <strong>Latin romanization</strong> under non-Latin lyrics (Korean, Japanese, Mandarin, etc.).</li>
        <li>Animated <strong>Motion Artwork</strong> (Square &amp; Full-Bleed Hero) + Spotify Canvas fallback.</li>
      </ul>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <h3>Apple Music-Inspired UI</h3>
      <ul>
        <li>Dark glass surfaces, fluid Now Playing morph transitions, and customizable player layouts.</li>
        <li>Dual-player <strong>Crossfade</strong>, Sleep Timer, Radio stations, and listening statistics.</li>
        <li>Multi-language interface support.</li>
      </ul>
    </td>
    <td width="50%" valign="top">
      <h3>Library, Offline &amp; Diagnostics</h3>
      <ul>
        <li>Offline downloads exported cleanly to <code>Music/Musiku</code>.</li>
        <li>Spotify playlist import and sync.</li>
        <li><strong>Provider Health</strong> in Settings for live ping &amp; status checks across audio, lyrics, and artwork sources.</li>
      </ul>
    </td>
  </tr>
</table>

---

## Audio Lab

Musiku includes a built-in native DSP and output pipeline designed for audiophiles and IEM/DAC users:

| Module | Capabilities |
| :--- | :--- |
| **Equalizer** | Parametric curve graph editor, band sliders, custom presets, and **AutoEQ** headphone correction |
| **Audio FX** | Spatial Audio, Reverb, Loudness, 8D Audio, and effect presets |
| **3D Stage** | Native HRTF room simulation (`mochystage`) |
| **Mixer & Liveprog** | Modular effect buses, live meters, and sandboxed EEL2 Liveprog DSP scripts (`mochyfx`) |
| **Audio Output** | Switchable **AudioTrack**, **AAudio** (Android 8.0+), **OpenSL ES**, plus manual **Sample Rate**, **Bit Depth**, and **TPDF Dither** |
| **Audio Pass** | Exclusive / bit-perfect modes: *Song Rate*, *Bit-Perfect* (Android 14+), *Direct USB* (`usbfs`/`libusb`), *Exclusive USB/DAC* |

---

## Tech Stack

- **Min SDK**: Android 7.0 (API 24) · **Target / Compile SDK**: API 34
- **NDK**: `27.0.12077973` · **CMake**: `3.22.1`
- **Core Stack**: Kotlin, Jetpack Compose (Material 3), AndroidX Media3 (ExoPlayer), OkHttp, Coil, DataStore, Native C++17 (`mochypass`, `mochystage`, `mochyfx`)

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
