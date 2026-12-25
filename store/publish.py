"""Yapclear on Google Play, from here: python3 store/publish.py <what>, the same words and calls as Yaptitle's tool (../../captions-android/store/publish.py)."""
import importlib.util, pathlib
HERE = pathlib.Path(__file__).parent
spec = importlib.util.spec_from_file_location("sister", HERE.parent.parent / "captions-android/store/publish.py")
sister = importlib.util.module_from_spec(spec); spec.loader.exec_module(sister)
sister.of(HERE, "yapclear", "https://yapcam.cc/remove-background-noise", {"yearly": 28.05, "monthly": 5.60, "lifetime": 46.76}, ["No weekly limit on videos or recordings", "Full picture quality, untouched"])
sister.run()
