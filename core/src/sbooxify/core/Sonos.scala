package sbooxify.core

import java.net.{DatagramPacket, DatagramSocket, InetAddress, SocketTimeoutException, URI}
import java.nio.charset.StandardCharsets.UTF_8

import Xml.{children, elements, text}

enum Transport:
  case Playing, Paused, Stopped, Changing

/** @param position in whole seconds, which is all a Sonos reports */
case class NowPlaying(
    transport: Transport,
    title: Option[String],
    artist: Option[String],
    position: Option[Int] = None,
    duration: Option[Int] = None
)

/** Controls one Sonos room over the home network.
  *
  * Not an official interface, but the one Sonos speakers have long offered.
  * Every call blocks, and throws [[PlayerError]] or `IOException`.
  *
  * @param host the address of the speaker leading the room's group
  */
class Sonos(val host: String, send: Send = Http.send):
  import Sonos.*

  /** Streams a track through the Spotify account linked in the Sonos app.
    * Replaces what is playing, but leaves the queue alone.
    */
  def play(track: TrackId): Unit =
    val service = spotifyService
    avTransport(
      "SetAVTransportURI",
      "CurrentURI" -> trackUri(track, service),
      "CurrentURIMetaData" -> trackMetadata(track, service)
    )
    resume()

  def pause(): Unit = avTransport("Pause")

  /** Carries on with whatever is loaded. */
  def resume(): Unit = avTransport("Play", "Speed" -> "1")

  def nowPlaying(): NowPlaying =
    val transport = avTransport("GetTransportInfo").text("CurrentTransportState") match
      case Some("PLAYING")         => Transport.Playing
      case Some("PAUSED_PLAYBACK") => Transport.Paused
      case Some("TRANSITIONING")   => Transport.Changing
      case _                       => Transport.Stopped
    val info = avTransport("GetPositionInfo")
    val track = info.text("TrackMetaData").filter(_.startsWith("<")).map(Xml.parse)
    NowPlaying(
      transport,
      track.flatMap(_.text("dc:title")),
      track.flatMap(_.text("dc:creator")),
      info.text("RelTime").flatMap(seconds),
      info.text("TrackDuration").flatMap(seconds)
    )

  /** Any speaker knows them all. Commands must go to the leader of a group. */
  private def inRoom(room: String): Sonos =
    val state = call("/ZoneGroupTopology/Control", "ZoneGroupTopology", "GetZoneGroupState")
      .text("ZoneGroupState")
      .getOrElse(throw PlayerError("The Sonos did not list its rooms"))
    leaderOf(room, state) match
      case Some(leader) => Sonos(leader, send)
      case None         => throw PlayerError(s"No Sonos room called $room")

  /** Spotify's number among the Sonos's music services. */
  private lazy val spotifyService: Int =
    call("/MusicServices/Control", "MusicServices", "ListAvailableServices")
      .text("AvailableServiceDescriptorList")
      .toList
      .flatMap(Xml.parse(_).elements("Service"))
      .find(_.getAttribute("Name") == "Spotify")
      .flatMap(_.getAttribute("Id").toIntOption)
      .getOrElse(throw PlayerError("The Sonos does not offer Spotify"))

  private def avTransport(action: String, args: (String, String)*) =
    call(
      "/MediaRenderer/AVTransport/Control",
      "AVTransport",
      action,
      (("InstanceID" -> "0") +: args)*
    )

  private def call(path: String, service: String, action: String, args: (String, String)*) =
    val urn = s"urn:schemas-upnp-org:service:$service:1"
    val fields = args.map((k, v) => s"<$k>${Xml.escape(v)}</$k>").mkString
    val response = send(Request(
      s"http://$host:$Port$path",
      Map("Content-Type" -> "text/xml; charset=\"utf-8\"", "SOAPACTION" -> s"\"$urn#$action\""),
      Some(s"""<?xml version="1.0"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" """ +
        s"""s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body>""" +
        s"""<u:$action xmlns:u="$urn">$fields</u:$action></s:Body></s:Envelope>""")
    ))
    if response.status == 200 then Xml.parse(response.body)
    else
      val code = "<errorCode>(\\d+)</errorCode>".r.findFirstMatchIn(response.body).map(_.group(1))
      throw PlayerError(s"Sonos refused $action (${code.getOrElse(s"HTTP ${response.status}")})")

