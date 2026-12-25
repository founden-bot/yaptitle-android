"""Yaptwin on Google Play, from here: python3 store/publish.py <what>, the same words and calls as Yaptitle's tool (../../captions-android/store/publish.py)."""
import importlib.util, pathlib
HERE = pathlib.Path(__file__).parent
spec = importlib.util.spec_from_file_location("sister", HERE.parent.parent / "captions-android/store/publish.py")
sister = importlib.util.module_from_spec(spec); spec.loader.exec_module(sister)
sister.of(HERE, "yaptwin", "https://yapcam.cc/dual-camera", {"yearly": 23.38, "monthly": 4.67, "lifetime": 37.42}, ["Videos of any length", "Each camera's own video", "Every layout and shape", "No watermark"])
sister.run()
