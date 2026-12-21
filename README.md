# LiveBridge
> This app is a fork of the [livebridge](https://github.com/appsfolder/livebridge), which uses the Samsung whitelisted and closed API for the Now Bar and uses a spoof for com.locnall.KimGiSa to avoid whitelist

---

## Bản mod bởi Võ Chí Cường

Đây là bản mod cá nhân của [LiveBridge](https://github.com/appsfolder/livebridge), do **[Võ Chí Cường](https://github.com/vochicuongg)** phát triển và duy trì, tập trung vào trải nghiệm **Samsung Now Bar** (thử nghiệm chính trên Galaxy Z Flip5, One UI 9):

- **Khung trả lời Now Bar tự vẽ** khi bấm "Trả lời": thẻ cuộc trò chuyện kèm thanh nhập liệu mang **đúng màu của ứng dụng đó** (khớp màu viên Now Bar khi thu gọn), nền **gradient 50-50** và hiệu ứng **kính mờ** phía sau.
- **Vuốt thẻ như chồng thẻ Now Bar**: kéo thẻ xuống để chuyển sang cuộc trò chuyện tiếp theo đang có nút Trả lời; thẻ được thả sẽ **bật lên và xếp ra phía sau** thẻ kế tiếp, đi vòng hết chồng thẻ.
- **Trả lời từ đồng hồ Wear OS**: sau khi trả lời thành công, thông báo gương và thông báo gốc đều được dọn, giống thao tác trên điện thoại.
- **Việt hoá** phần cài đặt cấu hình ứng dụng và từ điển thông báo.
- Giữ nguyên định danh bản fork: gói ứng dụng `com.locnall.KimGiSa` (namespace `com.kakao.taxi`).

> Dự án gốc thuộc về [appsfolder](https://github.com/appsfolder) — toàn bộ nội dung giới thiệu dưới đây là của dự án gốc.


## Galaxy Buds (fork addition)

This branch (`galaxy-buds-clean`) is the cleaned-up Galaxy Buds work for upstream review. Diagnostic logging, local tooling files, and dead resources are removed; Buds behaviour is unchanged from the tested fork branch.

Branch map in this fork:

- `pre-galaxy-buds-clean` — the fork state immediately before Galaxy Buds support was added, with local junk and secrets removed.
- `galaxy-buds-clean` — this branch: the Galaxy Buds implementation on top of that base, cleaned for review.
- `merge-upstream-2.2.0` — the owner's day-to-day test branch; not the review branch.

What it adds:

- Samsung Now Bar capsule/card for Galaxy Buds: left/right/case battery, charging state, per-device toggle.
- Noise control (Off / ANC and per-model modes) from Now Bar and the in-app Galaxy Buds home, kept in sync both ways, with the blue train/liquid button animation.
- In-app Galaxy Buds manager: equalizer (presets + custom 9-band where supported), touch controls, find earbuds, fit test on supported models, battery ETA with a one-week learning period, and per-model feature gating for the Galaxy Buds line (see `docs/galaxy-buds-feature-matrix.md`). Firmware update is intentionally excluded; unsupported features are hidden, never faked.
- Persistent Bluetooth Classic SPP session to the earbuds (Samsung manager channel), with BLE advertisements used as refresh triggers. While LiveBridge holds the SPP session, Samsung's own Buds manager stays disconnected; turn the Buds capsule off to hand the channel back.

Device-proven on Galaxy Buds3 with a Galaxy Z Flip5. Other Buds models follow Samsung documentation and protocol analysis and still need real-device logs before being called supported.

Key files:

- `android/app/src/main/kotlin/com/appsfolder/livebridge/liveupdate/GalaxyBudsSppClient.kt` — SPP session, protocol, commands.
- `.../GalaxyBudsModel.kt` — model catalog and feature gating.
- `.../GalaxyBudsBleScanner.kt`, `.../GalaxyBudsBatteryEta.kt`, `.../GalaxyBudsAncReceiver.kt`
- `.../LiveUpdateNotifier.kt` — Now Bar capsule/card rendering and animation posts.
- `lib/screens/redesign/buds_home_screen.dart`, `buds_eq_screen.dart`, `buds_feature_screens.dart` — in-app manager UI.

LiveBridge is a Flutter Android app with native Kotlin logic that converts regular notifications into Android Live Updates (Live Activity-like UX on Android 16+)

## Download

If you just want to install the app, use the download page:

- https://appsfolder.github.io/livebridge/

Before installing the APK:

- Use Android 16 or newer
- Disable Play Protect during installation

## Discussion

For feature discussions, testing notes, and development topics, use the LiveBridge Telegram topics:

- https://t.me/livebridge_dev

## For Users

LiveBridge is made for users first. You do not need to build the project yourself unless you want to contribute or test version changes.

## Screenshots

### First Slide

![First Slide](assets/screenshots/FirstSlide-lb.png)

### Second Slide

![Second Slide](assets/screenshots/SecondSlide-lb.png)

### Third Slide

![Third Slide](assets/screenshots/ThirdSlide-lb.png)

## Core features

- Converts progress notifications into Live Updates
- Smart status detection (taxi, delivery, food order flows, even weather)
- OTP code extraction from notifications
- Real-time island navigation
- App filtering modes
- Per-app presentation overrides
- Much, much more

## Small features you'll love

- Haptic feedback
- Predictive back gesture
- Edge-to-edge layout without app bars
- Customizable parsing dictionaries
- Dictionary auto-update
- Decent FGS
- Animated dynamic island

## Exclusive features

- Xiaomi's native Hyper Island (shout out to [D4vidDf](https://github.com/D4vidDf/HyperIsland-ToolKit))
- Samsung Now Bar API 

## Requirements

- Flutter SDK 3.35.7
- Android SDK configured to compile and target Android 16
- Android 16+ device

## Quick Start

```bash
flutter pub get
flutter run
```

## Build

Debug APK:

```bash
flutter build apk --debug
```

Release APK:

```bash
flutter build apk --release
```

## Permissions and Device Setup

For stable behavior, the app usually needs:

- Notification Listener access
- Notification permission for LiveBridge itself
- Live Updates permission (where required by system/vendor)
- Background activity/battery exclusion on some OEM ROMs

## Known Issues

- On AOSP, app icon and label behavior may differ from OEM firmware
- AoD and `isOngoing` behavior vary across OEM vendors

- NOT WORKING on Chinese OriginOS
- NOT WORKING on CMF devices
- Working badly on Nothing devices without Progress Glyph indicators

## Notes

- Feel free to open issues or pull requests. LiveBridge is under active development
- Testing on multiple OEMs is highly recommended

## License

LiveBridge is licensed under GPL-3.0-or-later. See [LICENSE](LICENSE).

Redistributed builds, forks, and modified versions must preserve the attribution
notice in [NOTICE](NOTICE), clearly identify themselves as based on the original
LiveBridge project, and provide corresponding source code when distributing
APK builds or other binaries.

## Credits

- [D4vidDf](https://github.com/D4vidDf/HyperIsland-ToolKit) for the Hyper Island toolkit
- [RossSihovsk](https://github.com/RossSihovsk/LiveMedia) for the Live Media

