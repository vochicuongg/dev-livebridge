# Other headphones on the Now Bar (Round 636)

Non-Galaxy headphones/earbuds connected to a Samsung phone get a
display-only Now Bar pill in LiveBridge. There is no Galaxy Buds
customisation, no Samsung SPP session and no ANC/EQ control for
them.

- Recognition: Bluetooth audio class (headphones / wearable
  headset / handsfree / portable audio), or a headphone name
  (AirPods, earbuds, headphones, headset, another brand's Buds,
  Sony WH-/WF-/MDR- models) when the class is generic. Galaxy
  Buds identity is resolved first, so Galaxy Buds keep their own
  pill and Tùy chỉnh Galaxy Buds.
- Display: one pill per pair (LE/classic twins merged), title is
  the Bluetooth stack battery percent when the stack reports one,
  subtitle is "<name> · Tai nghe". No percent, charging bolt or
  ETA is invented when the stack reports nothing. Low battery
  (≤15%) turns the pill red.
- Order: Buds/Headphones -> Watch/Fit -> Charging. Other
  headphones share Buds' top tier (same sortKey and ranking-time
  behaviour), on a silent IMPORTANCE_MAX channel like the other
  device tiers.
- Toggle: Thiết bị ngoài must be on and the pair enabled in its
  "Tai nghe khác" island (per-device toggles default off, as for
  every connected device). Tap opens system Bluetooth settings.
- Disconnect hides the pill after the same ACL grace as Watch/Fit.
