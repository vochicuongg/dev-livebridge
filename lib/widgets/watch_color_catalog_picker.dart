import 'package:flutter/material.dart';

import 'notification_color_picker.dart';

/// Round 571: Watch colour choice is no longer free-form.
/// The owner picks the device colour (automatic proven
/// colour), one official colour from the 18 Galaxy Watch
/// lines below (strap colours Bora Purple / Orange
/// included at his request), or the default blue.
const int watchDefaultBlueArgb = 0xFF2E7CF6;

class WatchColorSelection {
  const WatchColorSelection.device() : colorArgb = null;
  const WatchColorSelection.color(this.colorArgb);

  /// Null means "Màu thiết bị" (automatic).
  final int? colorArgb;
}

class WatchCatalogColor {
  const WatchCatalogColor(this.name, this.colorArgb);
  final String name;
  final int colorArgb;
}

class WatchCatalogLine {
  const WatchCatalogLine(this.line, this.colors);
  final String line;
  final List<WatchCatalogColor> colors;
}

const int _black = 0xFF383D42;
const int _midnightBlack = 0xFF2F343A;
const int _pinkGold = 0xFFD07482;
const int _silver = 0xFF8F9BA8;
const int _seaGreen = 0xFF3FA58A;
const int _cloudSilver = 0xFFA7B4BE;
const int _aquaBlack = 0xFF35424A;
const int _gold = 0xFFC79A55;
const int _mysticBronze = 0xFFC57C35;
const int _mysticSilver = 0xFF98A3AD;
const int _green = 0xFF3DA164;
const int _moonrockBeige = 0xFFCBB79A;
const int _thomBrowneSilver = 0xFFB8C0C8;
const int _graphite = 0xFF575F6C;
const int _sapphire = 0xFF2B5DB1;
const int _boraPurple = 0xFF8C78C4;
const int _blackTitanium = 0xFF3A3F45;
const int _grayTitanium = 0xFF66717D;
const int _cream = 0xFFD6BE96;
const int _white = 0xFF9FAAB5;
const int _titaniumBlue = 0xFF2E71B7;
const int _orange = 0xFFE86F28;

