import 'dart:io';

import 'package:flutter_test/flutter_test.dart';

void main() {
  test('F83 scans third-party music apps through Android signals', () {
    final String kotlin = File(
      'android/app/src/main/kotlin/com/appsfolder/livebridge/'
      'liveupdate/NowBriefNewsMusic.kt',
    ).readAsStringSync();
    final String manifest = File(
      'android/app/src/main/AndroidManifest.xml',
    ).readAsStringSync();

    expect(kotlin, contains('Intent.CATEGORY_APP_MUSIC'));
    expect(kotlin, contains('ApplicationInfo.CATEGORY_AUDIO'));
    expect(kotlin, contains('MEDIA_PLAY_FROM_SEARCH'));
    expect(kotlin, contains('MUSIC_PLAYER'));
    expect(kotlin, contains('MediaBrowserService'));
    expect(kotlin, contains('"audio/*"'));
    // Kotlin block comments nest: an unquoted audio/* in
    // the KDoc above installedPlatforms opened a nested
    // comment and swallowed installedPlatforms/appLabel/
    // scaledPng/openApp (F83 Windows compile failure).
    expect(kotlin, isNot(contains('for audio/*')));
    expect(kotlin, contains('NowBriefMusicDiscoveryPolicy.rank'));
    // F88 Windows compile failure: XmlPullParser has no
    // entityRefName property; ENTITY_REF exposes the
    // entity name through getName(), and only nextToken()
    // surfaces ENTITY_REF/CDSECT events.
    expect(kotlin, isNot(contains('entityRefName')));
    expect(kotlin, contains('parser.nextToken()'));
    expect(kotlin, contains('val name = parser.name'));
    expect(manifest, contains('android.intent.category.APP_MUSIC'));
    expect(manifest, contains('android:mimeType="audio/*"'));
  });
}
