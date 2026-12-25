package sbooxify.core

import java.net.{InetAddress, ServerSocket, SocketTimeoutException, URI, URLDecoder, URLEncoder}
import java.nio.charset.StandardCharsets.{US_ASCII, UTF_8}
import java.security.{MessageDigest, SecureRandom}
import java.util.Base64
import scala.util.Using

/** Raised when only the user can help, by logging in. */
class LoginNeeded extends PlayerError("Not logged in to Spotify. Tap Drums to log in")

/** Somewhere to keep the login between runs. */
trait Keep:
  def read(): Option[String]
  def write(value: Option[String]): Unit

/** Lets the user allow control of their Spotify. Searching doesn't need this.
  *
  * Uses the PKCE flow, which proves that whoever began a login also finishes it.
  */
class SpotifyLogin(
    clientId: String,
    refreshToken: Keep,
    send: Send = Http.send,
    now: () => Long = () => System.currentTimeMillis
):
  import SpotifyLogin.*

  private case class Access(token: String, expires: Long)
  private var access: Option[Access] = None

  def isLoggedIn: Boolean = refreshToken.read().nonEmpty

  /** Something to send with each request. Renewed when it runs out. */
  def token(): String = synchronized:
    access.filter(_.expires > now()).map(_.token).getOrElse:
      val refresh = refreshToken.read().getOrElse(throw LoginNeeded())
      request("grant_type" -> "refresh_token", "refresh_token" -> refresh)

  /** Call when Spotify rejects a token that should have worked. */
  def reject(): Unit = synchronized { access = None }

  def finish(attempt: Attempt, code: String): Unit = synchronized:
    request(
      "grant_type" -> "authorization_code",
      "code" -> code,
      "redirect_uri" -> Redirect,
      "code_verifier" -> attempt.verifier
    )

  /** The page where the user allows access. */
  def page(attempt: Attempt): String =
    val challenge = base64(MessageDigest.getInstance("SHA-256").digest(attempt.verifier.getBytes(US_ASCII)))
    "https://accounts.spotify.com/authorize?" + form(
      "client_id" -> clientId,
      "response_type" -> "code",
      "redirect_uri" -> Redirect,
      "state" -> attempt.state,
      "scope" -> "user-read-playback-state user-modify-playback-state",
      "code_challenge_method" -> "S256",
      "code_challenge" -> challenge
    )

  private def request(fields: (String, String)*): String =
    val response = send(
      Request(
        "https://accounts.spotify.com/api/token",
        Map("Content-Type" -> "application/x-www-form-urlencoded"),
        Some(form((fields :+ ("client_id" -> clientId))*))
      )
    )
    response.status match
      case 200 =>
        val reply = ujson.read(response.body)
        // Spotify may replace the refresh token, and then the old one stops working
        reply.obj.get("refresh_token").foreach(t => refreshToken.write(Some(t.str)))
        val token = reply("access_token").str
        // Renew a minute early, so it can't run out mid-request
        access = Some(Access(token, now() + (reply("expires_in").num.toLong - 60) * 1000))
        token
      case 400 | 401 =>
        refreshToken.write(None)
        throw LoginNeeded()
      case n => throw PlayerError(s"Spotify login failed ($n)", mayPass = n >= 500)

object SpotifyLogin:
  /** Must be listed for the app on Spotify's developer site. */
  val Redirect = "http://127.0.0.1:8888/callback"

  case class Attempt(state: String, verifier: String)

  def begin(): Attempt = Attempt(random(16), random(64))

  private def random(bytes: Int): String =
    val b = new Array[Byte](bytes)
    SecureRandom().nextBytes(b)
    base64(b)

  private def base64(bytes: Array[Byte]) = Base64.getUrlEncoder.withoutPadding.encodeToString(bytes)

  private def form(fields: (String, String)*): String =
    fields.map((k, v) => s"$k=${URLEncoder.encode(v, "UTF-8")}").mkString("&")

  /** What Spotify sent the browser back with: a code, or why not. None if this
    * request has nothing to do with the attempt.
    */
  private[core] def answer(requestLine: String, attempt: Attempt): Option[Either[String, String]] =
    requestLine.split(' ') match
      case Array("GET", target, _) if target.startsWith("/callback?") =>
        val query = target
          .stripPrefix("/callback?")
          .split('&')
          .map(_.split("=", 2))
          .collect { case Array(k, v) => k -> URLDecoder.decode(v, "UTF-8") }
          .toMap
        Option.when(query.get("state").contains(attempt.state)):
          query.get("code").toRight(query.getOrElse("error", "no reason given"))
      case _ => None

  /** Opens the door that the browser is sent back to. Close it to give up. */
  def listen(): ServerSocket =
    ServerSocket(URI(Redirect).getPort, 5, InetAddress.getByName("127.0.0.1"))

  /** Waits for the browser to come back, and returns the code it brings. */
  def await(door: ServerSocket, attempt: Attempt, millis: Int): String =
    door.setSoTimeout(millis)
    try
      Iterator
        .continually(answerOne(door, attempt))
        .collectFirst { case Some(result) => result }
        .get
        .fold(why => throw PlayerError(s"Spotify login refused: $why"), identity)
    catch case _: SocketTimeoutException => throw PlayerError("Spotify login took too long")

  private def answerOne(door: ServerSocket, attempt: Attempt): Option[Either[String, String]] =
    val caller = door.accept()
    try
      caller.setSoTimeout(2000)
      val line = Using.resource(scala.io.Source.fromInputStream(caller.getInputStream, "UTF-8")): in =>
        val result = answer(in.getLines().nextOption.getOrElse(""), attempt)
        val text = result match
          case Some(Right(_)) => "Logged in. Go back to Sbooxify."
          case Some(Left(_))  => "Not logged in. Go back to Sbooxify."
          case None           => "Nothing here."
        val body = s"<!doctype html><meta name=viewport content='width=device-width'><h1>$text</h1>".getBytes(UTF_8)
        val head = s"HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\n" +
          s"Content-Length: ${body.length}\r\nConnection: close\r\n\r\n"
        caller.getOutputStream.write(head.getBytes(US_ASCII) ++ body)
        caller.getOutputStream.flush()
        result
      line
    catch
      // Browsers open spare connections and say nothing on them
      case _: java.io.IOException => None
    finally caller.close()