object Sonos:
  private val Port = 1400

  /** Finds a room by the name it has in the Sonos app. */
  def find(room: String, send: Send = Http.send): Sonos =
    val speaker = discover().getOrElse(throw PlayerError("No Sonos found on this network", mayPass = true))
    Sonos(speaker, send).inRoom(room)

  private[core] def leaderOf(room: String, zoneGroupState: String): Option[String] =
    val hosts =
      for
        group <- Xml.parse(zoneGroupState).elements("ZoneGroup")
        members = group.children("ZoneGroupMember")
        if members.exists(_.getAttribute("ZoneName").equalsIgnoreCase(room))
        leader <- members.find(_.getAttribute("UUID") == group.getAttribute("Coordinator"))
      yield URI(leader.getAttribute("Location")).getHost
    hosts.headOption

  /** The address of whichever Sonos answers first. */
  private def discover(): Option[String] =
    val request = List(
      "M-SEARCH * HTTP/1.1",
      "HOST: 239.255.255.250:1900",
      "MAN: \"ssdp:discover\"",
      "MX: 1",
      "ST: urn:schemas-upnp-org:device:ZonePlayer:1",
      "",
      ""
    ).mkString("\r\n").getBytes(UTF_8)
    val socket = DatagramSocket()
    try
      socket.setSoTimeout(1500)
      // These packets are easily lost, so ask more than once
      Iterator
        .continually(ask(socket, request))
        .take(3)
        .collectFirst { case Some(host) => host }
    finally socket.close()

  private def ask(socket: DatagramSocket, request: Array[Byte]): Option[String] =
    socket.send(
      DatagramPacket(request, request.length, InetAddress.getByName("239.255.255.250"), 1900)
    )
    val reply = DatagramPacket(new Array[Byte](2048), 2048)
    try
      socket.receive(reply)
      Option.when(String(reply.getData, 0, reply.getLength, UTF_8).contains("Sonos"))(
        reply.getAddress.getHostAddress
      )
    catch case _: SocketTimeoutException => None

  /** From h:mm:ss. */
  private def seconds(time: String): Option[Int] =
    time.split(':').map(_.toIntOption) match
      case Array(Some(h), Some(m), Some(s)) => Some(h * 3600 + m * 60 + s)
      case _                                => None

  private def encoded(track: TrackId) = s"spotify%3atrack%3a${track.value}"

  // sn is the linked account: 1 is the first. flags is what Sonos itself uses.
  private[core] def trackUri(track: TrackId, service: Int): String =
    s"x-sonos-spotify:${encoded(track)}?sid=$service&flags=8224&sn=1"

  private[core] def trackMetadata(track: TrackId, service: Int): String =
    val account = service * 256 + 7
    """<DIDL-Lite xmlns:dc="http://purl.org/dc/elements/1.1/" """ +
      """xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/" """ +
      """xmlns:r="urn:schemas-rinconnetworks-com:metadata-1-0/" """ +
      """xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/">""" +
      s"""<item id="00032020${encoded(track)}" parentID="-1" restricted="true">""" +
      """<dc:title>Spotify</dc:title><upnp:class>object.item.audioItem.musicTrack</upnp:class>""" +
      """<desc id="cdudn" nameSpace="urn:schemas-rinconnetworks-com:metadata-1-0/">""" +
      s"""SA_RINCON${account}_X_#Svc$account-0-Token</desc></item></DIDL-Lite>"""