/// Official colours of all 18 Galaxy Watch lines
/// (Samsung Newsroom catalogues, researched 26/12/2026).
/// Size-only variants are merged per line; special
/// editions keep their real colour name.
const List<WatchCatalogLine> watchColorCatalog = <WatchCatalogLine>[
  WatchCatalogLine('Galaxy Watch', <WatchCatalogColor>[
    WatchCatalogColor('Silver', _silver),
    WatchCatalogColor('Midnight Black', _midnightBlack),
    WatchCatalogColor('Rose Gold', _pinkGold),
  ]),
  WatchCatalogLine('Galaxy Watch Active', <WatchCatalogColor>[
    WatchCatalogColor('Silver', _silver),
    WatchCatalogColor('Black', _black),
    WatchCatalogColor('Rose Gold', _pinkGold),
    WatchCatalogColor('Sea Green', _seaGreen),
  ]),
  WatchCatalogLine('Galaxy Watch Active2', <WatchCatalogColor>[
    WatchCatalogColor('Cloud Silver', _cloudSilver),
    WatchCatalogColor('Aqua Black', _aquaBlack),
    WatchCatalogColor('Pink Gold', _pinkGold),
    WatchCatalogColor('Silver', _silver),
    WatchCatalogColor('Black', _black),
    WatchCatalogColor('Gold', _gold),
  ]),
  WatchCatalogLine('Galaxy Watch3', <WatchCatalogColor>[
    WatchCatalogColor('Mystic Bronze', _mysticBronze),
    WatchCatalogColor('Mystic Silver', _mysticSilver),
    WatchCatalogColor('Mystic Black', _black),
  ]),
  WatchCatalogLine('Galaxy Watch4', <WatchCatalogColor>[
    WatchCatalogColor('Black', _black),
    WatchCatalogColor('Silver', _silver),
    WatchCatalogColor('Pink Gold', _pinkGold),
    WatchCatalogColor('Green', _green),
    WatchCatalogColor('Moonrock Beige', _moonrockBeige),
  ]),
  WatchCatalogLine('Galaxy Watch4 Classic', <WatchCatalogColor>[
    WatchCatalogColor('Black', _black),
    WatchCatalogColor('Silver', _silver),
    WatchCatalogColor('Thom Browne Silver', _thomBrowneSilver),
  ]),
  WatchCatalogLine('Galaxy Watch5', <WatchCatalogColor>[
    WatchCatalogColor('Graphite', _graphite),
    WatchCatalogColor('Silver', _silver),
    WatchCatalogColor('Pink Gold', _pinkGold),
    WatchCatalogColor('Sapphire', _sapphire),
    WatchCatalogColor('Bora Purple', _boraPurple),
  ]),
  WatchCatalogLine('Galaxy Watch5 Pro', <WatchCatalogColor>[
    WatchCatalogColor('Black Titanium', _blackTitanium),
    WatchCatalogColor('Gray Titanium', _grayTitanium),
  ]),
  WatchCatalogLine('Galaxy Watch6', <WatchCatalogColor>[
    WatchCatalogColor('Graphite', _graphite),
    WatchCatalogColor('Gold', _gold),
    WatchCatalogColor('Silver', _silver),
  ]),
  WatchCatalogLine('Galaxy Watch6 Classic', <WatchCatalogColor>[
    WatchCatalogColor('Black', _black),
    WatchCatalogColor('Silver', _silver),
  ]),
  WatchCatalogLine('Galaxy Watch FE', <WatchCatalogColor>[
    WatchCatalogColor('Black', _black),
    WatchCatalogColor('Pink Gold', _pinkGold),
    WatchCatalogColor('Silver', _silver),
  ]),
  WatchCatalogLine('Galaxy Watch7', <WatchCatalogColor>[
    WatchCatalogColor('Green', _green),
    WatchCatalogColor('Cream', _cream),
    WatchCatalogColor('Silver', _silver),
  ]),
  WatchCatalogLine('Galaxy Watch Ultra', <WatchCatalogColor>[
    WatchCatalogColor('Titanium Silver', _silver),
    WatchCatalogColor('Titanium Gray', _grayTitanium),
    WatchCatalogColor('Titanium White', _white),
    WatchCatalogColor('Titanium Orange', _orange),
  ]),
  WatchCatalogLine('Galaxy Watch8', <WatchCatalogColor>[
    WatchCatalogColor('Graphite', _graphite),
    WatchCatalogColor('Silver', _silver),
  ]),
  WatchCatalogLine('Galaxy Watch8 Classic', <WatchCatalogColor>[
    WatchCatalogColor('Black', _black),
    WatchCatalogColor('White', _white),
  ]),
  WatchCatalogLine('Galaxy Watch Ultra', <WatchCatalogColor>[
    WatchCatalogColor('Titanium Blue', _titaniumBlue),
    WatchCatalogColor('Titanium Gray', _grayTitanium),
    WatchCatalogColor('Titanium Silver', _silver),
    WatchCatalogColor('Titanium White', _white),
    WatchCatalogColor('Titanium Orange', _orange),
  ]),
  WatchCatalogLine('Galaxy Watch9', <WatchCatalogColor>[
    WatchCatalogColor('Graphite', _graphite),
    WatchCatalogColor('Cream', _cream),
    WatchCatalogColor('Silver', _silver),
  ]),
  WatchCatalogLine('Galaxy Watch Ultra2', <WatchCatalogColor>[
    WatchCatalogColor('Titanium Silver', _silver),
    WatchCatalogColor('Titanium Gray', _grayTitanium),
  ]),
];

class WatchColorCatalogPickerSheet extends StatelessWidget {
  const WatchColorCatalogPickerSheet({
    super.key,
    required this.currentColorArgb,
    required this.deviceColorArgb,
    required this.isUserChoice,
  });

  /// Effective colour now (automatic or user choice).
  final int? currentColorArgb;

  /// Round 572: automatic device colour, previewed on the
  /// "Màu thiết bị" row even while a custom colour is active.
  final int? deviceColorArgb;
  final bool isUserChoice;

