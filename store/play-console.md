# Google Play Console setup for Yapmask (`cc.yapcam.yapmask`)

- **App name:** Video Background: Yapmask
- **Default language:** English (United States)
- **App or game:** App, Free
- **Package:** `cc.yapcam.yapmask`
- **Privacy policy:** `https://yapcam.cc/legal/privacy#video-background-app`
- **Data safety:** No user data collected or shared (empty `safety.csv`).
- **In-app products:**
  - Subscription `yapmask_pro`: base plans `yearly` ($29.99/yr, 7-day free trial offer `free-week`) and `monthly` ($5.99/mo).
  - One-time product `yapmask_pro_lifetime` ($49.99).
- **Upload key SHA-256:** generated via `store/sign.sh` in `.secrets/signing/yapmask-upload.p12`.
- **Automated publishing:** `python3 store/publish.py` uploads the signed AAB, 40 localized store listings, icon, feature graphic, emulator screenshots, 174 country prices, and plans once the app record exists on the shared O-mega Enterprise Play account (opens 28 December 2026 via AITraining.jobs).
