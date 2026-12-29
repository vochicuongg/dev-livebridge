import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_localizations/flutter_localizations.dart';

import 'l10n/app_locale_controller.dart';
import 'platform/livebridge_platform.dart';
import 'screens/redesign/buds_home_screen.dart';
import 'screens/redesign/home_redesign_screen.dart';
import 'screens/redesign/now_brief_screen.dart';
import 'theme/livebridge_tokens.dart';

Future<void> main() async {
  WidgetsFlutterBinding.ensureInitialized();
  await SystemChrome.setPreferredOrientations(const <DeviceOrientation>[
    DeviceOrientation.portraitUp,
  ]);
  final Brightness platformBrightness =
      WidgetsBinding.instance.platformDispatcher.platformBrightness;
  SystemChrome.setEnabledSystemUIMode(SystemUiMode.edgeToEdge);
  SystemChrome.setSystemUIOverlayStyle(
    LbAppTheme.overlayStyle(platformBrightness),
  );
  await loadAppLocalePreference();
  runApp(const LiveBridgeApp());
}

/// Tracks route names so a Now Bar tap can return to an already
/// open Galaxy Buds home instead of stacking a duplicate.
class _RouteNameTracker extends NavigatorObserver {
  final List<String?> _names = <String?>[];

  bool contains(String name) => _names.contains(name);

  @override
  void didPush(Route<dynamic> route, Route<dynamic>? previousRoute) {
    _names.add(route.settings.name);
  }

  @override
  void didPop(Route<dynamic> route, Route<dynamic>? previousRoute) {
    _names.remove(route.settings.name);
  }

  @override
  void didRemove(Route<dynamic> route, Route<dynamic>? previousRoute) {
    _names.remove(route.settings.name);
  }

  @override
  void didReplace({
    Route<dynamic>? newRoute,
    Route<dynamic>? oldRoute,
  }) {
    final int index = _names.indexOf(oldRoute?.settings.name);
    if (index >= 0) {
      _names[index] = newRoute?.settings.name;
    } else if (newRoute != null) {
      _names.add(newRoute.settings.name);
    }
  }
}

class LiveBridgeApp extends StatefulWidget {
  const LiveBridgeApp({super.key});

  @override
  State<LiveBridgeApp> createState() => _LiveBridgeAppState();
}

class _LiveBridgeAppState extends State<LiveBridgeApp>
    with WidgetsBindingObserver {
  final GlobalKey<NavigatorState> _navigatorKey =
      GlobalKey<NavigatorState>();
  final _RouteNameTracker _routeTracker = _RouteNameTracker();
  bool _consumingInitialDestination = false;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    // Warm start: Buds Now Bar tap while LiveBridge is running.
    LiveBridgePlatform.setDestinationHandler(_openDestination);
    // Cold start: Buds Now Bar tap launched LiveBridge.
    WidgetsBinding.instance.addPostFrameCallback((_) {
      unawaited(_consumeInitialDestination());
    });
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state != AppLifecycleState.resumed) return;
    // F83: a destination intent delivered while the
    // activity/engine was not ready stays pending
    // natively; consume it on resume instead of losing
    // the entry (and its animation token) entirely.
    unawaited(_consumeInitialDestination());
  }

  Future<void> _consumeInitialDestination() async {
    if (_consumingInitialDestination) return;
    _consumingInitialDestination = true;
    try {
      final String? destination =
          await LiveBridgePlatform.consumeInitialDestination();
      if (destination != null) {
        await _openDestination(destination);
      }
    } finally {
      _consumingInitialDestination = false;
    }
  }

  Future<void> _openDestination(String destination) async {
    final NavigatorState? navigator = _navigatorKey.currentState;
    if (navigator == null) return;
    if (destination == 'now_brief' ||
        destination == 'now_brief_widget') {
      if (_routeTracker.contains('/now-brief')) {
        // Capsule tap over an already-open preview still
        // counts as reading the brief (Feature F2).
        unawaited(LiveBridgePlatform.markNowBriefOpened());
        navigator.popUntil(
          (Route<dynamic> route) => route.settings.name == '/now-brief',
        );
        // F69/F83: popUntil reuses the open Brief's
        // State, whose card reveals already completed,
        // so a retained-route entry skipped the entrance
        // animation that in-app Open Now Brief (fresh
        // push) plays. Every capsule/card and widget
        // tap issues a fresh entry token and replays
        // with the same duration/stagger; the token is
        // only consumed once Brief is resumed and the
        // top page route, so bring-forward cannot burn
        // it off-screen on the 2nd/3rd entry.
        NowBriefScreen.replayEntrance();
        return;
      }
      final int entryToken = NowBriefScreen.issueEntryToken();
      await navigator.push<void>(
        MaterialPageRoute<void>(
          settings: const RouteSettings(name: '/now-brief'),
          builder: (BuildContext context) => NowBriefScreen(
            entry: NowBriefEntry.capsule,
            entryToken: entryToken,
          ),
        ),
      );
      return;
    }
    if (destination != 'galaxy_buds') return;
    if (_routeTracker.contains('/galaxy-buds')) {
      navigator.popUntil(
        (Route<dynamic> route) => route.settings.name == '/galaxy-buds',
      );
      return;
    }
    await navigator.push<void>(
      MaterialPageRoute<void>(
        settings: const RouteSettings(name: '/galaxy-buds'),
        builder: (BuildContext context) => const BudsHomeScreen(),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    return ValueListenableBuilder<Locale?>(
      valueListenable: appLocaleOverrideNotifier,
      builder: (BuildContext context, Locale? locale, _) {
        return MaterialApp(
          title: 'LiveBridge',
          debugShowCheckedModeBanner: false,
          navigatorKey: _navigatorKey,
          navigatorObservers: <NavigatorObserver>[
            _routeTracker,
            NowBriefScreen.routeObserver,
          ],
          locale: locale,
          supportedLocales: supportedAppLocales(),
          localizationsDelegates: const <LocalizationsDelegate<dynamic>>[
            GlobalMaterialLocalizations.delegate,
            GlobalWidgetsLocalizations.delegate,
            GlobalCupertinoLocalizations.delegate,
          ],
          theme: LbAppTheme.light(),
          darkTheme: LbAppTheme.dark(),
          themeMode: ThemeMode.system,
          home: const HomeRedesignScreen(),
        );
      },
    );
  }
}
