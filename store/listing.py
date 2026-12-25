"""The Google Play page in every language: one file each in store/listing/<Play language>.json, written by hand.
python3 store/listing.py [language ...] checks them against Play's lengths and our own rules; without a language it also joins all into listing.json."""
import json, pathlib, re, sys
HERE = pathlib.Path(__file__).parent
LONGEST = {"title": 30, "shortDescription": 80, "fullDescription": 4000, "updateNotes": 500}
# Google refuses prices, ranks, calls to install and emoji in a title or a short text; an em dash is not our style; another firm's name is not ours to use.
NEVER = re.compile("\u2014|\\b(TikTok|Instagram|YouTube|WhatsApp|Zoom|Facebook|Snapchat|CapCut|YapCam)\\b|#1|[\U0001F300-\U0001FAFF\u2600-\u27BF]")
def wrong(place: str, one: dict) -> list[str]:
    out = [f"{k}: {len(one.get(k, ''))} of {most}" for k, most in LONGEST.items() if not 0 < len(one.get(k, "")) <= most]
    if not 0 < len(one.get("product", {}).get("description", "")) <= 80: out.append("product.description: 1 to 80")
    if set(one) != {*LONGEST, "product", "shots", "captionWords"} or len(one["shots"]) != 5 or one["product"].get("title") != "Yaptitle Pro": out.append("keys: title, shortDescription, fullDescription, updateNotes, shots (5), captionWords, product {title: Yaptitle Pro, description}")
    text = json.dumps(one, ensure_ascii=False)
    if (m := NEVER.search(text)): out.append(f"not allowed: {m.group()!r}")
    if "Yaptitle" not in one.get("fullDescription", ""): out.append("fullDescription does not name Yaptitle")
    if any(line != line.strip() for line in one.get("fullDescription", "").split("\n")): out.append("spaces at the edge of a line")
    return [f"{place}: {o}" for o in out]
places = sys.argv[1:] or sorted(p.stem for p in (HERE / "listing").glob("*.json"))
all_ = {p: json.loads((HERE / "listing" / f"{p}.json").read_text()) for p in places}
bad = [w for p, one in all_.items() for w in wrong(p, one)]
print("\n".join(bad) or f"{len(all_)} languages are right")
if bad: sys.exit(1)
if not sys.argv[1:]: (HERE / "listing.json").write_text(json.dumps(all_, ensure_ascii=False, indent=1) + "\n")
