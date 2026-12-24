# Wear OS companion (Galaxy Watch FE) — Round 484

LiveBridge phone app mirrors each Live Update to a small companion app on
the Galaxy Watch FE over the official Wearable Data Layer. No Shizuku, no
Accessibility, no root — "Chỉ mỗi LiveBridge là đủ".

- Phone → watch: `WearCompanionSync` publishes
  `/livebridge/update/<notificationId>` (title, text, progress) whenever a
  mirrored Live Update is posted; cancelling the phone mirror deletes the
  data item, which removes it on the watch.
- Watch → phone: swiping the update away on the watch sends
  `/livebridge/dismiss` (payload = mirrorKey); `WearDismissListenerService`
  dismisses the mirrored notification and its source on the phone.
- Control (Round 485): Quy tắc → Mạng & Kết nối → Thiết bị ngoài →
  "Đồng bộ đồng hồ (Wear OS)" toggle, default OFF like the Connected
  items. Sync runs only while External devices and this toggle are both
  on; turning either off stops sync and clears what the watch shows,
  without touching Buds or the phone-side Watch Now Bar toggles.
- The watch app (`android/wear`, same applicationId
  `com.locnall.KimGiSa`) renders each update as an ongoing notification so
  it appears in the watch Now Bar / ongoing-activity area.

## Build and install on Watch FE (one-time Wireless ADB pairing)

Phone APK is built as usual; the watch APK is a separate module:

```bat
cd /d D:\livebridge
git pull origin merge-upstream-2.2.0
D:\src\flutter\bin\flutter build apk --release
adb install -r "D:\livebridge\build\app\outputs\flutter-apk\app-release.apk"
cd android
gradlew.bat :wear:assembleRelease
```

On the watch: Settings → About watch → tap Software version 7 times to
enable Developer options, then Developer options → enable ADB debugging
and Wireless debugging, tap "Pair new device" and note the pairing code
and port. On the PC (same Wi-Fi):

```bat
adb pair <watch-ip>:<pairing-port>
adb connect <watch-ip>:<debug-port>
adb -s <watch-ip>:<debug-port> install -r wear\build\outputs\apk\release\wear-release.apk
```

Open LiveBridge on the watch once and allow notifications. After that,
Live Updates appear on the watch automatically; pairing is one-time.

## Galaxy Fit / Band limit

Galaxy Fit/Band devices (e.g. Galaxy Fit3, SM-R390) run RTOS/FreeRTOS,
not Wear OS, and cannot install third-party companion apps. There is no
honest way to put a LiveBridge companion on a Band, so Band keeps the
existing phone-side display (connected-device Now Bar capsule) only. No
fake Band button is added.
