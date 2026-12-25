package sbooxify.core

import scala.collection.mutable.ListBuffer

class SonosSuite extends munit.FunSuite:

  private val song = TrackId.parse("spotify:track:1tdltVUBkiBCW1C3yB4zyD").get

  private def reply(fields: (String, String)*) =
    val body = fields.map((k, v) => s"<$k>${Xml.escape(v)}</$k>").mkString
    Response(200, s"<s:Envelope xmlns:s=\"x\"><s:Body>$body</s:Body></s:Envelope>")

  /** A Sonos that records what it is asked, and answers by action name. */
  private class Fake(answers: Map[String, Response]):
    val asked = ListBuffer.empty[(String, String, String)]
    val send: Send = request =>
      val action = request.headers("SOAPACTION").stripSuffix("\"").split('#').last
      asked += ((action, request.url, request.body.getOrElse("")))
      answers.getOrElse(action, reply())
    def actions = asked.map(_._1).toList

  private val services = "ListAvailableServices" -> reply(
    "AvailableServiceDescriptorList" ->
      """<Services><Service Id="2" Name="Deezer"/><Service Id="9" Name="Spotify"/></Services>"""
  )

  test("track links and URIs"):
    val id = "1tdltVUBkiBCW1C3yB4zyD"
    for text <- List(
        s"spotify:track:$id",
        s"https://open.spotify.com/track/$id",
        s" https://open.spotify.com/intl-de/track/$id?si=abc123 "
      )
    do assertEquals(TrackId.parse(text).map(_.value), Some(id))
    for text <- List("", "Yellow Submarine", s"spotify:album:$id", "spotify:track:short", s"spotify:track:${id}x")
    do assertEquals(TrackId.parse(text), None)

  test("plays a track without touching the queue"):
    val fake = Fake(Map(services))
    Sonos("speaker", fake.send).play(song)
    assertEquals(fake.actions, List("ListAvailableServices", "SetAVTransportURI", "Play"))
    val (_, url, body) = fake.asked(1)
    assertEquals(url, "http://speaker:1400/MediaRenderer/AVTransport/Control")
    val sent = Xml.parse(body)
    assertEquals(
      sent.getElementsByTagName("CurrentURI").item(0).getTextContent,
      "x-sonos-spotify:spotify%3atrack%3a1tdltVUBkiBCW1C3yB4zyD?sid=9&flags=8224&sn=1"
    )
    val metadata = Xml.parse(sent.getElementsByTagName("CurrentURIMetaData").item(0).getTextContent)
    assertEquals(
      metadata.getElementsByTagName("desc").item(0).getTextContent,
      "SA_RINCON2311_X_#Svc2311-0-Token"
    )

  test("resuming keeps the track that is loaded"):
    val fake = Fake(Map.empty)
    Sonos("speaker", fake.send).resume()
    assertEquals(fake.actions, List("Play"))

  test("says so when Spotify is missing, and plays nothing"):
    val fake = Fake(Map("ListAvailableServices" -> reply("AvailableServiceDescriptorList" -> "<Services/>")))
    val e = intercept[PlayerError](Sonos("speaker", fake.send).play(song))
    assertEquals(e.getMessage, "The Sonos does not offer Spotify")
    assertEquals(fake.actions, List("ListAvailableServices"))

  test("reads what is playing"):
    val fake = Fake(
      Map(
        "GetTransportInfo" -> reply("CurrentTransportState" -> "PLAYING"),
        "GetPositionInfo" -> reply(
          "RelTime" -> "0:01:03",
          "TrackDuration" -> "1:02:39",
          "TrackURI" -> "x-sonos-spotify:spotify%3atrack%3a1tdltVUBkiBCW1C3yB4zyD?sid=9&flags=8224&sn=1",
          "TrackMetaData" ->
            """<DIDL-Lite xmlns:dc="d"><item><dc:title>Rock &amp; Roll</dc:title><dc:creator>Someone</dc:creator></item></DIDL-Lite>"""
        )
      )
    )
    assertEquals(
      Sonos("speaker", fake.send).nowPlaying(),
      NowPlaying(Transport.Playing, Some("Rock & Roll"), Some("Someone"), Some(Position(63000, 1000)), Some(3759),
        TrackId.parse("spotify:track:1tdltVUBkiBCW1C3yB4zyD"))
    )

  test("copes with nothing loaded"):
    val fake = Fake(
      Map(
        "GetTransportInfo" -> reply("CurrentTransportState" -> "STOPPED"),
        "GetPositionInfo" -> reply("TrackMetaData" -> "NOT_IMPLEMENTED", "RelTime" -> "NOT_IMPLEMENTED")
      )
    )
    assertEquals(Sonos("speaker", fake.send).nowPlaying(), NowPlaying(Transport.Stopped, None, None))

  test("reports a refusal with the Sonos's error code"):
    val fake = Fake(Map("Pause" -> Response(500, "<UPnPError><errorCode>701</errorCode></UPnPError>")))
    val e = intercept[PlayerError](Sonos("speaker", fake.send).pause())
    assertEquals(e.getMessage, "Sonos refused Pause (701)")

  test("finds the leader of the room's group"):
    def member(id: String, host: String, room: String) =
      s"""<ZoneGroupMember UUID="$id" Location="http://$host:1400/xml/device_description.xml" ZoneName="$room"/>"""
    val state =
      s"""<ZoneGroupState><ZoneGroups>
         |<ZoneGroup Coordinator="A">${member("A", "10.0.0.1", "Kitchen")}</ZoneGroup>
         |<ZoneGroup Coordinator="C">${member("B", "10.0.0.2", "Living Room")}${member("C", "10.0.0.3", "Office")}</ZoneGroup>
         |</ZoneGroups></ZoneGroupState>""".stripMargin
    assertEquals(Sonos.leaderOf("living room", state), Some("10.0.0.3"))
    assertEquals(Sonos.leaderOf("Kitchen", state), Some("10.0.0.1"))
    assertEquals(Sonos.leaderOf("Garage", state), None)
