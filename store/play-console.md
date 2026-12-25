# Yapblur on Google Play: Console setup reference

- **Package** `cc.yapcam.yapblur`. App, free, with subscription (`yapblur_pro`, base plans `yearly` with 7-day `free-week` offer and `monthly`) and one-time product (`yapblur_pro_lifetime`, purchase option `buy`). Default language `en-US`.
- **Category** Video Players & Editors. **Email** `hello@yapcam.cc`. **Website** `https://yapcam.cc/blur-video`. **Privacy policy** `https://yapcam.cc/legal/privacy#face-blur-app`.
- **Data safety**: Collects data: no. Shares data: no. Face detection uses ML Kit's bundled on-device model (`com.google.mlkit:face-detection:16.1.7`); rendering uses OpenGL ES on-device; zero uploads, no account, no ads, no analytics.
- **Permissions**: `INTERNET`, `ACCESS_NETWORK_STATE`, and Google Play Billing. Videos and photos open via Android's Photo Picker (`PickVisualMedia`) or `OpenDocument`, and exports save to `Movies/Yapblur` or `Pictures/Yapblur` via MediaStore with zero storage permissions.
- **Reviewer walkthrough**: No login needed. Tap "Try our sample" on the home screen. Both faces are detected on-device and blurred; tap any face thumbnail to toggle clear, switch Blur/Mosaic/Solid, add a custom blur area, and tap Save to export to `Movies/Yapblur`. One video or photo per week is free (the sample does not count).
