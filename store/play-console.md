# Yaptitle on Google Play: every answer the Console asks for

- **Package** `cc.yapcam.yaptitle`. App, free, with a subscription and one in-app product. Default language en-US.
- **Name** per language, `title` in `listing.json`: what people there search for first, then the app's name ("Captions for Videos: Yaptitle"). Never YapCam: another developer's app has that name on Google Play.
- **Texts** in 25 languages: one file each in `listing/`, checked and joined into `listing.json` by `listing.py`. They are the languages the app both speaks and hears.
- **Category** Video Players & Editors. **Tags** Video editor, Video players & editors, Productivity (the closest the Console offers). **Email** hello@yapcam.cc. **Website** https://yapcam.cc/captions. No phone number.
- **Privacy policy** https://yapcam.cc/legal/privacy#captions-app.
- **Countries** all. **Ads** none. **App access** everything works without an account or a sign-in.
- **Target age** 18 and over. Not aimed at children.
- **Content rating** category Utility, Productivity, Communication or Other. No to every question (no user interaction, no sharing of location, no purchases of physical goods; digital purchase: yes, through Google Play).
- **News app** no. **Government app** no. **Financial features** none. **Health** none. **Advertising ID** not used.
- **Artificial intelligence**: the app turns the speech of the person's own video into text on the phone (speech recognition). It generates no pictures, voices, video or text of its own, so it is not an app with AI-generated content.
- **Android 10 and later**, phones and tablets, 64 and 32 bit.
- **App signing** by Google Play; the bundle is signed with an upload key of the app's own (`sign.sh`).

## What it sells (all through Google Play Billing)

The app reads these ids; all three must be active before the first release is reviewed. `publish.py create` makes them, with every country's price. Tax category: digital app sales.

| Id | Kind | Price (US) |
| --- | --- | --- |
| `yaptitle_pro`, base plan `yearly` | auto-renewing, 1 year, grace period 7 days | US$29.99 |
| `yaptitle_pro`, base plan `monthly` | auto-renewing, 1 month, grace period 7 days | US$6.99 |
| `yaptitle_pro_lifetime`, purchase option `buy` | one-time product, bought once, never consumed | US$59.99 |

- One offer on `yearly`: id `free-week`, for new customers who never had this subscription, one phase, free, 7 days. None on `monthly`.
- **Other countries**: `prices.json`, in each country's own currency.

## Data safety

- **Collects data: no. Shares data: no.** Videos, their sound, the captions and the projects never leave the phone. Speech is recognized on the phone. There is no account, no analytics and no advertising library.
- The app connects to the internet for two things only: Google Play's own billing and rating, and fetching the speech files of a language once from GitHub (a plain download, nothing about the person is sent).
- Encrypted in transit: yes. No account, so no account deletion.

## Permissions

- **None that a person is asked for.** The bundle holds `INTERNET` and `ACCESS_NETWORK_STATE` for the two things above, Google Play's `BILLING`, and `WAKE_LOCK`, which the video library brings to keep the processor on while a video is saved (read in the merged manifest of build 2).
- Videos are chosen in Android's photo picker or shared to the app, so it holds no `READ_MEDIA_*` permission. A captioned video is added to Movies/Yaptitle through MediaStore, which needs none.
- No camera, no microphone, no foreground service, no accessibility service, no display over other apps, no contacts, location or phone.

## Note for the reviewer

No account is needed. On the first screen press "Try it with our sample video": its captions are already written. Choose another look, change a word under "Edit text", press Save. To caption a video of your own, press "Choose a video", pick one in which somebody speaks, and say which language it is. The first time, the app fetches the speech files of that language (English 72 MB); then it hears the video on the phone. One video a week is free; saving a second one shows the plans of Yaptitle Pro. The sample never counts.
