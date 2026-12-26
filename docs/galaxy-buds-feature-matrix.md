# Galaxy Buds feature matrix (Round 626)

Catalog source of truth: `GalaxyBudsModel.kt`. UI visibility and
the native command guard both use it; a feature not listed for
the connected model is hidden and its SPP command is refused.
UNKNOWN guesses nothing: About only, no noise slider.

Legend: **direct** = LiveBridge sends a real SPP command
and/or runs the phone-side engine itself (Round 579: 360,
neck, Bixby/voice, voice notifications, hearing, Blade
Lights — no Samsung-app delegation); **delegate** column
below is historical Round 353 wording, superseded by the
Round 579 notes; **hidden** = not offered by that model.
Firmware update is excluded by owner decision.

| Model | Noise | EQ | Touch | Direct extras | Delegate | Hidden / unproven |
|---|---|---|---|---|---|---|
| Buds SM-R170 | Ambient/Off | 5 presets | tap/hold | find, rename, reset | notifications | in-ear setting, gaming, seamless, balance, voice wake-up, 360, fit |
| Buds+ SM-R175 | Ambient/Off | 5 presets | tap/hold | gaming, seamless (rev ≥11), in-ear, find, rename, reset | notifications | balance, voice wake-up (Bixby by hold only), 360, fit |
| Buds Live SM-R180 | ANC/Off | 5 presets | tap/hold | gaming, seamless (rev ≥3), balance (rev ≥7), in-ear, find, rename, reset | notifications, voice, 360 | hearing (legacy label was balance only), fit, voice detect, adaptive |
| Buds Pro SM-R190 | ANC/Ambient/Off | 5 presets | tap/hold | gaming, seamless, voice detect, balance (rev ≥5), one-ear (rev ≥8), in-ear, find, rename, reset | notifications, voice, 360 | fit, adaptive, hearing |
| Buds2 SM-R177 | ANC/Ambient/Off | 5 presets | tap/hold, call (rev ≥7) | gaming, seamless, balance, one-ear (rev ≥3), fit, in-ear, find, rename, reset | notifications, voice, 360 | voice detect, adaptive |
| Buds2 Pro SM-R510 | ANC/Ambient/Off | 5 presets | tap/hold, call (rev ≥1) | gaming, seamless, voice detect, balance, one-ear, fit, in-ear, find, rename, reset | notifications, voice, 360, hearing, neck | adaptive EQ (Samsung TBU), custom EQ |
| Buds FE SM-R400N | ANC/Ambient/Off | 5 presets | tap/hold, call | gaming, seamless, balance, one-ear, fit, in-ear, find, rename, reset | notifications, voice, hearing | 360, voice detect, adaptive |
| Buds Core SM-R410 | ANC/Ambient/Off | 5 presets | tap/hold, call | gaming, seamless, balance, one-ear, fit, in-ear, find, rename, reset | notifications | voice wake-up, 360, hearing, neck |
| Buds3 SM-R530 | ANC/Off | 6 presets + custom 9-band | pinch/swipe/call | gaming, seamless, adaptive EQ, balance, one-ear, voice boost pair (rev ≥3), in-ear, find, rename, reset | notifications, voice, 360, neck | ambient, voice detect, fit, lights, hearing |
| Buds3 Pro SM-R630 | ANC/Adaptive/Ambient/Off | 6 presets + custom | pinch/swipe/call | gaming, seamless, voice detect, adaptive EQ, voice boost pair, balance, one-ear, fit, in-ear, find, rename, reset | notifications, voice, 360, hearing, lights, neck | — |
| Buds3 FE SM-R420 | ANC/Ambient/Off | 6 presets + custom | pinch/swipe/call | gaming, seamless, voice boost pair, balance, one-ear, fit, in-ear, find, rename, reset | notifications, voice, 360 (no head tracking) | voice detect, adaptive EQ, neck (no gyro), lights |
| Buds4 SM-R540 | ANC/Adaptive/Ambient/Off | 6 presets + custom | pinch/swipe/call | gaming, seamless, adaptive EQ, balance, one-ear, in-ear, find, rename, reset | notifications, voice, 360, neck | voice detect, fit, hearing, lights |
| Buds4 Pro SM-R640 | ANC/Adaptive/Ambient/Off | 6 presets + custom | pinch/swipe/call | gaming, seamless, voice detect, adaptive EQ, balance, one-ear, fit, in-ear, find, rename, reset | notifications, voice, 360, hearing, neck | lights (removed), voice boost pair |
| UNKNOWN | none | none | none | About only | none | everything until model is identified |

## Protocol notes

- Noise: modern msg 120 (Buds Pro onward); legacy Ambient
  msg 128 (Buds/Buds+); legacy ANC msg 152 (Live). UUIDs:
  legacy `00001102…`, standard `00001101…`, modern
  `2e73a4ad…`.
- Touch options msg 144 payload by generation: 5 bytes legacy,
  5/7 standard tap, 9 Buds3 pinch, 10 Buds4 pinch.
  Round 613 REA: official Khóa cảm ứng exists on tap
  generations only (Buds..Buds Core); pinch Buds3/3 Pro/
  3 FE/Buds4/4 Pro hide the row, refuse touchLock, and
  ignore any stale locked preference in msg 144.
