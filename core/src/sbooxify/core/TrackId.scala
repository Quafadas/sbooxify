package sbooxify.core

/** The 22 characters that identify a track on Spotify. */
opaque type TrackId = String

object TrackId:
  private val Link = """.*\btrack[:/]([A-Za-z0-9]{22})(?![A-Za-z0-9]).*""".r

  /** Accepts a share link or a `spotify:track:` URI. */
  def parse(text: String): Option[TrackId] = text.trim match
    case Link(id) => Some(id)
    case _        => None

  extension (id: TrackId) def value: String = id
