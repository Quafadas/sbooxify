# Handwritten song player for a BOOX Note Air 2 Plus

## Goal

Write a song name on the e-ink tablet, and it plays on the living room Sonos.
This is a personal experiment for one tablet at home.

A second goal is to learn how the tablet works. Rooting may come later, but the
app must not depend on it.

## Design

```
pen -> BOOX handwriting keyboard -> text
            -> Spotify Web API search  -> pick from the top matches -> track ID
            -> Sonos, over the home network
```

Spotify's API only does the search. The Sonos streams the song itself, using
the Spotify account linked in the Sonos app. The Spotify app isn't needed on
the tablet.

### Why not play through the Spotify app?

This was the first design. It worked, but:

- Spotify lets another app play, pause and read the status, but silently
  ignores requests to choose a song in the background. Its app has to come to
  the front for a second or two.
- BOOX turns Wi-Fi off when the tablet sleeps, which drops the speaker. It
  doesn't come back on waking.
- Reconnecting means tapping through Spotify's screens, and the device list
  only opens once a song is loaded.
- Android only says "remote speaker", not which one.
- BOOX "freezes" (disables) apps, including newly installed ones.

### Why not play through the Web API?

A device marked `is_restricted` accepts no Web API commands, and Sonos speakers
are reported to be restricted. Not tested here.

The drum kit does use it, as the Spotify app on the tablet isn't restricted.

## What we have proven

Tested on 25 December 2026:

| Finding | Evidence |
|---|---|
| Scala 3.7.3, built with Mill 1.4.2, runs on the tablet | App opens in under a second on Android 11 |
| The Sonos plays a Spotify track sent straight to it | Playing within about 3 seconds, queue untouched |
| The same works from our app on the tablet | About 2 seconds from Play to music |
| Search needs only a client ID and secret, no user login | "yelow submarin" finds the right song |
| The Spotify app can start a song by name | Search intent, including from a cold start |
| `adb shell cmd media_session dispatch pause` probably crashes Spotify | Crash log at the same time; pausing from our app is fine |

Not tested yet:

- [ ] Whether the handwriting keyboard needs an internet connection

## Milestones

### 1. Scala on the tablet: done

### 2. Play on the Sonos: done

- Find the speaker by name on the network, rather than fixing its address.
- Call its AVTransport service on port 1400: `SetAVTransportURI`, then `Play`.
- Read the Spotify service details from the Sonos where possible.
- Show title, artist and playing state, with Pause.

This interface isn't officially supported by Sonos, so an update could break it.

**Done when:** a button on the tablet plays a fixed track on the Sonos.

### 3. Search: done

- Read the client ID and secret from `spotify.properties`, which git ignores.
- They end up inside the APK, so don't share it.
- Show the top five matches and play the one tapped.
- Leave out tracks that Spotify marks as explicit. Always on, with no setting.

**Done when:** typing a title finds and plays the song.

### 4. Handwriting: done

- The BOOX keyboard has a pen mode that writes into any text box, so the app
  needs no recognition of its own.
- The keyboard opens by itself, and the app searches once the pen rests. It then
  closes the keyboard, whose writing area otherwise swallows taps on the results.
- Google's ML Kit was the other option. It adds about 16 MB and a writing screen
  to build, but would work without BOOX's keyboard.

### 5. Drum kit: done

- The TD-17 plays what the tablet sends over Bluetooth, so the Spotify app on the
  tablet has to play the music.
- The Web API makes it play an exact track while it stays in the background. That
  needs one login, kept on the tablet.
- Spotify must be running. If not, the app opens it, which takes about 6 seconds,
  and comes back. Starting only its background service was not enough.
- Nothing plays unless the kit is connected, or it would come out of the tablet.
- Spotify reports a position 0.2 to 0.9 seconds ahead of the tablet, so the words
  move on by a fixed offset. Reading the position on the tablet is exact, but
  needs notification access, which isn't worth it.

### 6. Daily use

- Large targets, high contrast, no animation.
- Say plainly what went wrong: no Wi-Fi, speaker not found, song not found.
- Keep trying for a minute after waking, while Wi-Fi returns: built.
- Black on white with outlines, to suit e-ink: built.
- Turn off BOOX's freeze for the app, and check it stays off after updates.

## Scala

- **Scala 3.7.3.** Scala 3.8 and later compile `lazy val` to `VarHandle`, which
  Android only has from API 33. The tablet is on API 30.
- **Plain Android views**, not Jetpack Compose, which needs a Kotlin compiler
  plugin.
- **`core` has no Android imports**, so its logic is tested on the JVM. It can
  still call Java methods that Android 11 lacks, such as
  `InputStream.readAllBytes`, so try new code on the tablet too.

## Root (later, separate track)

Only once the app works, and never a requirement. The bootloader already reports
as unlocked.

1. Get a USB "Qualcomm EDL 9008" cable, and confirm it works on this tablet
   before writing anything.
2. Dump every partition except user data, check hashes and keep a second copy.
3. Write the **unmodified** boot image back and check that the tablet boots.
4. Patch the boot image with Magisk and write it to the active slot only.

Rules:

- Never write `xbl*`, `abl*`, `tz*`, `rpm*`, `hyp*` or `devcfg*`.
- No custom e-ink waveforms or voltage changes: they can damage the screen.
- **Claude Code must ask before running any command that writes to a partition.**

References:

- [Rooting guide for this model](https://www.mobileread.com/forums/showthread.php?t=349397)
- [Boox Palma project](https://github.com/erickarnis/boox-palma-1)
- [open-boox](https://github.com/kylesmile/open-boox)
- [Unofficial BOOX pen SDK docs](https://progressive-kiwi.github.io/onyx-inking-unofficial-docs/)