- Gaming: msg 135 payload `[2/0]` pre-Buds3, msg 133
  payload `[1/0]` Buds3 generation (REA).
- Preset EQ msg 134: original Buds `[enabled, preset+5]`;
  pre-Buds3 one byte `0=off, 1..5`; Buds3 generation
  `0=Balanced, 1..5, 7=Custom`. Custom table msg 137 is
  Buds3 generation only and is never forgotten by presets.
- Find start: msg 160 older models, msg 166 Buds3
  generation incl. Pro/FE/Buds4 (REA).
- Fit test msg 157/158 only on catalogued models. Buds3
  firmware ignores it (device proof 2026-12-21).
- Round 579 REA protocol, corrected Round 625: Blade
  Lights style rides msg 144 10-byte payload [8] (3 Pro
  only; Buds3 FE has no earbud blade LED, only the case
  status LED, and keeps the 10-byte touch payload with
  [8]=0), sync/off msg 142;
  hearing customize-ambient msg 130 6-byte, readback ext
  [25]/[26]; 360 msg 124 [spatial, head] (1-byte Live/Pro),
  sensor control msg 195, GRV msg 194;
  neck msg 201 + pose engine + reminder notification;
  Bixby wake msg 151, language 153, keyword 102, hot
  commands msg 100, wake event msg 154; voice notifications
  phone TTS with msg 164 start/done and msg 165 stop.
- Revision-gated features stay hidden/refused until an
  extended-status frame proves the firmware revision.

## Evidence still needed

Only Buds3 on the owner's Flip5 is device-proven. Before
calling another model supported, capture on that model:
model/device-ID detection, status/extended-status frames
(charging byte offset, ext revision), noise ACK + confirmed
mode, EQ preset ACK/audible change, touch payload ACK,
find start/stop/mute, fit result (where catalogued), and
reset only with a pair the owner accepts re-pairing.
Round 579 features still need per-model device logs
(ACK/readback + audible/visible effect) before being called
device-proven; only Buds3 is owner-testable today. Siren,
auto-power and head gestures stay hidden until REA proves
payload + model + revision.

## Round 613: 360 audio ShtCore sequence

REA jellymgr 8.5.26070351 (ShtCoreImpl): the old LiveBridge
position string sent a raw quaternion float, which ShtCore
never sends. Round 613 implements the proven sequence:

- Setting on: `feature=true;`, SoundAlive
  `SPATIAL_AUDIO_SWITCH=1`, `Spatializer.semSetEnabled(true)`.
- Running gate: setting + connected + media active +
  wearing (wear transition delayed 3 s, wear-off
  immediate; explicit toggle while already wearing is
  immediate, Round 620) +
  proper A2DP route to this pair + (screen on or phone
  GAME_ROTATION_VECTOR present). No media/wearing/route
  means not running, however the switch is set.
- Running on: Dolby `SemDolbyAudioEffect` session -3,
  save previous profile, `setProfileEnabled(true)` +
  `setProfile(8)`; SoundAlive `SPATIAL_AUDIO=1`;
  `enable=true;ht_enable=<head>;` on SEM_PLATFORM_INT
  >= 140100. Gate loss / setting off restores the
  previous Dolby profile (5 = off), writes
  `SPATIAL_AUDIO=0`, and setting-off also sends
  `feature=false;`, `SPATIAL_AUDIO_SWITCH=0` and
  `semSetEnabled(profile != 5)` so user Dolby is not
  forced off. `g_effect_headtracker_available=` tracks
  connected + setting + head switch.
- Head pose: buds GRV msg 194 sub 32 (role = final
  byte == 0 on long frames) fused with phone
  GAME_ROTATION_VECTOR (type 15, 10 ms) and the
  jellymgr head-to-buds constants, EMA alpha 0.5 on
  sin/cos, yaw unwrap + first-sample recenter
  (Round 620 REA; was 1 s hold), pitch
  sign-inverted, polled every 10 ms as
  `g_effect_headtracking_fx;position=<yaw*128>,<-pitch*128>,<roll*128>`
  with no trailing semicolon. Native `libRelativeQuat.so`
  is not copied; fusion is standard quaternion math
  (`q_phone^-1 * q_head2buds * q_buds`) and its
  axis/sign still needs Buds3 + Flip5 device proof.
- Limits: `semSetEnabled`, `SemDolbyAudioEffect`,
  `semGetActiveStreamDevice` and the SoundAlive provider
  (`content://com.sec.android.app.soundalive.compatibility.SAContentProvider`,
  keys `DOLBY_ATMOS_LEVEL`, `SPATIAL_AUDIO_SWITCH`,
  `SPATIAL_AUDIO`, `SPATIAL_AUDIO_DEVICE_CONNECTED`) are
  hidden/signature-gated Samsung surfaces. Every call is
  reflection + try/catch with a `Buds 360 ...` log line;
  a denied call is reported in logcat, never claimed as
  working. Decisive device log:
  `adb logcat -d -s "LiveUpdateListener:I" | findstr /I /C:"Buds 360"`.

