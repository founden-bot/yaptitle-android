"""Yaptitle on Google Play, from here: python3 store/publish.py <what>. The calls are those of YapScroll's tool (../../android/store/publish.py), for this app.

    create                                    what is sold, once: the subscription with its two plans and its free week, the one payment, prices.json per country, all active
    status                                    what each track serves, the languages of the page, what is sold
    release <signed .aab> [folder [places]]   the bundle, the page's texts, the release notes and, for the named places, the pictures
    page [folder places]                      the page's texts (and those pictures) without a new version
    draft <signed .aab> <folder>              the first upload, before Google has reviewed the app: a draft release with page and pictures, left for the Console to send
    reviews                                   what people wrote in the last week

The app's record at Google Play, its forms and its first sending to review are made in the Console by AITraining.jobs, whose developer account it is on (play-console.md)."""
import json, pathlib, sys, urllib.parse
HERE = pathlib.Path(__file__).parent
sys.path.insert(0, str(HERE.parent.parent / "android/store"))
import publish as play

VERSION = "2026/01"


def of(here: pathlib.Path, name: str, page: str, euro: dict, benefits: list[str]):
    """The app the calls below are for: its store folder, its short name, its page on our site, its euro prices, what its Pro brings (../../twin-android/store/publish.py names another)."""
    global HERE, PACKAGE, PRO, LIFETIME, PAGE, EURO, BENEFITS
    HERE, PACKAGE, PRO, LIFETIME, PAGE, EURO, BENEFITS = here, f"cc.yapcam.{name}", f"{name}_pro", f"{name}_pro_lifetime", page, euro, benefits
    play.HERE, play.PACKAGE, play.ROOT = HERE, PACKAGE, f"/androidpublisher/v3/applications/{PACKAGE}"
    play.SHOTS = 5
    play.app = lambda place: place  # store/pictures.mjs draws a set for every language of the page


def money(currency: str, amount: float) -> dict:
    units = int(amount); nanos = round((amount - units) * 100) * 10_000_000
    return {"currencyCode": currency, "units": str(units), **({"nanos": nanos} if nanos else {})}


def create(ask):
    listing = json.loads((HERE / "listing.json").read_text()); prices = {k: v for k, v in json.loads((HERE / "prices.json").read_text()).items() if k != "_doc"}
    us = prices["US"]; euro = EURO
    names = [{"languageCode": p, "title": one["product"]["title"], "description": one["product"]["description"]} for p, one in listing.items()]
    region = urllib.parse.urlencode({"regionsVersion.version": VERSION})
    def exists(path):
        try: return ask("GET", path)
        except play.Refused as e:
            if ": 404" in str(e): return None
            raise
    def plan(id_, period):
        return {"basePlanId": id_, "autoRenewingBasePlanType": {"billingPeriodDuration": period, "gracePeriodDuration": "P7D", "resubscribeState": "RESUBSCRIBE_STATE_ACTIVE", "prorationMode": "SUBSCRIPTION_PRORATION_MODE_CHARGE_ON_NEXT_BILLING_DATE"},
                "regionalConfigs": [{"regionCode": r, "newSubscriberAvailability": True, "price": money(p["currency"], p[id_])} for r, p in prices.items()],
                "otherRegionsConfig": {"usdPrice": money("USD", us[id_]), "eurPrice": money("EUR", euro[id_]), "newSubscriberAvailability": True}}
    sub = exists(f"/subscriptions/{PRO}")
    if not sub:
        sub = ask("POST", f"/subscriptions?productId={PRO}&{region}", {"packageName": PACKAGE, "productId": PRO, "listings": [{**n, **({"benefits": BENEFITS} if n["languageCode"].startswith("en") else {})} for n in names],
            "basePlans": [plan("yearly", "P1Y"), plan("monthly", "P1M")], "taxAndComplianceSettings": {"eeaWithdrawalRightType": "WITHDRAWAL_RIGHT_SERVICE"}})
    for b in sub["basePlans"]:
        if b["state"] != "ACTIVE": ask("POST", f"/subscriptions/{PRO}/basePlans/{b['basePlanId']}:activate", {})
    offers = f"/subscriptions/{PRO}/basePlans/yearly/offers"
    week = next((o for o in ask("GET", offers).get("subscriptionOffers", []) if o["offerId"] == "free-week"), None) or ask("POST", f"{offers}?offerId=free-week&{region}", {
        "packageName": PACKAGE, "productId": PRO, "basePlanId": "yearly", "offerId": "free-week",
        "phases": [{"recurrenceCount": 1, "duration": "P7D", "regionalConfigs": [{"regionCode": r, "free": {}} for r in prices], "otherRegionsConfig": {"free": {}}}],
        "regionalConfigs": [{"regionCode": r, "newSubscriberAvailability": True} for r in prices], "otherRegionsConfig": {"otherRegionsNewSubscriberAvailability": True},
        "targeting": {"acquisitionRule": {"scope": {"thisSubscription": {}}}}})
    if week["state"] != "ACTIVE": ask("POST", f"{offers}/free-week:activate", {})
    once = exists(f"/oneTimeProducts/{LIFETIME}") or ask("PATCH", f"/onetimeproducts/{LIFETIME}?allowMissing=true&updateMask=listings,purchaseOptions&{region}", {"packageName": PACKAGE, "productId": LIFETIME, "listings": names,
        "purchaseOptions": [{"purchaseOptionId": "buy", "buyOption": {"legacyCompatible": True}, "regionalPricingAndAvailabilityConfigs": [{"regionCode": r, "price": money(p["currency"], p["lifetime"]), "availability": "AVAILABLE"} for r, p in prices.items()],
            "newRegionsConfig": {"usdPrice": money("USD", us["lifetime"]), "eurPrice": money("EUR", euro["lifetime"]), "availability": "AVAILABLE"}}]})
    if once["purchaseOptions"][0]["state"] != "ACTIVE": ask("POST", f"/oneTimeProducts/{LIFETIME}/purchaseOptions:batchUpdateStates", {"requests": [{"activatePurchaseOptionRequest": {"packageName": PACKAGE, "productId": LIFETIME, "purchaseOptionId": "buy"}}]})


