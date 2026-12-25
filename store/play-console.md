# Yapclear on Google Play: every answer the Console asks for

- **Package** `cc.yapcam.yapclear`. App, free, with a subscription and one in-app product. Default language en-US.
- **Name** per language, `title` in `listing.json`: what people there search for first (read in Google Play's own suggestions on 25 December 2026), then the app's name ("Video Noise Remover: Yapclear"). Never YapCam: another developer's app has that name on Google Play.
- **Texts** in 42 languages: one file each in `listing/`, checked and joined into `listing.json` by `listing.py`.
- **Category** Video Players & Editors. **Tags** Video editor, Audio editor, Noise reduction (the closest the Console offers). **Email** hello@yapcam.cc. **Website** https://yapcam.cc/remove-background-noise. No phone number.
- **Privacy policy** https://yapcam.cc/legal/privacy#noise-remover-app.
- **Countries** all. **Ads** none. **App access** everything works without an account or a sign-in.
- **Target age** 18 and over. Not aimed at children.
- **Content rating** category Utility, Productivity, Communication or Other. No to every question (no user interaction, no sharing of location, no purchases of physical goods; digital purchase: yes, through Google Play).
- **News app** no. **Government app** no. **Financial features** none. **Health** none. **Advertising ID** not used.
- **Artificial intelligence** on-device neural speech enhancement (DeepFilterNet3) bundled in the app; no generative AI, no user prompts, no cloud inference.
- **Android 10 and later**, phones and tablets, 64 and 32 bit (`arm64-v8a`, `armeabi-v7a`, `x86_64`, all 16 KB page-aligned).
- **App signing** by Google Play; the bundle is signed with an upload key of the app's own (`sign.sh`).

## What it sells (all through Google Play Billing)

The app reads these ids; all three must be active before the first release is reviewed. `publish.py create` makes them, with every country's price. Tax category: digital app sales.

| Id | Kind | Price (US) |
| --- | --- | --- |
| `yapclear_pro`, base plan `yearly` | auto-renewing, 1 year, grace period 7 days | US$29.99 |
| `yapclear_pro`, base plan `monthly` | auto-renewing, 1 month, grace period 7 days | US$5.99 |
| `yapclear_pro_lifetime`, purchase option `buy` | one-time product, bought once, never consumed | US$49.99 |

- One offer on `yearly`: id `free-week`, for new customers who never had this subscription, one phase, free, 7 days. None on `monthly`.
- **Other countries**: `prices.json`, in each country's own currency.

## Data safety

- **Collects data: no. Shares data: no.** Videos, recordings and their sound never leave the phone. The noise model is bundled inside the app itself, so nothing is downloaded at runtime either. There is no account, no analytics and no advertising library.
- The app connects to the internet for Google Play's own billing and rating alone.
- Encrypted in transit: yes. No account, so no account deletion.

## Permissions

- `INTERNET`, `ACCESS_NETWORK_STATE` and Google Play's `BILLING` for purchases.
- Videos are chosen through Android's system Photo Picker (`PickVisualMedia`) and recordings through the system document picker (`OpenDocument`), so the app sees only the single file the person chooses.
- A finished video is saved to `Movies/Yapclear` and a finished recording to `Music/Yapclear` through MediaStore, which needs no permission on Android 10 and later.
- No `READ_MEDIA_VIDEO`, no `READ_MEDIA_AUDIO`, no `READ_MEDIA_IMAGES`, no foreground service, no camera, no microphone, no accessibility service, no display over other apps, no contacts, location or phone.

## Note for the reviewer

No account or sign-in is needed. Tap "Try our sample" on the home screen (or pick any video or audio recording on the phone). The app splits the voice from the background noise on the device, plays before and after side by side, lets you adjust how much noise is removed and toggle even louder voice, and saves a clean copy to Movies/Yapclear (or Music/Yapclear for recordings) while leaving the video picture untouched. One saved video or recording a week is free (the sample does not count); saving another shows the Yapclear Pro plans.
