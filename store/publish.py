"""Yaprewind on Google Play: python3 store/publish.py <what>, using ../../captions-android/store/publish.py."""
import importlib.util, pathlib
HERE = pathlib.Path(__file__).parent
spec = importlib.util.spec_from_file_location("sister", HERE.parent.parent / "captions-android/store/publish.py")
sister = importlib.util.module_from_spec(spec)
spec.loader.exec_module(sister)
sister.of(
    HERE,
    "yaprewind",
    "https://yapcam.cc/boost-video-volume",
    {"yearly": 28.05, "monthly": 5.60, "lifetime": 46.76},
    ["No weekly limit on boosted videos", "+24 dB soft limiter & Auto -14 LUFS offline"],
)
sister.run()
