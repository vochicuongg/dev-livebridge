# Samsung Health Data SDK (optional, Feature F27)

The Energy Score card reads the real score through the
official Samsung Health Data SDK. Samsung ships it only
as a proprietary AAR from the Samsung Developer portal
(developer.samsung.com/health/data), not on Maven, and
its licence bars redistribution, so the AAR is never
committed here.

To enable on your own phone:

1. Download Samsung Health Data SDK v1.1.0 from the
   Samsung Developer portal:
   https://developer.samsung.com/health/data/process.html
   (Samsung account sign-in required; the AAR cannot be
   redistributed or committed).
2. Copy `samsung-health-data-api-1.1.0.aar` from the
   zip's `libs/` folder into this folder
   (`android/app/libs/`).
3. Rebuild and reinstall LiveBridge.
4. In Samsung Health: Settings > About Samsung Health >
   tap the version line 10 times > Developer mode
   (Samsung Health Data SDK) > turn on
   Developer Mode for Data Read.
5. Open Now Brief and allow the Energy Score consent.

Without the AAR the app still builds; the card honestly
reports the SDK missing. Distributing LiveBridge with
Energy Score reading to other users additionally needs
Samsung partnership approval (package + signing SHA-256
registration); developer mode is for own-device testing
only and must not be presented to users as the route.
