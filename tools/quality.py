"""What the noise engine makes of real recordings: python3 tools/quality.py <the measure program>

A clean voice was mixed with real sounds, the voice 5 dB louder. For each: how close to the clean voice it is before and
after (SI-SDR, higher is better), whether it kept its place to the sample (lag 0), and how loud it is while nobody speaks."""
import pathlib, subprocess, sys
import numpy as np
HERE = pathlib.Path(__file__).parent.parent; OUT = pathlib.Path("quality"); OUT.mkdir(exist_ok=True)
SOUNDS = HERE / "app/src/androidTest/assets"
def raw(f): return subprocess.run(["ffmpeg", "-v", "error", "-i", str(f), "-ac", "1", "-ar", "48000", "-f", "s16le", "-"], capture_output=True, check=True).stdout
def samples(b): return np.frombuffer(b, np.int16).astype(float) / 32768
def closeness(clean, other):
    n = min(len(clean), len(other)); r = np.fft.irfft(np.fft.rfft(other[:n], 2 * n) * np.conj(np.fft.rfft(clean[:n], 2 * n)))
    k = np.concatenate([r[-9600:], r[:9600]]); lag = int(np.argmax(np.abs(k))) - 9600
    a, b = (clean[:n - lag], other[lag:n]) if lag >= 0 else (clean[-lag:n], other[:n + lag]); s = (a @ b) / (a @ a) * a
    return lag, 10 * np.log10((s @ s) / ((b - s) @ (b - s)))
clean = samples(raw(SOUNDS / "clean.flac")); W = 2400
loud = np.array([np.sqrt(np.mean(clean[i:i + W] ** 2)) for i in range(0, len(clean) - W, W)])
quiet = [i for i in range(1, len(loud) - 1) if max(loud[i - 1:i + 2]) < 0.004]
def pauses(x): return 20 * np.log10(max(1e-6, np.sqrt(np.mean([np.mean(x[i * W:(i + 1) * W] ** 2) for i in quiet if (i + 1) * W <= len(x)]))))
WAYS = {"as the app does": [], "gentle after-filter": ["0.02"], "short cuts of the original": ["0", "-10", "30", "20"]}
files = [HERE / "app/src/main/res/raw/sample.mp4"] + sorted(SOUNDS.glob("noisy-*.flac")) + [SOUNDS / "clean.flac"]
for f in files:
    before = raw(f); (OUT / f"{f.stem}.raw").write_bytes(before); x = samples(before); lag, near = closeness(clean, x)
    print(f"\n{f.stem}: before {near:.1f} dB, in the pauses {pauses(x):.1f} dB, lag {lag}")
    for name, args in WAYS.items():
        to = OUT / f"{f.stem}-{list(WAYS).index(name)}.raw"
        told = subprocess.run([sys.argv[1], str(HERE / "app/src/main/assets/deepfilternet3.bin"), str(OUT / f"{f.stem}.raw"), str(to), *args], capture_output=True, text=True)
        if told.returncode: raise SystemExit(told.stderr)
        y = samples(to.read_bytes()); lag, near = closeness(clean, y)
        print(f"  {name}: {near:.1f} dB, in the pauses {pauses(y):.1f} dB, lag {lag}   ({told.stdout.strip().split(': ', 1)[1]})")
