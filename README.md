# Musical World

**Let the world play your music.** A native Android prototype of attenuation-only environmental spectral synthesis.

## First Android milestone (0.1)

- Open a local MP3 using Android's file picker. MediaExtractor/MediaCodec decode it incrementally; no preprocessing or song playback output.
- Capture live microphone PCM at 48 kHz. Request unprocessed capture, falling back to voice-recognition mode when unavailable.
- Analyze stereo song channels independently, taking the maximum magnitude per bin. Apply a fixed-reference 0–1 mask to the microphone's complex spectrum, retaining environmental phase.
- Periodic Hann window, 87.5% overlap, normalized overlap-add. FFT sizes 2048–16384. Default 8192; reference −24 dBFS; output 35%.
- Transparency crossfades to the delay-matched microphone signal while the song continues to advance. It is not a situational-awareness guarantee.
- Headphones required; route monitored. No network permission or upload.
- First version uses mono microphone input duplicated to stereo output and Android platform Java/audio APIs. Background playback, seeking, recording/export, stereo capture, spectrum display, and Oboe/NDK optimization are future milestones. Stopping restarts the song.

## Build

Use JDK 17, Android SDK 35 and Gradle 8.9 (AGP 8.7.3). Run:

    gradle :app:testDebugUnitTest :app:assembleDebug

GitHub Actions is configured separately to build a debug APK. Install only on a test device and grant microphone access. Start with headphones and low volume, choose a song and try a fan or ambient sound. Try FFT 4096 if latency or stuttering is troublesome.

## Safety and privacy

Do not use while driving, operating machinery or relying on audible warnings. A route change may occur faster than software can react; keep output low, use headphones, and remove them for full awareness. Device audio processing can vary. The gate never deliberately boosts a frequency bin, but time-domain peaks can change. This is a prototype, not a hearing-protection device.

## DSP tests

Silence on silent input or silent song (full gate), matching-bin pass, rejection, dry reconstruction and transparency. Android hardware behavior still requires device testing.
