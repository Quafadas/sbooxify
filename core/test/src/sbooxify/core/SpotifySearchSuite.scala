package sbooxify.core

import scala.collection.mutable.ListBuffer

class SpotifySearchSuite extends munit.FunSuite:

  private val login = Response(200, """{"access_token":"abc","expires_in":3600}""")
  private val found = Response(
    200,
    """{"tracks":{"items":[{"name":"Yellow Submarine","uri":"spotify:track:1tdltVUBkiBCW1C3yB4zyD","explicit":false,
      |"artists":[{"name":"The Beatles"},{"name":"Friend"}]}]}}""".stripMargin
  )

  private class Fake(search: Response = found):
    val asked = ListBuffer.empty[Request]
    var time = 0L
    val send: Send = request =>
      asked += request
      if request.url.contains("/api/token") then login else search
    val spotify = SpotifySearch("id", "secret", send, () => time)
    def logins = asked.count(_.url.contains("/api/token"))

  test("finds tracks"):
    val fake = Fake()
    val List(track) = fake.spotify.tracks(" yelow submarin & more "): @unchecked
    assertEquals(track.id.value, "1tdltVUBkiBCW1C3yB4zyD")
    assertEquals((track.title, track.artists), ("Yellow Submarine", List("The Beatles", "Friend")))
    val request = fake.asked.last
    assert(request.url.endsWith("&q=yelow+submarin+%26+more"), request.url)
    assertEquals(request.headers("Authorization"), "Bearer abc")

  test("leaves out explicit tracks, and keeps the rest in order"):
    val items = (0 to 9).map: n =>
      s"""{"name":"$n","uri":"spotify:track:${n.toString * 22}","explicit":${n % 3 == 0},"artists":[]}"""
    val fake = Fake(Response(200, s"""{"tracks":{"items":[${items.mkString(",")}]}}"""))
    assertEquals(fake.spotify.tracks("a").map(_.title), List("1", "2", "4", "5", "7", "8"))

  test("logs in again only when the token runs out"):
    val fake = Fake()
    fake.spotify.tracks("a")
    fake.time = 3500 * 1000L
    fake.spotify.tracks("b")
    assertEquals(fake.logins, 1)
    fake.time = 3550 * 1000L
    fake.spotify.tracks("c")
    assertEquals(fake.logins, 2)

  test("a rejected token is dropped"):
    val fake = Fake(Response(401, ""))
    val e = intercept[PlayerError](fake.spotify.tracks("a"))
    assertEquals(e.getMessage, "Spotify search failed (401)")
    intercept[PlayerError](fake.spotify.tracks("a"))
    assertEquals(fake.logins, 2)

  test("no results, and too many searches"):
    assertEquals(Fake(Response(200, """{"tracks":{"items":[]}}""")).spotify.tracks("a"), Nil)
    val e = intercept[PlayerError](Fake(Response(429, "")).spotify.tracks("a"))
    assertEquals(e.getMessage, "Too many searches. Try again later")

  test("explains missing credentials"):
    val e = intercept[PlayerError](SpotifySearch("", "", _ => login).tracks("a"))
    assertEquals(e.getMessage, "Built without spotify.properties")
