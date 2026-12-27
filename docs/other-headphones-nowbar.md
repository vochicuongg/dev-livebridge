# Other headphones on the Now Bar (Rounds 636–644)

Every non-Galaxy Bluetooth headphone/earbud/headset line connected
to a Samsung phone gets a display-only Now Bar pill in LiveBridge.
There is no Galaxy Buds customisation, no Samsung SPP session and
no ANC/EQ control for them.

- Recognition (Round 637): brand/product name across the major
  headphone brands and form factors, Bluetooth audio class
  (headphones / wearable headset / handsfree / portable audio),
  or a live Headset/A2DP profile when name and class are both
  generic. Watch/Fit, speaker, car, video, phone and peripheral
  signals still win over the audio-profile route.
- The generic Serial Port UUID (`0x1101`) is not Samsung proof:
  soundcore and most other brands expose it for their own app.
  Explicit other-brand evidence defeats the weak Galaxy Buds
  UNKNOWN that UUID used to create (soundcore R50i feedback:
  Galaxy Buds home, Trái/Phải/Hộp `--`, setup pill). A proven
  Samsung device-ID/proprietary SPP channel and a Galaxy Buds
  name still win, and a fully renamed Galaxy pair with no
  other-brand evidence keeps its UNKNOWN battery-probe path.
- Round 641: brand lists cannot cover every line, so a factory
  product name is other-brand evidence by itself — model code
  (Air3/R50i/X9), product word + model number (Elite 10),
  all-caps brand + model suffix, or a wireless/ANC product
  phrase (SOUNDPEATS Air3 Deluxe HS feedback: 70% in the island
  but Màu/Tùy chỉnh Galaxy Buds rows and a setup pill). A human
  rename ("văn thái", "Tai nghe của tôi") has no such structure
  and keeps the renamed-Galaxy UNKNOWN probe path, unless a
  non-standard proprietary app UUID beside generic SPP proves
  another brand; phone and
  peripheral Bluetooth classes still block the factory-name
  route. After classification the pill is title "% pin",
  subtitle "<tên thiết bị> · Tai nghe", with no Galaxy Buds
  colour/customise rows in the island.
- Display: one pill per pair (LE/classic twins merged), one shared
  icon for every line — the exact PNG Cường supplied on
  2026-12-27 (white earbud pair, transparent details), shipped
  base64-encoded for both the native Now Bar and the in-app
  island — title is the Bluetooth stack
  battery percent when the stack reports one, subtitle is
  "<name> · Tai nghe". No percent or charging bolt is
  invented when the stack reports nothing. Low battery (≤15%)
  turns the pill red.
- ETA (Round 643, research-corrected): measured only,
  never guessed. There is no prior, catalogue figure or
  form-factor average, because the stack percent alone
  cannot support an exact future time: HFP/Apple battery
  reporting is commonly quantized to 10-point steps
  (Microsoft accessory guidance requires at least 11
  steps, 0..100 by 10s; Apple's AT+IPHONEACCEV digit is
  0..9 and Android maps it to (n+1)x10), voltage-based
  percent fluctuates under load and as internal
  resistance rises with aging, and Samsung/Google both
  document capacity and runtime falling with charge
  cycles, temperature and usage pattern. A chai-pin pair
  therefore drains percent faster, which only its own
  recent drain can show. The first observed percent drop
  only marks a reporting boundary (70 -> 60); the segment
  from that boundary to a later drop of at least 10
  points over at least 20 minutes is timed. History is
  recency-capped (20 effective points, so a fresh segment
  always carries at least a third of the weight) and
  expires after 30 days, segments wholly at <=30% are
  learned as a separate low-band rate and combined
  piecewise, the ETA counts down inside one reporting
  step, and it is rounded to the reporting resolution
  (10 minutes for 10-point steps) instead of claiming
  exact minutes. Only then does the title become
  "% ≈ ETA" (island subtitle likewise). Before that
  (Round 644) the same slot reads "% · học N/7" so the
  measuring state is visible instead of absent: 0/7
  before the first reporting boundary, 1/7 once a
  boundary is anchored, then the timed drop toward the
  10-point segment up to 6/7; the numeric ETA replaces
  7/7. N is measurement progress, not days, and never
  falls back when a charge or gap voids the open
  segment. Charging, a long unobserved gap
  or an implausible jump voids the open segment. The
  "≈" stays because volume, ANC, calls and idle time
  can change the future drain. Bluetooth BAS 1.1 does
  define a device-reported Battery Time Status
  ("Time until Discharged", minutes) and Battery Health
  Status, which would outrank this estimate if a pair
  exposed them, but classic HFP headphones generally do
  not expose BAS 1.1 GATT characteristics and the stack
  percent LiveBridge reads carries no time/health field,
  so no device-reported ETA is claimed. Sources:
  Bluetooth SIG Battery Service v1.1
  https://www.bluetooth.com/wp-content/uploads/Files/Specification/HTML/BAS_v1.1/out/en/index-en.html
  Microsoft Bluetooth accessory battery guidelines
  https://learn.microsoft.com/en-us/windows-hardware/design/accessory-guidelines/bluetooth-accessory-guidelines/bluetooth-accessory-guidelines-battery-profiles-services
  Android Bluetooth RemoteDevices source
  https://android.googlesource.com/platform/packages/modules/Bluetooth/+/3dbc6fb11f1fb668597bd31c43d92e16098fe6a5/android/app/src/com/android/bluetooth/btservice/RemoteDevices.java
  Samsung Buds battery aging
  https://www.samsung.com/ae/support/mobile-devices/why-does-the-battery-of-the-buds3buds3-pro-deplete-faster-than-when-it-was-first-purchased/
  Google Pixel battery capacity/aging
  https://support.google.com/pixelphone/answer/15738128
- Order: Buds/Headphones -> Watch/Fit -> Charging. Other
  headphones share Buds' top tier (same sortKey and ranking-time
  behaviour), on a silent IMPORTANCE_MAX channel like the other
  device tiers.
- Toggle: Thiết bị ngoài must be on. Per-device toggles still
  default off, so a new user enables the first headphones pair
  by hand during setup. Headphones setup is then general,
  with no distinction between Galaxy Buds and Tai nghe khác:
  that first manual setup readies every Bluetooth headphone
  pair in both directions, so disconnecting Galaxy Buds and
  connecting SOUNDPEATS shows the percent pill at once, and
  switching back to Buds shows its pill at once too, with no
  fresh toggle per pair. This also applies to installs that
  enabled any headphones pair before this round — the stored
  key is the existing opt-in, no re-setup. Switching one pair
  off stores an explicit opt-out for that pair only, Buds or
  Tai nghe khác alike. A pair enabled while misread as Galaxy
  Buds UNKNOWN keeps its enabled choice. Tap opens system
  Bluetooth settings.
- Disconnect hides the pill after the same ACL grace as Watch/Fit.
- Colour: default blue only, no custom colour for Tai
  nghe khác (custom Now Bar colour is for the Galaxy
  Buds line only). Low battery red still overrides the
  blue.
- Current headphones (Round 639): Buds vs Tai nghe khác
  follows the pair connected on Headset/A2DP now. A
  previously paired Galaxy Buds visible only through
  GATT/SPP, a cached snapshot or the held open-case entry
  no longer outranks a non-Buds pair owning the audio
  profiles (and vice versa); both owning audio, or neither
  signal known yet, keeps both.
