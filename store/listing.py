"""Checks Google Play listings in store/listing/<Play language>.json and joins them into listing.json."""
import json, pathlib, re, sys

HERE = pathlib.Path(__file__).parent
LONGEST = {"title": 30, "shortDescription": 80, "fullDescription": 4000, "updateNotes": 500}
NEVER = re.compile(
    r"\u2014|#1|[\U0001F300-\U0001FAFF\u2600-\u27BF]|"
    r"\b(TikTok|Instagram|YouTube|WhatsApp|Facebook|Snapchat|CapCut|YapCam|iPad|iOS|Apple|App Store|Core Image|stdeula|our studio)\b|"
    r"iPhon[a-z\u00e0-\u017f]*",
    re.IGNORECASE,
)
NON_EN_LEAKS = re.compile(
    r"under your name|Settings,\s+under|Terms of Use:",
    re.IGNORECASE,
)
PRIVACY_ANCHOR = "https://yapcam.cc/legal/privacy#boost-video-volume-app"
TERMS_URL = "https://yapcam.cc/legal/terms"

def wrong(place: str, one: dict) -> list[str]:
    out = [f"{k}: {len(one.get(k, ''))} of {most}" for k, most in LONGEST.items() if not 0 < len(one.get(k, "")) <= most]
    if not 0 < len(one.get("product", {}).get("description", "")) <= 80:
        out.append("product.description: 1 to 80")
    if set(one) != {*LONGEST, "product", "shots"} or len(one["shots"]) != 5 or one["product"].get("title") != "Yapboost Pro":
        out.append("keys: title, shortDescription, fullDescription, updateNotes, shots (5), product {title: Yapboost Pro, description}")
    text = json.dumps(one, ensure_ascii=False)
    text_no_url = text.replace(PRIVACY_ANCHOR, "").replace(TERMS_URL, "")
    if (m := NEVER.search(text_no_url)):
        out.append(f"not allowed: {m.group()!r}")
    if not place.startswith("en-") and (m := NON_EN_LEAKS.search(text_no_url)):
        out.append(f"untranslated leak: {m.group()!r}")
    full = one.get("fullDescription", "")
    if "Yapboost" not in full:
        out.append("fullDescription does not name Yapboost")
    if PRIVACY_ANCHOR not in full:
        out.append(f"fullDescription missing {PRIVACY_ANCHOR}")
    if "Google Play" not in full:
        out.append("fullDescription does not mention Google Play billing/cancellation")
    if any(line != line.strip() for line in full.split("\n")):
        out.append("spaces at the edge of a line")
    return [f"{place}: {o}" for o in out]

places = sys.argv[1:] or sorted(p.stem for p in (HERE / "listing").glob("*.json"))
all_ = {p: json.loads((HERE / "listing" / f"{p}.json").read_text()) for p in places}
bad = [w for p, one in all_.items() for w in wrong(p, one)]
print("\n".join(bad) or f"{len(all_)} languages are right")
if bad:
    sys.exit(1)
if not sys.argv[1:]:
    (HERE / "listing.json").write_text(json.dumps(all_, ensure_ascii=False, indent=1) + "\n")
