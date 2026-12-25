package sbooxify.core

enum Transport:
  case Playing, Paused, Stopped, Changing

/** The song is from `millis` to `millis + within` in. A Sonos only reports whole seconds. */
case class Position(millis: Long, within: Long)

/** @param duration in seconds */
case class NowPlaying(
    transport: Transport,
    title: Option[String] = None,
    artist: Option[String] = None,
    position: Option[Position] = None,
    duration: Option[Int] = None,
    track: Option[TrackId] = None
)

/** Somewhere to play songs. Every call blocks, and throws [[PlayerError]] or `IOException`. */
trait Player:
  /** Replaces what is playing. */
  def play(track: TrackId): Unit
  def pause(): Unit

  /** Carries on with whatever is loaded. */
  def resume(): Unit
  def nowPlaying(): NowPlaying
