package sbooxify.core

enum Speaker:
  /** Sound comes out of the tablet itself. */
  case Tablet

  /** Some other device. Android doesn't say which one. */
  case Remote

case class Session(
    speaker: Speaker,
    playing: Boolean,
    title: Option[String],
    artist: Option[String]
)

enum Spotify:
  case NotInstalled

  /** Disabled, which is how BOOX "freezes" an app. */
  case Frozen
  case NoSession
  case Running(session: Session)

enum Action:
  case PlayNow

  /** Open Spotify without playing, then look again. */
  case WakeSpotify
  case CannotPlay(detail: String)

object Playback:

  /** What to do when a song is asked for. Never plays through the tablet. */
  def onPlay(spotify: Spotify, alreadyWoken: Boolean): Action = spotify match
    case Spotify.NotInstalled => Action.CannotPlay("Spotify is not installed")
    case Spotify.Frozen       => Action.CannotPlay("Spotify is frozen by BOOX")
    case Spotify.NoSession =>
      if alreadyWoken then Action.CannotPlay("Spotify did not start")
      else Action.WakeSpotify
    case Spotify.Running(session) =>
      session.speaker match
        case Speaker.Remote => Action.PlayNow
        case Speaker.Tablet => Action.CannotPlay("Spotify is not connected to a speaker")

  /** Why a song that was asked for isn't playing on the speaker, if it isn't. */
  def problemAfterPlay(spotify: Spotify): Option[String] = spotify match
    case Spotify.Running(Session(Speaker.Remote, true, _, _)) => None
    case Spotify.Running(Session(Speaker.Tablet, _, _, _)) => Some("Spotify lost the speaker")
    case Spotify.Running(_)                                => Some("The song did not start")
    case _                                                 => Some("Spotify stopped")

  def describe(spotify: Spotify): String = spotify match
    case Spotify.NotInstalled => "Spotify: not installed"
    case Spotify.Frozen       => "Spotify: frozen by BOOX"
    case Spotify.NoSession    => "Spotify: not running"
    case Spotify.Running(s) =>
      val song = (s.title.toList ++ s.artist).mkString(" - ")
      List(
        if s.playing then "Playing" else "Paused",
        if song.isEmpty then "No song" else song,
        s.speaker match
          case Speaker.Remote => "Speaker: remote"
          case Speaker.Tablet => "Speaker: this tablet"
      ).mkString("\n")
