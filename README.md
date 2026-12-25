# sbooxify

A personal experiment: write a song name on an old BOOX Note Air 2 Plus e-ink
tablet, and have it play on a Sonos speaker. Written in Scala 3, including the
build.

Work in progress. So far the app has a typed song box, and starts and pauses
songs through the Spotify app on the tablet. Next it will talk to the Sonos
directly; see [plan.MD](plan.MD).

## Build

Needs JDK 21 and `ANDROID_HOME` pointing at an Android SDK. Mill installs
missing SDK packages once their licences are accepted.

```
./mill core.test        # logic, on the JVM
./mill app.androidApk   # out/app/androidApk.dest/app.apk
```

Not affiliated with Spotify, Sonos or Onyx.
