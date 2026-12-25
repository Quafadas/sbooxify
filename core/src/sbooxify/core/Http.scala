package sbooxify.core

import java.io.InputStream
import java.net.{HttpURLConnection, URI}
import java.nio.charset.StandardCharsets.UTF_8

case class Response(status: Int, body: String)

/** A GET, or a POST if there is a body, unless it says otherwise. */
case class Request(
    url: String,
    headers: Map[String, String],
    body: Option[String] = None,
    method: Option[String] = None
)

/** A function type so that tests can stand in for the network. */
type Send = Request => Response

object Http:
  private val TimeoutMillis = 5000

  val send: Send = request =>
    val c = URI(request.url).toURL.openConnection.asInstanceOf[HttpURLConnection]
    try
      c.setConnectTimeout(TimeoutMillis)
      c.setReadTimeout(TimeoutMillis)
      request.headers.foreach((k, v) => c.setRequestProperty(k, v))
      request.body.foreach: body =>
        c.setRequestMethod(request.method.getOrElse("POST"))
        c.setDoOutput(true)
        val out = c.getOutputStream
        try out.write(body.getBytes(UTF_8))
        finally out.close()
      val status = c.getResponseCode
      Response(status, read(if status < 400 then c.getInputStream else c.getErrorStream))
    finally c.disconnect()

  private def read(in: InputStream | Null): String =
    if in == null then ""
    else
      // Not in.readAllBytes: Android only has it from API 33
      try scala.io.Source.fromInputStream(in, "UTF-8").mkString
      finally in.close()
