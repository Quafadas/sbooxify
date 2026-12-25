package sbooxify.app

import android.app.SearchManager
import android.content.{ComponentName, Context, Intent}
import android.content.pm.PackageManager
import android.media.MediaMetadata
import android.media.session.{MediaController, MediaSessionManager, PlaybackState}
import android.provider.MediaStore
import sbooxify.core.{Session, Speaker, Spotify}

import scala.jdk.CollectionConverters.*

class SpotifyControl(context: Context):
  private val Package = "com.spotify.music"
  private val listener = ComponentName(context, classOf[MediaAccess])
  private val sessions = context.getSystemService(classOf[MediaSessionManager])

  def hasAccess: Boolean =
    try
      sessions.getActiveSessions(listener)
      true
    catch case _: SecurityException => false

  /** Needs [[hasAccess]]. */
  private def controller: Option[MediaController] =
    sessions.getActiveSessions(listener).asScala.find(_.getPackageName == Package)

  def state: Spotify =
    try
      if !context.getPackageManager.getApplicationInfo(Package, 0).enabled then Spotify.Frozen
      else controller.fold(Spotify.NoSession)(c => Spotify.Running(read(c)))
    catch case _: PackageManager.NameNotFoundException => Spotify.NotInstalled

  private def read(c: MediaController): Session =
    val remote =
      c.getPlaybackInfo.getPlaybackType == MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE
    def text(key: String) =
      Option(c.getMetadata).flatMap(m => Option(m.getString(key))).filter(_.nonEmpty)
    Session(
      speaker = if remote then Speaker.Remote else Speaker.Tablet,
      playing = Option(c.getPlaybackState).exists(_.getState == PlaybackState.STATE_PLAYING),
      title = text(MediaMetadata.METADATA_KEY_TITLE),
      artist = text(MediaMetadata.METADATA_KEY_ARTIST)
    )

  /** Brings Spotify to the front. Its media session obeys play and pause from us
    * but silently ignores playFromSearch, playFromUri and playFromMediaId.
    */
  def play(query: String): Unit =
    context.startActivity(
      Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
        .setPackage(Package)
        .putExtra(SearchManager.QUERY, query)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )

  def pause(): Unit =
    controller.foreach(_.getTransportControls.pause())

  /** Opens Spotify without asking it to play anything. */
  def wake(): Unit =
    Option(context.getPackageManager.getLaunchIntentForPackage(Package))
      .foreach(i => context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)))
