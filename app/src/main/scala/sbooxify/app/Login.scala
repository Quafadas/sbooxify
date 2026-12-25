package sbooxify.app

import android.app.Activity
import android.content.{Context, Intent}
import android.net.Uri
import java.net.ServerSocket
import sbooxify.core.{Keep, SpotifyLogin}
import scala.util.Try

/** Private to this app, and left out of backups. */
class Saved(context: Context, key: String) extends Keep:
  private val store = context.getSharedPreferences("sbooxify", Context.MODE_PRIVATE)
  def read(): Option[String] = Option(store.getString(key, null))
  def write(value: Option[String]): Unit =
    // Saved before going on, since losing a new refresh token loses the login
    store.edit.putString(key, value.orNull).commit()

/** Sends the user to Spotify's page in the browser, and waits for the answer. */
class Login(activity: Activity, spotify: SpotifyLogin):
  private val WaitMillis = 20 * 60 * 1000
  private var door: Option[ServerSocket] = None

  /** @param done called on another thread, unless a newer login takes over */
  def start(done: Try[Unit] => Unit): Unit =
    cancel()
    val attempt = SpotifyLogin.begin()
    val opened = Try(SpotifyLogin.listen())
    door = opened.toOption
    val waiting = Thread: () =>
      val result = opened.flatMap: d =>
        Try(spotify.finish(attempt, SpotifyLogin.await(d, attempt, WaitMillis)))
      val current = opened.toOption.forall(!_.isClosed)
      opened.foreach(_.close())
      if current then done(result)
    waiting.start()
    if door.nonEmpty then
      activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(spotify.page(attempt))))

  def cancel(): Unit =
    door.foreach(_.close())
    door = None
