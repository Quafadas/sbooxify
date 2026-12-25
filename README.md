# sbooxify

A personal experiment: write a song name on an old BOOX Note Air 2 Plus e-ink
tablet, and have it play on a Sonos speaker. Written in Scala 3, including the
build.

Work in progress. So far the app plays a Spotify track link on the Sonos,
directly over the home network. Search and handwriting come next; see
[plan.MD](plan.MD).

## Build

Needs JDK 21 and `ANDROID_HOME` pointing at an Android SDK. Mill installs
missing SDK packages once their licences are accepted.

```
./mill core.test        # logic, on the JVM
./mill app.androidApk   # out/app/androidApk.dest/app.apk
```

Not affiliated with Spotify, Sonos or Onyx.
