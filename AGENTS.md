## EXISTING PLAY STORE APP: HEBIGAT RADIO STREAMING
- **Target App:** This project is the next major update for the existing **Hebigat Radio Streaming** app on Google Play.
- **Application ID:** `com.didaskitchen.hebigatradio` *(replace with exact ID from Play Console)*
- **Versioning:** Set `versionCode` higher than the current Play Store release (e.g., `20`) and `versionName = "2.0.0"`.
- **Gradle Flavors (`distribution` dimension):**
  1. `playStore`: Google Play compliant (Local files, OpenSubsonic/Jellyfin, SUB/WAVE / Hebigat Radio, Bit-Perfect DAC, EQ — strictly NO YouTube/Spotify downloading).
  2. `full`: Sideload APK build enabling YouTube/Spotify playlist importing and downloading.
- **Debug Coexistence:** Configure `debug { applicationIdSuffix ".dev" }` so test builds install alongside the live Play Store app without overwriting it.



# PROJECT SPECIFICATION: UNIFIED AUDIOPHILE & RADIO PLAYER (ANDROID)

## 1. GOAL & CORE CONCEPT
Build a native Android music player in **Kotlin + Jetpack Compose** backed by a **C++ (Android NDK) bit-perfect audio engine**. The app unifies four distinct audio sources into a single playback pipeline, unified Media3 background service, and adaptive UI:
1. **Local Storage** (ReChord-style folder/MediaStore scanning + bit-perfect USB DAC output).
2. **Self-Hosted Media Servers** (Symfonium-style OpenSubsonic / Jellyfin streaming & smart offline caching).
3. **Playlist Extraction/Sync** (Background worker for importing/downloading YouTube/Spotify playlists).
4. **SUB/WAVE Live Radio** (Real-time Icecast stream playback, live AI DJ commentary feed, and natural-language song requests).

---

## 2. TECH STACK & ARCHITECTURE
Follow **Clean Architecture + MVVM** with a strict separation between the UI, Source Providers, and the C++ Audio Core:

- **UI Layer:** Kotlin, Jetpack Compose (Material 3), Coil (artwork caching), Navigation Compose.
- **Background & System Integration:** `androidx.media3` (`MediaSessionService`) for lock screen, Bluetooth AVRCP, and Android Auto.
- **Networking & Data:** Ktor Client (REST/SSE), Room Database (local & cached server metadata), DataStore (settings).
- **Audio Engine (Native C++ via CMake & JNI):**
  - **Decoding:** FFmpeg (FLAC, ALAC, WAV, DSD/DoP, MP3, Opus, Icecast HTTP streams).
  - **Output Routing:** Google Oboe (AAudio/OpenSL ES) + Android 14+ `AudioMixerAttributes` (`BIT_PERFECT`) + `libusb` user-space USB Audio Class (UAC1/UAC2) driver for exclusive DAC access on older Android versions.
  - **DSP:** Bypassable 64-bit floating-point biquad filter bank for Parametric EQ (supports importing standard AutoEQ `.txt` profiles) + ReplayGain.

---

## 3. SOURCE ABSTRACTION (`AudioSource` Interface)
All playback items must normalize into a sealed domain model so the Media3 service and C++ engine remain source-agnostic:

- `TrackSource.Local(uri, filePath, sampleRate, bitDepth)`
- `TrackSource.RemoteServer(serverId, trackId, streamUrl, cachePolicy)`
- `TrackSource.LiveRadio(stationUrl, apiBaseUrl, isLive = true)`
  - *Constraint:* When `isLive == true`, disable seek/scrubbing and skip-next/previous actions in both the Compose UI and `MediaSession` `PlaybackState`.

---

## 4. SUB/WAVE RADIO INTEGRATION SPEC
Implement a dedicated `SubwaveRepository` connecting to the user's configured SUB/WAVE instance URL:
- **Audio Stream:** Connect FFmpeg/Oboe directly to `/stream.mp3` (or lossless `/stream.flac` if available) with automatic exponential-backoff reconnection on network drop.
- **Metadata & State Polling / SSE:**
  - `GET /now-playing` -> Updates current track title, artist, album art, and active station badge.
  - `GET /session` -> Streams/polls the live **AI DJ Booth** transcript feed into a scrollable Compose card on the Now Playing screen.
- **Interactive DJ Requests:**
  - `POST /request` -> Accepts plain-language user prompts (e.g., *"Play something upbeat from the 90s"*), displays queue/DJ acknowledgment status, and refreshes `/session`.

---

## 5. AUDIO PIPELINE & HARDWARE RULES
1. **Bit-Perfect Priority:** When a USB DAC is attached and "Exclusive Bit-Perfect Mode" is toggled ON, bypass Android's AudioFlinger mixer, match the hardware sample rate to the source file (44.1kHz to 384kHz), and automatically bypass software EQ unless explicitly overridden.
2. **Sample Rate Tear-Down:** Whenever switching between tracks with different sample rates (e.g., 96kHz local FLAC -> 44.1kHz SUB/WAVE live stream), cleanly drain and re-initialize the Oboe/USB audio stream to prevent pitch distortion or static.
3. **Signal Path Transparency:** Expose a real-time `AudioPipelineState` flow to the UI showing: `Source Format -> Decoder -> DSP Status -> Output Device & Hardware Sample Rate` (ReChord-style signal path badge).

---

## 6. AGENT EXECUTION ROADMAP (BUILD IN STAGES)
Execute this project sequentially. **Do not move to the next milestone until the current milestone compiles and passes verification:**

- **Milestone 1 (App Skeleton & Media3):** Initialize Gradle (Kotlin DSL), Jetpack Compose, Room, and `MediaSessionService`. Implement local folder scanning and basic playback using Media3 ExoPlayer as a temporary placeholder engine.
- **Milestone 2 (SUB/WAVE Radio Tab):** Build the `SubwaveRepository` and the "Radio" UI tab. Implement live Icecast playback, `/now-playing` metadata sync, the AI DJ Booth live feed, and the `POST /request` input bar.
- **Milestone 3 (OpenSubsonic / Jellyfin Client):** Add server login, library sync into Room, and smart caching (pre-caching next 2 tracks in queue).
- **Milestone 4 (Native C++ Bit-Perfect Engine):** Configure CMake + NDK. Implement the FFmpeg decoder + Oboe / Android 14+ `BIT_PERFECT` + `libusb` DAC sink via JNI, replacing the placeholder ExoPlayer audio renderer.
- **Milestone 5 (Parametric EQ & Playlist Sync):** Add the C++ biquad PEQ engine with AutoEQ `.txt` file parser, and add a WorkManager background task for importing external playlists.

---

## INITIAL INSTRUCTION
Acknowledge this specification, generate the project directory structure, and begin **Milestone 1** by setting up the Gradle dependencies, CMake placeholder, Room entities, and `MediaSessionService`.
