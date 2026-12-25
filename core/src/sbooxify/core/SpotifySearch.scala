package sbooxify.core

import java.net.URLEncoder
import java.nio.charset.StandardCharsets.UTF_8
import java.util.Base64

case class Track(id: TrackId, title: String, artists: List[String])

/** Finds tracks by name. Needs an app from Spotify's developer site, but no user login.
  *
  * Every call blocks, and throws [[PlayerError]] or `IOException`.
  */
class SpotifySearch(
    clientId: String,
    clientSecret: String,
    send: Send = Http.send,
    now: () => Long = () => System.currentTimeMillis
):
  private val MostSpotifyGives = 10
  private val Shown = 5

  private case class Token(value: String, expires: Long)
  private var token: Option[Token] = None

  /** The best matches, leaving out any that Spotify marks as explicit. */
  def tracks(text: String): List[Track] =
    val query = URLEncoder.encode(text.trim, "UTF-8")
    val found = send(
      Request(
        s"https://api.spotify.com/v1/search?type=track&limit=$MostSpotifyGives&q=$query",
        Map("Authorization" -> s"Bearer ${currentToken()}")
      )
    )
    if found.status == 401 then token = None
    val clean =
      for
        item <- json(found, "search")("tracks")("items").arr.toList
        if !item("explicit").bool
        id <- TrackId.parse(item("uri").str)
      yield Track(id, item("name").str, item("artists").arr.toList.map(_("name").str))
    clean.take(Shown)

  private def currentToken(): String =
    token.filter(_.expires > now()).getOrElse(newToken()).value

  private def newToken(): Token =
    if clientId.isEmpty || clientSecret.isEmpty then
      throw PlayerError("Built without spotify.properties")
    val basic = Base64.getEncoder.encodeToString(s"$clientId:$clientSecret".getBytes(UTF_8))
    val reply = json(
      send(
        Request(
          "https://accounts.spotify.com/api/token",
          Map(
            "Authorization" -> s"Basic $basic",
            "Content-Type" -> "application/x-www-form-urlencoded"
          ),
          Some("grant_type=client_credentials")
        )
      ),
      "login"
    )
    // Renew a minute early, so it can't run out mid-request
    val fresh = Token(reply("access_token").str, now() + (reply("expires_in").num.toLong - 60) * 1000)
    token = Some(fresh)
    fresh

  private def json(response: Response, what: String): ujson.Value =
    response.status match
      case 200 => ujson.read(response.body)
      case 429 => throw PlayerError("Too many searches. Try again later")
      case n   => throw PlayerError(s"Spotify $what failed ($n)")
