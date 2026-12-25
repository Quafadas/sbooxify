package sbooxify.core

import scala.collection.mutable.ListBuffer

class LyricsSuite extends munit.FunSuite:

  test("reads timed lines, in order"):
    val lrc = "[ar:Someone]\n[00:12.50] second\n[00:01.03]first\n[01:00.00][02:00.5]chorus\n[00:20.00]"
    assertEquals(
      Lyrics.parse(lrc).get.lines,
      Vector(
        Line(1030, "first"),
        Line(12500, "second"),
        Line(20000, ""),
        Line(60000, "chorus"),
        Line(120500, "chorus")
      )
    )
    assertEquals(Lyrics.parse("just words\nno times"), None)
    assertEquals(Lyrics.parse(""), None)

  test("finds the line being sung"):
    val lyrics = Lyrics(Vector(Line(1000, "a"), Line(2000, "b")))
    assertEquals(List(0L, 1000L, 1999L, 2000L, 99999L).map(lyrics.indexAt), List(-1, 0, 0, 1, 1))

  test("pages overlap by a line, and stop at the end"):
    val lyrics = Lyrics(Vector.tabulate(8)(n => Line(n, s"$n")))
    assertEquals(lyrics.page(-1), 0 until 6)
    assertEquals(lyrics.page(4), 0 until 6)
    assertEquals(lyrics.page(5), 5 until 8)

  test("the clock narrows whole seconds down"):
    // A song that started at 10 000, read at moments that round differently
    val start = 10000L
    val clock = List(13900L, 15200L, 16500L, 17050L).foldLeft(PlayClock.from(Position(3000, 1000), 13900)): (c, now) =>
      c.heard(Position((now - start) / 1000 * 1000, 1000), now)
    assert(math.abs(clock.positionAt(20000) - 10000) <= 80, clock.toString)

  test("the clock starts again after a skip"):
    val clock = PlayClock.from(Position(3000, 1000), 13000).heard(Position(60000, 1000), 14000)
    assertEquals(clock, PlayClock.from(Position(60000, 1000), 14000))

  private def song(duration: Double, lyrics: String) =
    s"""{"duration":$duration,"syncedLyrics":$lyrics}"""

  test("falls back to the same song under another name, if the length matches"):
    val asked = ListBuffer.empty[String]
    val send: Send = request =>
      asked += request.url
      if request.url.contains("/get?") then Response(404, "")
      else
        val songs = List(
          song(300, "\"[00:01.00]wrong length\""),
          song(160, "null"),
          song(161, "\"[00:01.00]right\"")
        )
        Response(200, songs.mkString("[", ",", "]"))
    val found = LyricsSearch(send).find("Song & Dance - Remastered 2009", "Someone", 160)
    assertEquals(found.map(_.lines), Some(Vector(Line(1000, "right"))))
    assert(asked.last.endsWith("track_name=Song+%26+Dance&artist_name=Someone"), asked.last)

  test("no lyrics"):
    val none: Send = r => if r.url.contains("/get?") then Response(404, "") else Response(200, "[]")
    assertEquals(LyricsSearch(none).find("a", "b", 100), None)
