# SHADOW VIDEO AI V99

**SHADOW VIDEO AI V99** is an Android AI Cinema Production Studio built with Kotlin, Jetpack Compose, Material 3, Firebase AI Logic, Firebase Firestore + Google Sign-In, and AndroidX Media3 Transformer.

## Core Architecture

1. **AI Movie Director (`com.example.ai.AiMovieDirector`)**
   - Generates structured multi-act screenplays, world-building bibles, recurring character profiles, camera direction, dialogue, narration, SFX cues, and subtitles using Firebase AI Logic (`gemini-4-hydrogen` with automatic transient failover to `gemini-3.5-flash-lite`).
   - Reconciles scene durations cleanly across 1, 3, 5, 7, and 10-minute movie targets (`60s–600s`).
   - Non-destructive **AI Chat Control** parses natural-language commands (`UPDATE_SCENE`, `REGENERATE_SCENE`, `ADD_SCENE`, `UPDATE_CHARACTER`, `UPDATE_MUSIC`, `CHANGE_DURATION`) without discarding existing scenes or media.

2. **Character Consistency Engine (`com.example.ai.CharacterConsistencyEngine`)**
   - Locks character facial appearance, hair, age, signature costume, voice pitch/rate, and reference portrait photos (`gemini-nano-banana-2.1` multimodal conditioning or zero-permission Photo Picker).

3. **Pluggable Cinematic Video Engine (`com.example.engine`)**
   - Unified `CinematicVideoEngine` & `VideoEngineRegistry` supporting built-in keyframe-to-motion synthesis (`BuiltInMotionVideoEngine`), HuggingFace open-source endpoints (`Wan 2.1`), Local ComfyUI servers, and user-registered REST endpoints at runtime without rebuilding the APK.
   - Reports real HTTP/token reachability (`ONLINE`, `OFFLINE`, `AUTH_REQUIRED`, `QUOTA_EXCEEDED`) transparently without faking offline services.

4. **AI Voice Studio & Cinema Score (`com.example.engine.AiVoiceStudio`)**
   - Multi-dialect Arabic (`ar-SA`, `ar-EG`, `ar-MA`) and English (`en-US`, `en-GB`) voice synthesis with per-character pitch/rate control, plus an on-device PCM WAV cinema score generator.

5. **Multi-Track Video Editor (`VideoEditorScreen` + Media3 `ExoPlayer`)**
   - Live player preview, multi-track timeline (`Video`, `Voice`, `Music`, `Subtitles`), trim range slider, scene reordering, transitions (`CUT`, `FADE`, `DISSOLVE`), subtitle editing, and single-scene regeneration.

6. **Smart Production Manager & Quality Control (`ProductionManager` + `QualityControlEngine`)**
   - Persistent queue state in Firestore (`productionJobs`) with 3x automatic retry, pause/resume, JSON backup export, and strict duration verification (`actualDurationSec` only counts completed verified clips).
   - Pre-export QC audit verifies clip integrity via `MediaMetadataRetriever`, duration accuracy, duplicates, audio presence, timeline indices, and subtitles.

7. **MP4 Export Studio (`ExportEngine`)**
   - Merges clips, voiceovers, and looped background score via Media3 `Transformer` + `Composition` with hardware H.264/H.265 codec verification, 720p/1080p/4K, 16:9/9:16/1:1, and publishes directly to `Movies/ShadowVideoAI` via `MediaStore`.

8. **Zero-Trust Security & Encrypted Vault (`SecureVault` + `firestore.rules`)**
   - Google Sign-In via Jetpack `CredentialManager` (`GetSignInWithGoogleOption`).
   - Strict owner-only Firestore rules verified against the local Firestore emulator.
   - External engine API tokens encrypted at rest via Android Keystore `AES-GCM`.

## Verification Commands

- **Firestore Security Rules Tests:**
  ```bash
  FIRESTORE_EMULATOR_HOST="127.0.0.1:8085" node --test firestore.test.js
  ```
- **Unit & Robolectric E2E Tests:**
  ```bash
  ./gradlew :app:testDebugUnitTest
  ```
- **Debug Build Verification:**
  ```bash
  ./gradlew :app:compileDebugKotlin
  ```
