# Other headphones on the Now Bar (Rounds 636–639)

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
- Display: one pill per pair (LE/classic twins merged), one shared
  icon for every line — the exact PNG Cường supplied on
  2026-12-27 (white earbud pair, transparent details), shipped
  base64-encoded for both the native Now Bar and the in-app
  island — title is the Bluetooth stack
  battery percent when the stack reports one, subtitle is
  "<name> · Tai nghe". No percent, charging bolt or ETA is
  invented when the stack reports nothing. Low battery (≤15%)
  turns the pill red.
- Order: Buds/Headphones -> Watch/Fit -> Charging. Other
  headphones share Buds' top tier (same sortKey and ranking-time
  behaviour), on a silent IMPORTANCE_MAX channel like the other
  device tiers.
- Toggle: Thiết bị ngoài must be on and the pair enabled in its
  "Tai nghe khác" island (per-device toggles default off, as for
  every connected device). A pair enabled while misread as Galaxy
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