## Round 615: 360 audit fixes

- Lifecycle: disconnect/simulator shutdown and
  setting-off both undo exactly the phone state
  LiveBridge turned on (`feature=false`,
  `SPATIAL_AUDIO_SWITCH=0`, sem restored from the Dolby
  profile); state never turned on by LiveBridge is not
  cleared. Desired-off saved while disconnected asserts
  msg 124 = 0 on reconnect; desired-on asserts msg 124
  = 1. Restore honours the catalog + ext-revision gate
  (Live/Pro/Buds2), and a restore blocked by the phone
  gate or an unknown revision retries from snapshots
  every 5 s until configured + asserted.
- Dolby/SoundAlive: reflection return codes are checked
  (error int / false is failure, not success), a failed
  restore keeps the previous profile for the next stop
  and never logs "restored", and a failed activation
  retries while running. A proven-absent Dolby surface
  stops retrying. None of this guarantees Samsung
  permission: hidden/signature-gated calls can still be
  denied, in which case 360 may not run and the
  `Buds 360 ... ok=false` / `failed` log lines say so.
- Gate/races: speaker/wired active route never passes;
  Bluetooth route with blank/redacted address passes by
  type. Gate poll, wearing delay, playback callback and
  SoundAlive receiver run on the spatial thread with
  identity-guarded timers; infra registration retries
  after a transient failure.
- Fusion: phone GRV older than 1 s is stale and unused;
  switching between phone-fused and buds-only pose
  re-baselines instead of keeping a constant yaw offset.
  Axis/sign still needs Buds3 + Flip5 device proof.

## Round 616: 360 sensitivity toward the original

Owner device proof (27/12): 360 head tracking works on
Buds3 + Flip5, but moves less than the Samsung app.
REA jellymgr RelativeQuat.a + Ca.k: original gain is
exactly 1:1, smoothing EMA alpha 0.5 on sin/cos, wire
poll 10 ms — all already matched. The hand-written
fusion therefore loses amplitude versus native
RelativeQuat, so output yaw/pitch/roll get a modest
1.15 gain; alpha stays 0.5 to avoid jitter. Needs the
owner's A/B feel test against the Samsung app.

## Round 621: Samsung main-item menu regroup

Tùy chỉnh Galaxy Buds feature section regrouped like the
original Buds3 app (REA main items, group cards):
Hiệu ứng và chất lượng âm thanh (Equalizer, Âm thanh,
Âm thanh 360, Tăng cường thính giác); Điều khiển tai
nghe (Điều khiển cảm ứng, Nhận diện đeo tai, Đèn tai
nghe); Điều khiển bằng giọng nói (Bixby/lệnh giọng nói,
Thông báo giọng nói); Quản lý kết nối (Kết nối liền
mạch); Tính năng nâng cao (Chế độ chơi game, Giãn cổ,
Kiểm tra độ vừa tai); Hỗ trợ group with Tìm tai nghe
của bạn; Gợi ý và hướng dẫn sử dụng; Thông tin tai
nghe. Chẩn đoán, Nghe phát sóng âm thanh (Auracast) and
Cập nhật phần mềm tai nghe (FOTA) have no real body and
stay hidden — no fake buttons. Structure/subtitles are
pure in `buds_menu.dart`, gated by the same catalog
(main with no visible sub is hidden, UNKNOWN = Thông
tin only), snapshot-tested for all 13 models + UNKNOWN
in `test/buds_menu_test.dart`. Bodies/commands, header/
hero/battery/noise slider, Now Bar, Tắt/ANC, Custom EQ
and the 360 engine are unchanged.

## Round 626: whole-line audit, latest Samsung docs

All 13 models re-checked against Samsung manuals/spec
pages (Dec 2026). Catalog changes: original Buds loses
the in-ear detection setting (starts at Buds+); Buds+
and Buds Core lose Bixby voice wake-up (hold-only /
spec No); Buds Live loses hearing enhancements (its
legacy label was the balance slider; msg 130 starts at
Buds2 Pro/Buds FE); Buds Core gains fit test (SM-R410
manual); Buds3 Pro and Buds3 FE gain the Boost dialogue
+ Loudness normalization pair; Buds3 FE gains Custom EQ
(SM-R420 manual) and loses neck stretch (no gyro;
360 without head tracking was already gated).
Confirmed unchanged: Buds4 full 4-mode noise despite
open fit, no lights on Buds4/4 Pro, Buds FE/Core no
360, voice detect Pro/Buds Pro/2 Pro/4 Pro only.
Known Samsung features with no LiveBridge body stay
hidden, never fake: Auracast (2 Pro/3/3 Pro/4/4 Pro),
siren detect (3 Pro/4 Pro), head gestures (4/4 Pro),
ANC/ambient intensity (3 Pro/4 Pro), Adapt sound and
hearing test/aid (3 Pro/4 Pro, regional rollout).
Buds4 voice-boost pair is unproven (loudness
normalization reported, dialogue boost not in Samsung
docs) and stays out until REA/device evidence.
