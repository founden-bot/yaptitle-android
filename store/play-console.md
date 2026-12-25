# Yaptwin on Google Play: every answer the Console asks for

- **Package** `cc.yapcam.yaptwin`. App, free, with a subscription and one in-app product. Default language en-US.
- **Name** per language, `title` in `listing.json`: what people there search for first (read in Google Play's own suggestions on 25 December 2026), then the app's name ("Front and Back Camera: Yaptwin"). Never YapCam: another developer's app has that name on Google Play.
- **Texts** in 42 languages: one file each in `listing/`, checked and joined into `listing.json` by `listing.py`.
- **Category** Photography. **Tags** Camera, Video recorder, Photo editor (the closest the Console offers). **Email** hello@yapcam.cc. **Website** https://yapcam.cc/dual-camera. No phone number.
- **Privacy policy** https://yapcam.cc/legal/privacy#two-camera-app.
- **Countries** all. **Ads** none. **App access** everything works without an account or a sign-in.
- **Target age** 18 and over. Not aimed at children.
- **Content rating** category Utility, Productivity, Communication or Other. No to every question (no user interaction, no sharing of location, no purchases of physical goods; digital purchase: yes, through Google Play).
- **News app** no. **Government app** no. **Financial features** none. **Health** none. **Advertising ID** not used.
- **Artificial intelligence** none.
- **Android 10 and later**, phones and tablets, 64 and 32 bit (no native code of our own).
- **App signing** by Google Play; the bundle is signed with an upload key of the app's own (`sign.sh`).

## What it sells (all through Google Play Billing)

The app reads these ids; all three must be active before the first release is reviewed. `publish.py create` makes them, with every country's price. Tax category: digital app sales.

| Id | Kind | Price (US) |
| --- | --- | --- |
| `yaptwin_pro`, base plan `yearly` | auto-renewing, 1 year, grace period 7 days | US$24.99 |
| `yaptwin_pro`, base plan `monthly` | auto-renewing, 1 month, grace period 7 days | US$4.99 |
| `yaptwin_pro_lifetime`, purchase option `buy` | one-time product, bought once, never consumed | US$39.99 |

- One offer on `yearly`: id `free-week`, for new customers who never had this subscription, one phase, free, 7 days. None on `monthly`.
- **Other countries**: `prices.json`, in each country's own currency.

## Data safety

- **Collects data: no. Shares data: no.** Videos, photos and their sound never leave the phone. There is no account, no analytics and no advertising library.
- The app connects to the internet for Google Play's own billing and rating alone.
- Encrypted in transit: yes. No account, so no account deletion.

## Permissions

- **Camera** (`CAMERA`): shows what both cameras see and films it while the person has pressed the button. Asked on the first screen; without it the sample video still opens.
- **Microphone** (`RECORD_AUDIO`): the sound of the person's own videos. Without it they are filmed silent.
- `INTERNET`, `ACCESS_NETWORK_STATE` and Google Play's `BILLING` for the purchases, and `WAKE_LOCK`, which the video library brings.
- A finished video is added to Movies/Yaptwin, a photo to Pictures/Yaptwin, through MediaStore, which needs no permission. No `READ_MEDIA_*`, no foreground service, no accessibility service, no display over other apps, no contacts, location or phone.

## Note for the reviewer

No account is needed. Allow camera and microphone. On a phone that can run both cameras at once (Android tells the app which can), the screen shows both; press the red button to film and again to stop. On a phone that cannot, the app films one side after the other: press the button to film and to stop, then once more for the other side. Then choose a layout, tap the arrows to swap the cameras at any moment, press Save. Without a camera, open the videos at the bottom left and press "Try it with our sample video". Videos of up to 30 seconds and photos are free; saving a longer one shows the plans of Yaptwin Pro.
