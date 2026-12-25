"""Yapshrink on Google Play: python3 store/publish.py <what>, using ../../captions-android/store/publish.py."""
import importlib.util, pathlib
HERE = pathlib.Path(__file__).parent
spec = importlib.util.spec_from_file_location("sister", HERE.parent.parent / "captions-android/store/publish.py")
sister = importlib.util.module_from_spec(spec)
spec.loader.exec_module(sister)
sister.of(
    HERE,
    "yapshrink",
    "https://yapcam.cc/compress-video",
    {"yearly": 28.05, "monthly": 5.60, "lifetime": 46.76},
    ["No weekly limit on compressed videos", "Exact target MB, HEVC and H.264, no watermark"],
)
sister.run()
