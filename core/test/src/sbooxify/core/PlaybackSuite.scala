package sbooxify.core

class PlaybackSuite extends munit.FunSuite:

  private def running(speaker: Speaker) =
    Spotify.Running(Session(speaker, playing = false, Some("Yellow Submarine"), Some("The Beatles")))

  test("plays when connected to a remote speaker"):
    assertEquals(Playback.onPlay(running(Speaker.Remote), alreadyWoken = false), Action.PlayNow)

  test("never plays through the tablet"):
    for woken <- List(true, false) do
      Playback.onPlay(running(Speaker.Tablet), woken) match
        case Action.CannotPlay(_) => ()
        case other                => fail(s"expected CannotPlay, got $other")

  test("wakes Spotify once, then gives up"):
    assertEquals(Playback.onPlay(Spotify.NoSession, alreadyWoken = false), Action.WakeSpotify)
    assertEquals(
      Playback.onPlay(Spotify.NoSession, alreadyWoken = true),
      Action.CannotPlay("Spotify did not start")
    )

  test("a frozen Spotify is reported, not woken"):
    assertEquals(
      Playback.onPlay(Spotify.Frozen, alreadyWoken = false),
      Action.CannotPlay("Spotify is frozen by BOOX")
    )

  test("checks that the song really started on the speaker"):
    def after(speaker: Speaker, playing: Boolean) =
      Playback.problemAfterPlay(Spotify.Running(Session(speaker, playing, None, None)))
    assertEquals(after(Speaker.Remote, playing = true), None)
    assertEquals(after(Speaker.Remote, playing = false), Some("The song did not start"))
    assertEquals(after(Speaker.Tablet, playing = true), Some("Spotify lost the speaker"))
    assertEquals(Playback.problemAfterPlay(Spotify.NoSession), Some("Spotify stopped"))

  test("describes the song and speaker"):
    assertEquals(
      Playback.describe(running(Speaker.Remote)),
      "Paused\nYellow Submarine - The Beatles\nSpeaker: remote"
    )
    assertEquals(
      Playback.describe(Spotify.Running(Session(Speaker.Tablet, playing = true, None, None))),
      "Playing\nNo song\nSpeaker: this tablet"
    )
