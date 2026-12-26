package sbooxify.app

import android.app.{Activity, ActivityManager}
import android.media.{AudioDeviceInfo, AudioManager}
import android.os.SystemClock
import android.util.Log
import sbooxify.core.{NowPlaying, Player, PlayerError, SpotifyClosed, TrackId}

/** Plays on a drum kit, which the Spotify app on this tablet reaches over Bluetooth. */
class Drums(activity: Activity, spotify: Player) extends Player:
  private val Kit = "TD-17 AUDIO"
  private val SpotifyApp = "com.spotify.music"
  private val OpeningMillis = 25000L

  /** Give up waiting on Spotify's screen after this, and wait on ours. */
  private val ReturnMillis = 8000L

  def play(track: TrackId): Unit = started(spotify.play(track))
  def resume(): Unit = started(spotify.resume())

  /** Allowed without the kit, in case the tablet itself is playing. */
  def pause(): Unit = spotify.pause()

  def nowPlaying(): NowPlaying =
    requireKit()
    spotify.nowPlaying()

  /** Without the kit, the music would come out of the tablet. */
  private def requireKit(): Unit =
    val connected = activity
      .getSystemService(classOf[AudioManager])
      .getDevices(AudioManager.GET_DEVICES_OUTPUTS)
      .exists(d => d.getType == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP && d.getProductName.toString == Kit)
    if !connected then
      throw PlayerError(s"The drums aren't connected. Turn the kit on, then tap $Kit in the Bluetooth settings")

  private def started(action: => Unit): Unit =
    requireKit()
    try action
    catch case _: SpotifyClosed => openSpotify(action)

  /** Spotify has to be running, and only starts by coming to the front. */
  private def openSpotify(action: => Unit): Unit =
    val intent = activity.getPackageManager.getLaunchIntentForPackage(SpotifyApp)
    if intent == null then throw PlayerError("Spotify is frozen, or not installed on this tablet")
    Log.i("sbooxify", "Opening Spotify")
    val began = SystemClock.elapsedRealtime
    def elapsed = SystemClock.elapsedRealtime - began
    activity.startActivity(intent)
    var returned = false
    def comeBack(): Unit =
      if !returned then
        returned = true
        // An intent could open a second copy of us when we are the home screen
        activity.getSystemService(classOf[ActivityManager]).moveTaskToFront(activity.getTaskId, 0)
    var done = false
    try
      while !done do
        Thread.sleep(700)
        try
          // It may have taken a while, and the kit may have gone
          requireKit()
          action
          done = true
        catch
          case e: SpotifyClosed => if elapsed > OpeningMillis then throw e
        if elapsed > ReturnMillis then comeBack()
    finally comeBack()
