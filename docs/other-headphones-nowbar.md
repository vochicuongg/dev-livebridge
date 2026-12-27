# Other headphones on the Now Bar (Rounds 636–638)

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
- Custom colour (Round 638): each pair has a "Màu Now Bar
  tai nghe khác" row in its island with the free HSV/hex
  picker (no official catalog exists across other brands),
  stored per pair and carried by the whole-setup JSON
  backup. Low battery red still overrides the custom
  colour. Samsung's host does not recolour the supplied
  icon to match the disc — Round 558 proved the white
  glyph sinks into light Watch discs until the app swaps
  in a black one — so on a light custom colour (relative
  luminance > 0.30, where #FFFFFF contrast drops below
  3:1) the same PNG silhouette renders black, transparent
  details still showing the disc through; the in-app
  island disc previews the same flip. Default blue and
  low-battery red keep the white icon.
