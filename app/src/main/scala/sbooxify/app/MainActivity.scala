package sbooxify.app

import android.app.Activity
import android.os.{Bundle, Handler, Looper}
import android.util.Log
import android.widget.{Button, EditText, LinearLayout, TextView}
import java.util.concurrent.Executors
import sbooxify.core.{NowPlaying, Sonos, TrackId, Transport}
import scala.util.{Failure, Success, Try}

class MainActivity extends Activity:
  private val Tag = "sbooxify"
  private val Room = "Living Room"
  private val PollMillis = 2000L

  private val ui = Handler(Looper.getMainLooper)

  /** One thread, so that requests to the Sonos happen in the order asked for. */
  private val network = Executors.newSingleThreadExecutor()

  /** Only touched from the network thread. */
  private var speaker: Option[Sonos] = None

  private lazy val song = EditText(this)
  private lazy val message = TextView(this)
  private lazy val status = TextView(this)
  private var visible = false

  override def onCreate(saved: Bundle): Unit =
    super.onCreate(saved)
    val column = LinearLayout(this)
    column.setOrientation(LinearLayout.VERTICAL)
    column.setPadding(48, 48, 48, 48)

    song.setHint("Spotify track link")
    song.setSingleLine(true)
    song.setText("https://open.spotify.com/track/1tdltVUBkiBCW1C3yB4zyD")
    song.setTextSize(20)
    column.addView(song)
    column.addView(button("Play")(play()))
    column.addView(button("Pause")(command("Pausing...")(_.pause())))
    List(message, status).foreach: view =>
      view.setTextSize(24)
      view.setPadding(0, 32, 0, 0)
      column.addView(view)
    setContentView(column)

  override def onResume(): Unit =
    super.onResume()
    visible = true
    poll()

  override def onPause(): Unit =
    visible = false
    ui.removeCallbacksAndMessages(null)
    super.onPause()

  override def onDestroy(): Unit =
    network.shutdown()
    super.onDestroy()

  private def button(label: String)(onTap: => Unit): Button =
    val b = Button(this)
    b.setText(label)
    b.setTextSize(28)
    b.setOnClickListener(_ => onTap)
    b

  private def play(): Unit = TrackId.parse(song.getText.toString) match
    case Some(track) => command("Starting...")(_.play(track))
    case None        => show(message, "That isn't a Spotify track link")

  private def command(progress: String)(action: Sonos => Unit): Unit =
    show(message, progress)
    ask(action):
      case Success(_) => show(message, "")
      case Failure(e) => show(message, Sonos.explain(e))

  private val pollAgain: Runnable = () => poll()

  private def poll(): Unit =
    ask(_.nowPlaying()): result =>
      show(
        status,
        result match
          case Success(now) => describe(now)
          case Failure(e)   => Sonos.explain(e)
      )
      ui.removeCallbacks(pollAgain)
      if visible then ui.postDelayed(pollAgain, PollMillis)

  /** Runs on the network thread, then hands the result to the screen. A failure
    * forgets the speaker, in case its address or group has changed.
    */
  private def ask[A](action: Sonos => A)(done: Try[A] => Unit): Unit =
    network.execute: () =>
      val result = Try:
        val s = speaker.getOrElse(Sonos.find(Room))
        speaker = Some(s)
        action(s)
      result.failed.foreach: e =>
        Log.w(Tag, "Sonos request failed", e)
        speaker = None
      ui.post(() => done(result))

  private def describe(now: NowPlaying): String =
    val state = now.transport match
      case Transport.Playing  => "Playing"
      case Transport.Paused   => "Paused"
      case Transport.Stopped  => "Stopped"
      case Transport.Changing => "Loading"
    (s"$Room: $state" :: now.title.toList ++ now.artist).mkString("\n")

  /** Only redraws on a change, to spare the e-ink screen. */
  private def show(view: TextView, text: String): Unit =
    if view.getText.toString != text then
      view.setText(text)
      Log.i(Tag, s"shown: ${text.replace("\n", " | ")}")
