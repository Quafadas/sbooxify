# sbooxify

A personal experiment: write a song name on an old BOOX Note Air 2 Plus e-ink
tablet, and have it play on a Sonos speaker. Written in Scala 3, including the
build.

Write with the pen, using the tablet's own handwriting keyboard. The app
searches Spotify, you tap a match, and it plays on the Sonos directly over the
home network. See [plan.MD](plan.MD) for the design.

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

Building needs JDK 21 and `ANDROID_HOME` pointing at an Android SDK. Mill installs
missing SDK packages once their licences are accepted.

```
./mill core.test        # logic, on the JVM
./mill app.androidApk   # out/app/androidApk.dest/app.apk
```

Not affiliated with Spotify, Sonos, Onyx or LRCLIB.
