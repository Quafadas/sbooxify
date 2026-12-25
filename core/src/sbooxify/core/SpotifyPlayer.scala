package sbooxify.core

/** Raised when Spotify isn't running on this device, or is out of touch. */
class SpotifyClosed extends PlayerError("Spotify isn't answering on this tablet")

/** Controls the Spotify app on this device, through Spotify's servers.
  *
  * @param deviceName what this device calls itself, to tell it from another tablet
  */
class SpotifyPlayer(login: SpotifyLogin, deviceName: String, send: Send = Http.send) extends Player:
  private val Api = "https://api.spotify.com/v1/me/player"

  /** The answer spends a varying time on its way. */
  private val PositionWithin = 300L

  private var device: Option[String] = None

  def play(track: TrackId): Unit =
    command("play", ujson.write(ujson.Obj("uris" -> ujson.Arr(s"spotify:track:${track.value}"))))

  def pause(): Unit = command("pause", "")
  def resume(): Unit = command("play", "")

  def nowPlaying(): NowPlaying =
    val response = ask(Api)
    val state = Option.when(response.status != 204)(ujson.read(response.body))
    // Spotify answers for whichever device the account last used
    state.filter(s => isHere(s("device"))) match
      case None => NowPlaying(Transport.Stopped)
      case Some(s) =>
        val transport = if s("is_playing").bool then Transport.Playing else Transport.Paused
        val item = s.obj.get("item").filterNot(_.isNull)
        NowPlaying(
          transport,
          item.map(_("name").str),
          item.flatMap(_.obj.get("artists")).flatMap(_.arr.headOption).map(_("name").str),
          s("progress_ms").numOpt.map(ms => Position(ms.toLong, PositionWithin)),
          item.map(i => (i("duration_ms").num / 1000).round.toInt),
          // Spotify may swap in another copy of a track, and then says which one was asked for
          item
            .map(i => i.obj.get("linked_from").filterNot(_.isNull).getOrElse(i))
            .flatMap(_.obj.get("uri"))
            .flatMap(_.strOpt)
            .flatMap(TrackId.parse)
        )

  private def isHere(d: ujson.Value): Boolean =
    d("type").str == "Tablet" && d("name").str == deviceName

  private def command(action: String, body: String): Unit =
    val id = device.orElse(findDevice()).getOrElse(throw SpotifyClosed())
    // Forgotten unless this works
    device = None
    ask(s"$Api/$action?device_id=$id", Some(body), Some("PUT"))
    device = Some(id)

  private def findDevice(): Option[String] =
    ujson.read(ask(s"$Api/devices").body)("devices").arr.find(isHere).flatMap(_("id").strOpt)

  private def ask(url: String, body: Option[String] = None, method: Option[String] = None): Response =
    val headers = Map("Authorization" -> s"Bearer ${login.token()}", "Content-Type" -> "application/json")
    val response = send(Request(url, headers, body, method))
    response.status match
      case n if n < 300 => response
      case 401 =>
        login.reject()
        throw PlayerError("Spotify didn't accept the login. Try again", mayPass = true)
      case 404 => throw SpotifyClosed()
      case 429 => throw PlayerError("Spotify is busy. Try again in a minute")
      case n   => throw PlayerError(s"Spotify refused: ${reason(response).getOrElse(s"HTTP $n")}", mayPass = n >= 500)

  private def reason(response: Response): Option[String] =
    scala.util.Try(ujson.read(response.body)("error")("message").str).toOption
