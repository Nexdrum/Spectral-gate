# Musical World

**Let the world play your music.** A native Android prototype of attenuation-only environmental spectral synthesis.

## Android prototype (0.1.6)

- Multi-file session playlist, track selection, previous/next, pause/resume and stop. Repeat off advances to the end, repeat all wraps, repeat one loops the current song. Manual skips override repeat one. Pause stops microphone capture and freezes the decoder; resume revalidates the headphone route. A short queued audio tail can be dropped when pausing. Playlist state survives activity recreation, not a fresh app launch.

- Launcher artwork: original neon Earth/headphone icon, packaged as a 192×192 WebP with Android adaptive icon layers and a simplified monochrome themed icon. Android scales the fallback artwork for launcher densities.

- Open a local MP3 using Android's file picker. MediaExtractor/MediaCodec decode it incrementally; no preprocessing or song playback output.
- Capture live microphone PCM at 48 kHz. Request unprocessed capture, falling back to voice-recognition mode when unavailable.
- Analyze stereo song channels independently, taking the maximum magnitude per bin. Cap each environmental FFT bin at the corresponding actual song magnitude, retaining environmental phase. At 100% gate depth, output magnitude = min(input sensitivity gain × environment magnitude, max(song left magnitude, song right magnitude)). No full-open reference or normalization.
- Periodic Hann window, 87.5% overlap, normalized overlap-add. FFT sizes 2048–16384. Default 8192; gate depth 100%; output 35%. Lower depth deliberately relaxes the ceiling by blending toward dry audio. Transparency bypasses it. The ceiling applies to analysis frames, not a guarantee of post-overlap FFT peaks or acoustic loudness.
- Microphone sensitivity is digital, 0 to +36 dB, default +12 dB. It acts only on the gated signal before the ceiling, not the raw transparency path. No per-frequency amplification beyond the MP3 ceiling at full depth. Input noise can also increase; use low listening volume.
- Live spectrum: 96 log-frequency peak bands, 30 Hz–24 kHz, -72 to 0 dBFS; actual song ceiling (pink), raw microphone (mint), gated analysis output before master volume/transparency (purple). Reuses the existing FFT and publishes at about 25 Hz. No additional song analysis or FFT.
- Song progress counts decoded frames processed at 48 kHz; duration from file metadata, with unknown duration shown as --:--. Read-only timeline; it may lead audible Bluetooth output due to buffering.
- Orientation changes are handled in place without recreating the activity or restarting playback. Background playback is still not supported.
- Transparency crossfades to the delay-matched microphone signal while the song continues to advance. It is not a situational-awareness guarantee.
- Headphones required; route monitored. No network permission or upload.
- First version uses mono microphone input duplicated to stereo output and Android platform Java/audio APIs. Background playback, seeking, recording/export, stereo capture, and Oboe/NDK optimization are future milestones. Stopping restarts the song.

## Build

Use JDK 17, Android SDK 35 and Gradle 8.9 (AGP 8.7.3). Run:

    gradle :app:testDebugUnitTest :app:assembleDebug

GitHub Actions builds a debug APK using JDK and Android SDK tools via bash ci/build-apk.sh, without Maven dependencies. Install only on a test device and grant microphone access. Start with headphones and low volume, choose a song and try a fan or ambient sound. Try FFT 4096 if latency or stuttering is troublesome.

## Safety and privacy

Do not use while driving, operating machinery or relying on audible warnings. A route change may occur faster than software can react; keep output low, use headphones, and remove them for full awareness. Device audio processing can vary. The sensitivity control can boost captured environmental bins, but the full-depth gate always caps them at the song's bin magnitudes. Time-domain peaks can change. This is a prototype, not a hearing-protection device.

## DSP tests

Dependency-free CI tests cover silence, rejection, matching-bin pass, dry reconstruction, transparency, louder/quieter environments, very quiet song peaks, independent bin ceilings, stereo reference, partial depth, environmental phase, sensitivity gain, ceiling preservation, silence, and unboosted transparency. Android hardware behavior still requires device testing.
