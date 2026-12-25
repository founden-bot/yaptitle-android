# Yapscribe (Android)

On-device video and audio to text transcriber by the makers of YapCam.

- Application ID: `cc.yapcam.yapscribe`
- Min SDK: 29 (Android 10), Target SDK: 36 (Android 16)
- Engine: AndroidX Media3 `MediaExtractorCompat` + `sherpa-onnx` on-device speech recognition (16 languages, models fetched once on demand with SHA-256 verification).
- Exports: Plain text (`.txt`), Timestamped text (`.txt`), Markdown (`.md`), Subtitles (`.srt`), and WebVTT (`.vtt`) via Android MediaStore (`Documents/Yapscribe`) with zero storage permissions.
- Free tier: 1 exported transcript per week without watermark (sample clip never consumes weekly slot).
- Yapscribe Pro: `$29.99/year` with 7-day free trial, `$5.99/month`, `$49.99` lifetime.
