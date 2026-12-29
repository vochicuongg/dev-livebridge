import 'package:flutter_test/flutter_test.dart';
import 'package:livebridge/screens/redesign/now_brief_content_settings.dart';
import 'package:livebridge/screens/redesign/now_brief_period.dart';
import 'package:livebridge/screens/redesign/now_brief_ranker.dart';

void main() {
  final DateTime now = DateTime(2026, 12, 29, 21, 30);
  NowBriefRankContext ctx({
    NowBriefPeriod period = NowBriefPeriod.evening,
    bool alarm = false,
    Duration? alarmIn,
    int? phone,
    bool playing = false,
    int? weatherCode,
  }) => NowBriefRankContext(
    period: period,
    hasMorningAlarm: alarm,
    alarmIn: alarmIn,
    phoneBattery: phone,
    musicPlaying: playing,
    weatherCode: weatherCode,
    temperature: weatherCode == null ? null : 27,
  );
  List<String> rank(
    NowBriefContentSettings settings,
    NowBriefRankContext context, [
    NowBriefInteractionStats? stats,
  ]) => nowBriefRankedCardIds(
    settings: settings,
    context: context,
    stats: stats ?? NowBriefInteractionStats(),
    now: now,
  );

  test('dragged manual order beats ranker and priority', () {
    final dragged = <String>[
      'news', 'music', 'wellbeing', 'phone',
      'devices', 'health', 'energy', 'alarm', 'weather',
    ];
    final settings = NowBriefContentSettings.defaults()
        .withPrioritized('weather', true)
        .withVisibleOrder(dragged);
    // F86: weather pinned first even though the drag
    // claimed it last; movable order kept below it.
    expect(
      rank(settings, ctx(phone: 5, playing: true)),
      <String>['weather', ...dragged.where((id) => id != 'weather')],
    );
  });

  test('manual priority wins over urgent auto promotion', () {
    final settings = NowBriefContentSettings.defaults()
        .withPrioritized('news', true);
    final order = rank(settings, ctx(phone: 10, playing: true));
    // F86: priority wins only below fixed weather.
    expect(order.take(2), <String>['weather', 'news']);
  });

  test('excluded card never renders however urgent', () {
    final settings = NowBriefContentSettings.defaults()
        .withIncluded('phone', false)
        .withIncluded('music', false);
    final order = rank(settings, ctx(phone: 5, playing: true));
    expect(order, isNot(contains('phone')));
    expect(order, isNot(contains('music')));
  });

  test('evening morning-alarm card is promoted', () {
    final order = rank(
      NowBriefContentSettings.defaults(),
      ctx(alarm: true, alarmIn: const Duration(hours: 10)),
    );
    expect(order.take(2), <String>['weather', 'alarm']);
  });

  test('low phone battery and playing music promote', () {
    final order = rank(
      NowBriefContentSettings.defaults(),
      ctx(period: NowBriefPeriod.afternoon, phone: 12, playing: true),
    );
    expect(order.first, 'weather');
    expect(order.skip(1).take(2),
        containsAll(<String>['phone', 'music']));
  });

  test('thunderstorm promotes weather to top', () {
    final order = rank(
      NowBriefContentSettings.defaults(),
      ctx(period: NowBriefPeriod.afternoon, weatherCode: 96),
    );
    expect(order.first, 'weather');
  });

  test('interaction learning lifts a card and decays', () {
    final stats = NowBriefInteractionStats();
    for (int i = 0; i < 10; i++) {
      stats.record('news', NowBriefInteractionStats.tapWeight, now);
    }
    final learned = rank(
      NowBriefContentSettings.defaults(),
      ctx(period: NowBriefPeriod.afternoon),
      stats,
    );
    expect(learned.indexOf('news'), lessThan(4));
    final double fresh = stats.decayedScore('news', now);
    final double monthLater = stats.decayedScore(
      'news',
      now.add(const Duration(days: 28)),
    );
    expect(monthLater, lessThan(fresh / 3));
  });

  test('stats encode/decode sanitizes unknown ids', () {
    final stats = NowBriefInteractionStats.fromEncoded(<String>[
      'news|3.5|${now.millisecondsSinceEpoch}',
      'bogus|9|${now.millisecondsSinceEpoch}',
      'music|nope|1',
    ]);
    expect(stats.encode().length, 1);
    expect(stats.encode().single, startsWith('news|'));
  });

  test('no signals keeps stable base-ish order, all included', () {
    final order = rank(
      NowBriefContentSettings.defaults(),
      ctx(period: NowBriefPeriod.midday),
    );
    expect(order.toSet(), nowBriefContentCardIds.toSet());
    expect(order.length, nowBriefContentCardIds.length);
  });

  test('weather fixed first, cannot be hidden or displaced (F86)', () {
    final settings = NowBriefContentSettings.defaults()
        .withIncluded('weather', false)
        .withPrioritized('news', true);
    final order = rank(
      settings,
      ctx(alarm: true, alarmIn: const Duration(minutes: 30),
          phone: 5, playing: true),
    );
    expect(order.first, 'weather');
    expect(order, contains('weather'));
    expect(order.toSet(), nowBriefContentCardIds.toSet());
  });
}
