# sbooxify

A personal experiment: write a song name on an old BOOX Note Air 2 Plus e-ink
tablet, and have it play on a Sonos speaker. Written in Scala 3, including the
build.

Write with the pen, using the tablet's own handwriting keyboard. The app
searches Spotify, you tap a match, and it plays on the Sonos directly over the
home network. See [plan.MD](plan.MD) for the design.

It can also play on a Roland TD-17 drum kit, which the tablet reaches over
Bluetooth. There the tablet's own Spotify app plays the music, and Sbooxify
controls it through Spotify's Web API.

Sing shows the words in time with the song. They come from
[LRCLIB](https://lrclib.net), which is sent the title, artist and length of
whatever is playing while that screen is open.

## Build

Search needs an app from [Spotify's developer site](https://developer.spotify.com/dashboard).
Put its credentials in `spotify.properties`, which git ignores:

```
clientId=...
clientSecret=...
```

They are readable inside the built APK, so don't share it.

For the drums, also:

- List `http://127.0.0.1:8888/callback` as a redirect URI for the Spotify app.
- Pair the tablet with "TD-17 AUDIO", not "TD-17 MIDI". It only appears after
  starting pairing on the drum module.
- Install Spotify on the tablet, and tap Drums to log in.
- Let Sbooxify come back by itself after opening Spotify:
  `adb shell appops set sbooxify.app SYSTEM_ALERT_WINDOW allow`

To make Sbooxify the home screen, so that it opens when the tablet starts:
`adb shell cmd package set-home-activity sbooxify.app/.MainActivity`.
The grid button opens the BOOX home screen, for settings and other apps. To undo it:
`adb shell cmd package set-home-activity com.onyx/.StartupActivity`

Building needs JDK 21 and `ANDROID_HOME` pointing at an Android SDK. Mill installs
missing SDK packages once their licences are accepted.

```
./mill core.test        # logic, on the JVM
./mill app.androidApk   # out/app/androidApk.dest/app.apk
```

Not affiliated with Spotify, Sonos, Onyx, Roland or LRCLIB.
