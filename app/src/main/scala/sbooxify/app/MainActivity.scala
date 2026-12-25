package sbooxify.app

import android.app.Activity
import android.content.Intent
import android.os.{Bundle, Handler, Looper}
import android.provider.Settings
import android.util.Log
import android.widget.{Button, EditText, LinearLayout, TextView}
import sbooxify.core.{Action, Playback, Spotify}

class MainActivity extends Activity:
  private val Tag = "sbooxify"
  private val PollMillis = 1000L
  private val WakeTimeoutMillis = 15000L
  private val PlayTimeoutMillis = 8000L

  private val handler = Handler(Looper.getMainLooper)
  private lazy val spotify = SpotifyControl(this)
  private lazy val song = EditText(this)
  private lazy val message = TextView(this)
  private lazy val status = TextView(this)
  private var shown = ""
  private var busy = false

  override def onCreate(saved: Bundle): Unit =
    super.onCreate(saved)
    val column = LinearLayout(this)
    column.setOrientation(LinearLayout.VERTICAL)
    column.setPadding(48, 48, 48, 48)

    song.setHint("Song name")
    song.setSingleLine(true)
    song.setText("Yellow Submarine Beatles")
    song.setTextSize(28)
    column.addView(song)
    column.addView(button("Play")(play()))
    column.addView(button("Pause")(withAccess(spotify.pause())))
    List(message, status).foreach: view =>
      view.setTextSize(24)
      view.setPadding(0, 32, 0, 0)
      column.addView(view)
    setContentView(column)

  override def onResume(): Unit =
    super.onResume()
    handler.post(refresh)

  override def onPause(): Unit =
    handler.removeCallbacks(refresh)
    super.onPause()

  override def onDestroy(): Unit =
    handler.removeCallbacksAndMessages(null)
    super.onDestroy()

  private def button(label: String)(onTap: => Unit): Button =
    val b = Button(this)
    b.setText(label)
    b.setTextSize(28)
    b.setOnClickListener(_ => onTap)
    b

  /** Only redraws on a change, to spare the e-ink screen. */
  private val refresh: Runnable = () =>
    val now =
      if spotify.hasAccess then Playback.describe(spotify.state) else "No media access"
    if now != shown then
      shown = now
      status.setText(now)
      Log.i(Tag, s"state: ${now.replace("\n", " | ")}")
    handler.postDelayed(refresh, PollMillis)

  private def say(text: String): Unit =
    Log.i(Tag, s"message: $text")
    message.setText(text)

  private def withAccess(action: => Unit): Unit =
    if spotify.hasAccess then action
    else
      say("Allow Sbooxify to read notifications, then come back")
      startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))

  private def play(): Unit = withAccess:
    val query = song.getText.toString.trim
    if query.nonEmpty && !busy then attempt(query, alreadyWoken = false)

  private def attempt(query: String, alreadyWoken: Boolean): Unit =
    Playback.onPlay(spotify.state, alreadyWoken) match
      case Action.PlayNow =>
        say(s"Asked for: $query")
        busy = true
        spotify.play(query)
        waitUntil(PlayTimeoutMillis)(Playback.problemAfterPlay(spotify.state).isEmpty): _ =>
          Playback.problemAfterPlay(spotify.state).foreach(p => say(s"Can't play\n$p"))
      case Action.CannotPlay(detail) =>
        say(s"Can't play\n$detail")
      case Action.WakeSpotify =>
        say("Starting Spotify...")
        busy = true
        spotify.wake()
        waitUntil(WakeTimeoutMillis)(spotify.state.isInstanceOf[Spotify.Running]): _ =>
          attempt(query, alreadyWoken = true)

  /** Polls while Spotify is in front, then returns here and carries on. */
  private def waitUntil(remaining: Long)(done: => Boolean)(next: Unit => Unit): Unit =
    handler.postDelayed(
      () =>
        if done || remaining <= PollMillis then
          busy = false
          comeBack()
          next(())
        else waitUntil(remaining - PollMillis)(done)(next),
      PollMillis
    )

  private def comeBack(): Unit =
    startActivity(
      Intent(this, classOf[MainActivity]).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
    )
