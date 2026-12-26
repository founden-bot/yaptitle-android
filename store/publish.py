"""Yapboost on Google Play: python3 store/publish.py <what>, using ../../captions-android/store/publish.py."""
import importlib.util, pathlib
HERE = pathlib.Path(__file__).parent
spec = importlib.util.spec_from_file_location("sister", HERE.parent.parent / "captions-android/store/publish.py")
sister = importlib.util.module_from_spec(spec)
spec.loader.exec_module(sister)
sister.of(
    HERE,
    "yapboost",
    "https://yapcam.cc/video-to-photo",
    {"yearly": 28.05, "monthly": 5.60, "lifetime": 46.76},
    ["No weekly limit on extracted photos", "Sharpest frame finder & 4K PNG/JPEG offline"],
)
sister.run()
