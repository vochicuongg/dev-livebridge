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

/// Tracks routes so a Now Bar tap can return to an
/// already open destination instead of stacking a
/// duplicate, and so routes above it can be removed
/// instantly (F94: animated popUntil flashed the
/// pages underneath, including LiveBridge home).
class _RouteNameTracker extends NavigatorObserver {
  final List<Route<dynamic>> _routes = <Route<dynamic>>[];

  bool contains(String name) => _routes.any(
    (Route<dynamic> r) => r.settings.name == name,
  );

  /// Routes above the topmost route named [name],
  /// topmost first; empty when already on top/absent.
  List<Route<dynamic>> routesAbove(String name) {
    final int index = _routes.lastIndexWhere(
      (Route<dynamic> r) => r.settings.name == name,
    );
    if (index < 0 || index == _routes.length - 1) {
      return const <Route<dynamic>>[];
    }
    return _routes.sublist(index + 1).reversed.toList();
  }

  @override
  void didPush(Route<dynamic> route, Route<dynamic>? previousRoute) {
    _routes.add(route);
  }

  @override
  void didPop(Route<dynamic> route, Route<dynamic>? previousRoute) {
    _routes.remove(route);
  }

  @override
  void didRemove(Route<dynamic> route, Route<dynamic>? previousRoute) {
    _routes.remove(route);
  }

  @override
  void didReplace({
    Route<dynamic>? newRoute,
    Route<dynamic>? oldRoute,
  }) {
    final int index = oldRoute == null
        ? -1
        : _routes.indexOf(oldRoute);
    if (index >= 0) {
      if (newRoute != null) {
        _routes[index] = newRoute;
      } else {
        _routes.removeAt(index);
      }
    } else if (newRoute != null) {
      _routes.add(newRoute);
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

  /// F94: MainActivity maps a cold/killed external
  /// destination intent to the Flutter initial route
  /// synchronously (getInitialRoute), so the first
  /// frame already has the destination on top of
  /// home instead of rendering home, consuming the
  /// destination after that frame, then pushing over
  /// it (Cường recording 30/12/2026 18:57: home UI
  /// for one frame on Now Brief / Now Bar taps).
  /// The pending native destination is then only a
  /// receipt to clear once, not a second navigation.
  bool _initialDestinationRoutePendingClear =
      WidgetsBinding
              .instance
              .platformDispatcher
              .defaultRouteName ==
          '/now-brief' ||
      WidgetsBinding
              .instance
              .platformDispatcher
              .defaultRouteName ==
          '/galaxy-buds';

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    // Warm start: Buds Now Bar tap while LiveBridge is running.
    LiveBridgePlatform.setDestinationHandler(_openDestination);
    // Cold start: destination already in the initial
    // route stack; just clear the native receipt.
    WidgetsBinding.instance.addPostFrameCallback((_) {
      unawaited(_consumeInitialDestination());
      unawaited(LiveBridgePlatform.destinationFrameReady());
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
      if (destination == null) return;
      if (_initialDestinationRoutePendingClear) {
        // Cold route already opened this destination
        // in the first frame; do not navigate twice.
        // Only the first receipt clears this way, so
        // a later warm tap whose channel delivery
        // failed still navigates on resume.
        _initialDestinationRoutePendingClear = false;
        return;
      }
      await _openDestination(destination);
    } finally {
      _consumingInitialDestination = false;
    }
  }

  /// External destination route with no entry
  /// transition: a Material slide/fade reveals the
  /// page underneath (home) while it runs. Back
  /// keeps a normal reverse transition.
  PageRoute<void> _destinationRoute(
    String name,
    WidgetBuilder builder,
  ) {
    return PageRouteBuilder<void>(
      settings: RouteSettings(name: name),
      transitionDuration: Duration.zero,
      reverseTransitionDuration: const Duration(
        milliseconds: 300,
      ),
      pageBuilder:
          (
            BuildContext context,
            Animation<double> animation,
            Animation<double> secondaryAnimation,
          ) => builder(context),
      transitionsBuilder:
          (
            BuildContext context,
            Animation<double> animation,
            Animation<double> secondaryAnimation,
            Widget child,
          ) => child,
    );
  }

  Route<void> _initialRoute(String name) {
    switch (name) {
      case '/now-brief':
        final int entryToken =
            NowBriefScreen.issueEntryToken();
        return _destinationRoute(
          '/now-brief',
          (BuildContext context) => NowBriefScreen(
            entry: NowBriefEntry.capsule,
            entryToken: entryToken,
          ),
        );
      case '/galaxy-buds':
        return _destinationRoute(
          '/galaxy-buds',
          (BuildContext context) => const BudsHomeScreen(),
        );
      default:
        return MaterialPageRoute<void>(
          settings: const RouteSettings(name: '/'),
          builder: (BuildContext context) =>
              const HomeRedesignScreen(),
        );
    }
  }

  /// F94: reveal an already-open destination without
  /// animated pops through the pages above it.
  void _revealExisting(
    NavigatorState navigator,
    String name,
  ) {
    for (final Route<dynamic> route
        in _routeTracker.routesAbove(name)) {
      navigator.removeRoute(route);
    }
  }

  void _signalDestinationFrameReady() {
    WidgetsBinding.instance.addPostFrameCallback((_) {
      unawaited(LiveBridgePlatform.destinationFrameReady());
    });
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
        _revealExisting(navigator, '/now-brief');
        // F69/F83: reusing the open Brief's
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
        _signalDestinationFrameReady();
        return;
      }
      final int entryToken = NowBriefScreen.issueEntryToken();
      unawaited(
        navigator.push<void>(
          _destinationRoute(
            '/now-brief',
            (BuildContext context) => NowBriefScreen(
              entry: NowBriefEntry.capsule,
              entryToken: entryToken,
            ),
          ),
        ),
      );
      _signalDestinationFrameReady();
      return;
    }
    if (destination != 'galaxy_buds') return;
    if (_routeTracker.contains('/galaxy-buds')) {
      _revealExisting(navigator, '/galaxy-buds');
      _signalDestinationFrameReady();
      return;
    }
    unawaited(
      navigator.push<void>(
        _destinationRoute(
          '/galaxy-buds',
          (BuildContext context) => const BudsHomeScreen(),
        ),
      ),
    );
    _signalDestinationFrameReady();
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
          // F94: initial stack is built atomically.
          // A destination initial route sits on top
          // of home from the first frame (back
          // returns home); normal launch is home only.
          onGenerateInitialRoutes: (String initialRoute) {
            if (initialRoute == '/now-brief' ||
                initialRoute == '/galaxy-buds') {
              return <Route<void>>[
                _initialRoute('/'),
                _initialRoute(initialRoute),
              ];
            }
            return <Route<void>>[_initialRoute('/')];
          },
          onGenerateRoute: (RouteSettings settings) =>
              _initialRoute(settings.name ?? '/'),
        );
      },
    );
  }
}
