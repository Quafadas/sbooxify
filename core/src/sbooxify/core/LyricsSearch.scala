package sbooxify.core

import java.net.URLEncoder

/** Finds timed lyrics in LRCLIB, a free public database that needs no account.
  *
  * Every call blocks, and throws [[PlayerError]] or `IOException`.
  */
class LyricsSearch(send: Send = Http.send):

  def find(title: String, artist: String, duration: Int): Option[Lyrics] =
    exact(title, artist, duration).orElse(similar(title, artist, duration))

  private def exact(title: String, artist: String, duration: Int): Option[Lyrics] =
    ask("get", "track_name" -> title, "artist_name" -> artist, "duration" -> duration.toString)
      .flatMap(timed)

  /** The same song under a slightly different name. The length has to match, or
    * the timing would be wrong.
    */
  private def similar(title: String, artist: String, duration: Int): Option[Lyrics] =
    val plainTitle = title.split(" - ").head
    ask("search", "track_name" -> plainTitle, "artist_name" -> artist).toList
      .flatMap(_.arr)
      .map(song => (math.abs(song("duration").num - duration), song))
      .filter(_._1 <= 2)
      .sortBy(_._1)
      .flatMap((_, song) => timed(song))
      .headOption

  private def timed(song: ujson.Value): Option[Lyrics] =
    song.obj.get("syncedLyrics").flatMap(_.strOpt).flatMap(Lyrics.parse)

  private def ask(path: String, query: (String, String)*): Option[ujson.Value] =
    val text = query.map((k, v) => s"$k=${URLEncoder.encode(v, "UTF-8")}").mkString("&")
    val response = send(
      Request(s"https://lrclib.net/api/$path?$text", Map("User-Agent" -> "lyrics-client/1.0"))
    )
    response.status match
      case 200 => Some(ujson.read(response.body))
      case 404 => None
      case n   => throw PlayerError(s"Lyrics search failed ($n)")
