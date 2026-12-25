package sbooxify.core

import java.net.Socket
import scala.collection.mutable.ListBuffer
import scala.concurrent.{Await, Future}
import scala.concurrent.ExecutionContext.Implicits.global
import scala.concurrent.duration.*

class SpotifyPlayerSuite extends munit.FunSuite:

  private class Pocket(var value: Option[String]) extends Keep:
    def read() = value
    def write(v: Option[String]) = value = v

  private val devices = """{"devices":[
    {"id":"phone","name":"mine","type":"Smartphone"},
    {"id":"other","name":"another","type":"Tablet"},
    {"id":"here","name":"mine","type":"Tablet"}]}"""

  private def state(device: String, item: String) =
    s"""{"device":{"id":"x","name":"$device","type":"Tablet"},"is_playing":true,"progress_ms":13900,"item":$item}"""

  private class Fake(answers: PartialFunction[String, Response], keep: Pocket = Pocket(Some("old"))):
    val asked = ListBuffer.empty[Request]
    var time = 0L
    var tokenReply = Response(200, """{"access_token":"abc","expires_in":3600,"refresh_token":"new"}""")
    val send: Send = request =>
      asked += request
      if request.url.contains("/api/token") then tokenReply
      else
        answers.applyOrElse(
          request.url.split("/v1/").last.takeWhile(_ != '?'),
          (p: String) => if p.endsWith("devices") then Response(200, devices) else Response(204, "")
        )
    val login = SpotifyLogin("id", keep, send, () => time)
    val player = SpotifyPlayer(login, "mine", send)
    def calls = asked.map(r => r.url.split("/").last)
    def logins = calls.count(_ == "token")

  private val track = TrackId.parse("spotify:track:1tdltVUBkiBCW1C3yB4zyD").get

  test("plays the exact track on this tablet, and looks the tablet up once"):
    val fake = Fake(PartialFunction.empty)
    fake.player.play(track)
    val sent = fake.asked.last
    assertEquals(sent.method, Some("PUT"))
    assertEquals(sent.body, Some("""{"uris":["spotify:track:1tdltVUBkiBCW1C3yB4zyD"]}"""))
    assertEquals(sent.headers("Authorization"), "Bearer abc")
    fake.player.pause()
    fake.player.resume()
    assertEquals(
      fake.calls.toList,
      List("token", "devices", "play?device_id=here", "pause?device_id=here", "play?device_id=here")
    )

  test("notices that Spotify is closed, whether or not it knew the tablet"):
    val none = Fake({ case "me/player/devices" => Response(200, """{"devices":[]}""") })
    intercept[SpotifyClosed](none.player.play(track))
    var open = true
    val closing = Fake({ case "me/player/play" if !open => Response(404, "") })
    closing.player.play(track)
    open = false
    intercept[SpotifyClosed](closing.player.play(track))
    open = true
    closing.player.play(track)
    assertEquals(closing.calls.count(_ == "devices"), 2)

  test("reads what is playing"):
    val item = """{"name":"Song","artists":[{"name":"Someone"}],"duration_ms":159600,"uri":"spotify:track:1tdltVUBkiBCW1C3yB4zyD"}"""
    val fake = Fake({ case "me/player" => Response(200, state("mine", item)) })
    assertEquals(
      fake.player.nowPlaying(),
      NowPlaying(Transport.Playing, Some("Song"), Some("Someone"), Some(Position(13900, 300)), Some(160), Some(track))
    )

  test("recognises the track asked for when Spotify swaps in another copy"):
    val item = s"""{"name":"Song","artists":[],"duration_ms":1000,"uri":"spotify:track:${"9" * 22}",
      "linked_from":{"uri":"spotify:track:${track.value}"}}"""
    val fake = Fake({ case "me/player" => Response(200, state("mine", item)) })
    assertEquals(fake.player.nowPlaying().track, Some(track))

  test("ignores what another device plays, and copes with nothing"):
    val stopped = NowPlaying(Transport.Stopped)
    assertEquals(Fake({ case "me/player" => Response(200, state("another", "null")) }).player.nowPlaying(), stopped)
    assertEquals(Fake(PartialFunction.empty).player.nowPlaying(), stopped)
    val advert = Fake({ case "me/player" => Response(200, state("mine", "null")) }).player.nowPlaying()
    assertEquals((advert.transport, advert.title), (Transport.Playing, None))

  test("passes on Spotify's reason for refusing"):
    val fake = Fake({ case "me/player/pause" => Response(403, """{"error":{"status":403,"message":"Premium required"}}""") })
    assertEquals(intercept[PlayerError](fake.player.pause()).getMessage, "Spotify refused: Premium required")

  test("renews the token when it runs out, and keeps the new refresh token"):
    val keep = Pocket(Some("old"))
    val fake = Fake(PartialFunction.empty, keep)
    fake.player.nowPlaying()
    assert(fake.asked.head.body.get.contains("refresh_token=old"))
    fake.player.nowPlaying()
    assertEquals(fake.logins, 1)
    fake.time = 3550 * 1000L
    fake.player.nowPlaying()
    assert(fake.asked.filter(_.url.contains("token")).last.body.get.contains("refresh_token=new"))
    assertEquals(keep.value, Some("new"))

  test("a login that no longer works is forgotten, but not over a passing fault"):
    val keep = Pocket(Some("old"))
    val fake = Fake(PartialFunction.empty, keep)
    fake.tokenReply = Response(503, "")
    assert(intercept[PlayerError](fake.player.nowPlaying()).mayPass)
    assertEquals(keep.value, Some("old"))
    fake.tokenReply = Response(400, "")
    intercept[LoginNeeded](fake.player.nowPlaying())
    assertEquals(keep.value, None)
    intercept[LoginNeeded](fake.player.nowPlaying())
    assertEquals(fake.logins, 2)

  test("only believes a browser that brings the right state"):
    val attempt = SpotifyLogin.Attempt("s1", "v")
    def answer(target: String) = SpotifyLogin.answer(s"GET $target HTTP/1.1", attempt)
    assertEquals(answer("/callback?code=a%2Fb&state=s1"), Some(Right("a/b")))
    assertEquals(answer("/callback?error=access_denied&state=s1"), Some(Left("access_denied")))
    assertEquals(answer("/callback?code=a&state=forged"), None)
    assertEquals(answer("/favicon.ico"), None)
    assertEquals(SpotifyLogin.answer("", attempt), None)

  test("the challenge matches the standard's own example"):
    val page = Fake(PartialFunction.empty).login
      .page(SpotifyLogin.Attempt("s", "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))
    assert(page.endsWith("code_challenge=E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"), page)

  test("waits for the browser, ignoring silent and unrelated callers"):
    val door = SpotifyLogin.listen()
    try
      def call(text: String) =
        val s = Socket("127.0.0.1", 8888)
        s.getOutputStream.write(text.getBytes)
        s.getOutputStream.flush()
        if text.nonEmpty then scala.io.Source.fromInputStream(s.getInputStream).mkString
        s.close()
      val code = Future(SpotifyLogin.await(door, SpotifyLogin.Attempt("s1", "v"), 10000))
      call("")
      call("GET /favicon.ico HTTP/1.1\r\n\r\n")
      call("GET /callback?code=xyz&state=s1 HTTP/1.1\r\n\r\n")
      assertEquals(Await.result(code, 10.seconds), "xyz")
    finally door.close()
