# Other headphones on the Now Bar (Rounds 636–642, 645)

Round 645 removed the Round 643/644 measured ETA and
"học N/7" learning state for Tai nghe khác: the pill
and island show Bluetooth battery percent only.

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
  "<name> · Tai nghe". No percent or ETA is invented when
  the stack reports nothing. Round 645 adds the Galaxy Buds
  Now Bar charging bolt and low-battery red: the bolt shows
  only on real evidence — the Samsung Battery widget entry
  for the pair carrying its bolt node, or the stack percent
  rising while the pair stays continuously connected (a
  rise after a long gap, charged in the case, proves
  nothing; a drop or an explicit widget entry without the
  bolt clears it) — and ≤20% turns the pill red while not
  charging (charging keeps the default blue with the bolt).
  The Galaxy Buds battery tube (Now Bar card rows and
  Galaxy Buds home) likewise fills red at ≤20% and not
  charging; the Buds pill colour itself is unchanged.
- Order (notification shade only, Round 646):
  Buds/Headphones -> Watch/Fit -> Charging. Other
  headphones share Buds' top tier (same sortKey and ranking-time
  behaviour), on a silent IMPORTANCE_MAX channel like the other
  device tiers. The tiered sortKeys/anchors apply only while
  unlocked: the same notification also feeds the lock-screen
  pill, so while locked every tier posts with one neutral
  sortKey and keeps the time it first appeared (recorded per
  capsule, since the shade anchors distort `Notification.when`;
  a capsule first appearing while locked starts at now like any
  new notification). The lock pill therefore stays at Samsung's
  default placement: LiveBridge never re-ranks it by itself,
  and it only moves when the user manipulates it. Lock/unlock
  reposts the capsules so each surface gets its own ranking;
  a shade pulled down while still locked therefore shows the
  neutral order until unlock, because Android gives one
  notification one ranking. Round 647: the lock/unlock
  broadcast can arrive while KeyguardManager still reports
  the previous state, so the settled state is rechecked
  (350ms/1.2s/2.5s) and only a real flip reposts; the
  lock -> shade flip also clean-reposts each tier once
  (cancel + notify) so the Samsung shade host resorts
  instead of keeping the neutral lock rows, with Buds on
  the top sortKey and a fresh ranking time so it cannot
  sink below Watch/Fit or Charging. The shade -> lock flip
  stays an in-place update, preserving the lock pill.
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
  Buds line only). Low battery (≤20%, not charging) red
  still overrides the blue.
- Current headphones (Round 639): Buds vs Tai nghe khác
  follows the pair connected on Headset/A2DP now. A
  previously paired Galaxy Buds visible only through
  GATT/SPP, a cached snapshot or the held open-case entry
  no longer outranks a non-Buds pair owning the audio
  profiles (and vice versa); both owning audio, or neither
  signal known yet, keeps both.