def draft(pass_: str, aab: pathlib.Path, pictures: pathlib.Path):
    """An app Google has not reviewed yet takes only draft releases from outside the Console."""
    listing = json.loads((HERE / "listing.json").read_text()); ask = play.Line(pass_); at = "/edits/" + ask("POST", "/edits", {})["id"]
    ask("PATCH", at + "/details", {"defaultLanguage": "en-US", "contactEmail": "hello@yapcam.cc", "contactWebsite": PAGE})
    play.side_by_side(pass_, lambda line, p: line("PUT", f"{at}/listings/{p}", {"language": p, **{k: listing[p][k] for k in ("title", "shortDescription", "fullDescription")}}), listing)
    def show(line, p):
        send = lambda kind, data, sort: line("POST", f"{at}/listings/{p}/{kind}?uploadType=media", data, sort, upload=True)
        send("icon", (HERE / "icon-512.png").read_bytes(), "image/png"); send("featureGraphic", (HERE / "feature-1024x500.png").read_bytes(), "image/png")
        for n in range(1, 6): send("phoneScreenshots", play.picture(pictures, p, n), "image/jpeg")
        if p == "en-US" and (pictures / "tablet").is_dir():  # the other languages show these where they have none
            for kind in ("sevenInchScreenshots", "tenInchScreenshots"):
                for n in range(1, 6): send(kind, play.picture(pictures / "tablet", p, n), "image/jpeg")
    play.side_by_side(pass_, show, listing)
    code = ask("POST", at + "/bundles?uploadType=media", aab.read_bytes(), "application/octet-stream", upload=True, wait=600)["versionCode"]
    ask("PUT", at + "/tracks/production", {"track": "production", "releases": [{"name": f"{(HERE.parent / 'VERSION').read_text().strip()} ({code})", "status": "draft", "versionCodes": [str(code)], "releaseNotes": [{"language": p, "text": one["updateNotes"]} for p, one in listing.items()]}]})
    ask("POST", at + ":validate"); ask("POST", at + ":commit"); print("draft release", code, "with the page in", len(listing), "languages")


def run():
    a = [x for x in sys.argv[1:] if x != "--send"]; send = "--send" in sys.argv
    what = a.pop(0) if a else sys.exit(__doc__)
    pass_ = play.token()
    if what == "create": create(play.Line(pass_)); play.status(pass_)
    elif what == "draft": draft(pass_, pathlib.Path(a[0]), pathlib.Path(a[1]))
    elif what in ("release", "page"):
        aab = pathlib.Path(a.pop(0)) if what == "release" else None
        play.change(pass_, aab, pathlib.Path(a[0]) if a else None, a[1].split(",") if a[1:] else [], send)
    elif what == "status": play.status(pass_)
    elif what == "reviews": play.reviews(pass_)
    else: sys.exit(__doc__)


if __name__ == "__main__":
    of(HERE, "yaptitle", "https://yapcam.cc/captions", {"yearly": 28.06, "monthly": 6.54, "lifetime": 56.12}, ["As many videos as you make", "Every look, every color", "No watermark", "Works without a connection"])
    run()
