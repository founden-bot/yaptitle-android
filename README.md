# Yapboost (Android)

Standalone on-device video volume booster, true-peak soft-clipping limiter, and `-14 LUFS` loudness auto-leveler from YapCam (`cc.yapcam.yapboost`).

- Boosts quiet videos up to +24 dB (400%) or mutes to 0% entirely on-device.
- Real PCM audio analysis (`MediaExtractor` + `MediaCodec`) computes integrated RMS dBFS, peak dBFS, 60-bar visual waveform, and Auto -14 LUFS gain.
- Hardware video-passthrough MP4 export (`MediaMuxer`) preserves original 4K/HD video stream while writing freshly boosted, soft-limited stereo AAC audio to `Movies/Yapboost`.
