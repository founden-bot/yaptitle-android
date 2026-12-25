# Yapaudio (Android)

On-device video to audio extractor and trimmer by the makers of YapCam.

- Application ID: `cc.yapcam.yapaudio`
- Min SDK: 29 (Android 10), Target SDK: 36 (Android 16)
- Engine: Android `MediaExtractor` + `MediaCodec` + `MediaMuxer` (hardware M4A AAC 128-320 kbps + lossless RIFF WAV PCM) with real PCM waveform extraction, start/end trim, fade-in/out, peak normalization, and zero-permission MediaStore export to `Music/Yapaudio`.
- Free tier: 1 extracted audio file per week in full quality without a watermark (sample clip never consumes weekly slot).
- Yapaudio Pro: `$29.99/year` with 7-day free trial, `$5.99/month`, `$49.99` lifetime.