  @override
  Widget build(BuildContext context) {
    final TextTheme textTheme = Theme.of(context).textTheme;
    return ConstrainedBox(
      constraints: BoxConstraints(
        maxHeight: MediaQuery.sizeOf(context).height * 0.78,
      ),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Text(
            'Màu Now Bar đồng hồ',
            style: textTheme.titleMedium?.copyWith(
              fontWeight: FontWeight.w800,
            ),
          ),
          const SizedBox(height: 12),
          _ChoiceRow(
            label: 'Màu thiết bị',
            description: 'Tự nhận diện màu vỏ/dây thật',
            colorArgb: deviceColorArgb ?? watchDefaultBlueArgb,
            selected: !isUserChoice,
            onTap: () => Navigator.of(context)
                .pop(const WatchColorSelection.device()),
          ),
          _ChoiceRow(
            label: 'Xanh mặc định',
            description: 'Luôn dùng xanh Now Bar mặc định',
            colorArgb: watchDefaultBlueArgb,
            selected:
                isUserChoice && currentColorArgb == watchDefaultBlueArgb,
            onTap: () => Navigator.of(context).pop(
              const WatchColorSelection.color(watchDefaultBlueArgb),
            ),
          ),
          const Divider(height: 24),
          Text(
            'Custom từ màu chính thức 18 dòng Galaxy Watch',
            style: textTheme.titleSmall?.copyWith(
              fontWeight: FontWeight.w700,
            ),
          ),
          const SizedBox(height: 8),
          Flexible(
            child: ListView.builder(
              shrinkWrap: true,
              itemCount: watchColorCatalog.length,
              itemBuilder: (BuildContext context, int index) {
                final WatchCatalogLine line = watchColorCatalog[index];
                return Padding(
                  padding: const EdgeInsets.only(bottom: 14),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: <Widget>[
                      Text(line.line, style: textTheme.labelLarge),
                      const SizedBox(height: 8),
                      Wrap(
                        spacing: 8,
                        runSpacing: 8,
                        children: <Widget>[
                          for (final WatchCatalogColor color in line.colors)
                            _ColorChip(
                              color: color,
                              selected: isUserChoice &&
                                  currentColorArgb == color.colorArgb,
                              onTap: () => Navigator.of(context).pop(
                                WatchColorSelection.color(color.colorArgb),
                              ),
                            ),
                        ],
                      ),
                    ],
                  ),
                );
              },
            ),
          ),
        ],
      ),
    );
  }
}

class _ChoiceRow extends StatelessWidget {
  const _ChoiceRow({
    required this.label,
    required this.description,
    required this.colorArgb,
    required this.selected,
    required this.onTap,
  });

  final String label;
  final String description;
  final int colorArgb;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return ListTile(
      contentPadding: EdgeInsets.zero,
      leading: NotificationColorSwatch(colorArgb: colorArgb, size: 32),
      title: Text(label),
      subtitle: Text(description),
      trailing: selected ? const Icon(Icons.check_circle) : null,
      onTap: onTap,
    );
  }
}

class _ColorChip extends StatelessWidget {
  const _ColorChip({
    required this.color,
    required this.selected,
    required this.onTap,
  });

  final WatchCatalogColor color;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    return InkWell(
      borderRadius: BorderRadius.circular(999),
      onTap: onTap,
      child: Container(
        padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 7),
        decoration: BoxDecoration(
          borderRadius: BorderRadius.circular(999),
          border: Border.all(
            color: selected ? scheme.primary : scheme.outlineVariant,
            width: selected ? 2 : 1,
          ),
        ),
        child: Row(
          mainAxisSize: MainAxisSize.min,
          children: <Widget>[
            NotificationColorSwatch(colorArgb: color.colorArgb, size: 18),
            const SizedBox(width: 7),
            Text(color.name),
            if (selected) ...<Widget>[
              const SizedBox(width: 5),
              Icon(Icons.check, size: 16, color: scheme.primary),
            ],
          ],
        ),
      ),
    );
  }
}
