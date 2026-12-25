package sbooxify.app

import android.app.Activity
import android.os.{Bundle, Handler, Looper}
import android.text.{Editable, TextWatcher}
import android.util.Log
import android.view.ViewGroup.LayoutParams
import android.view.inputmethod.{EditorInfo, InputMethodManager}
import android.widget.{Button, EditText, LinearLayout, TextView}
import java.util.concurrent.Executors
import sbooxify.core.{NowPlaying, PlayerError, Sonos, SpotifySearch, Track, Transport}
import scala.util.{Failure, Success, Try}

class MainActivity extends Activity:
  private val Tag = "sbooxify"
  private val Room = "Living Room"
  private val PollMillis = 2000L

  /** How long the pen must rest before searching. */
  private val SearchDelayMillis = 2000L

  private val ui = Handler(Looper.getMainLooper)

  /** One thread, so that requests happen in the order asked for. */
  private val network = Executors.newSingleThreadExecutor()

  /** Only touched from the network thread. */
  private var speaker: Option[Sonos] = None
  private val spotify = SpotifySearch(BuildConfig.SPOTIFY_CLIENT_ID, BuildConfig.SPOTIFY_CLIENT_SECRET)

  private lazy val song = EditText(this)
  private lazy val results = LinearLayout(this)
  private lazy val message = TextView(this)
  private lazy val status = TextView(this)
  private var visible = false
  private var searched = ""

  override def onCreate(saved: Bundle): Unit =
    super.onCreate(saved)
    val column = LinearLayout(this)
    column.setOrientation(LinearLayout.VERTICAL)
    column.setPadding(48, 48, 48, 48)

    song.setHint("Song name")
    song.setSingleLine(true)
    song.setTextSize(28)
    song.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI)
    song.setOnEditorActionListener: (_, _, _) =>
      search()
      true
    song.addTextChangedListener(searchAfterWriting)
    column.addView(song)
    val buttons = LinearLayout(this)
    List(
      button("New song")(newSong()),
      button("Search")(search()),
      button("Pause")(command("Pausing...")(_.pause()))
    ).foreach(buttons.addView(_, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1)))
    column.addView(buttons)
    results.setOrientation(LinearLayout.VERTICAL)
    column.addView(results)
    List(message, status).foreach: view =>
      view.setTextSize(24)
      view.setPadding(0, 32, 0, 0)
      column.addView(view)
    setContentView(column)
    song.requestFocus()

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

  private lazy val keyboard = getSystemService(classOf[InputMethodManager])

  private def hideKeyboard(): Unit =
    keyboard.hideSoftInputFromWindow(song.getWindowToken, 0)

  private def written = song.getText.toString.trim

  private def newSong(): Unit =
    song.setText("")
    results.removeAllViews()
    show(message, "")
    song.requestFocus()
    keyboard.showSoftInput(song, 0)

  private val penRested: Runnable = () => if written != searched then find(written)

  private object searchAfterWriting extends TextWatcher:
    def beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int): Unit = ()
    def onTextChanged(s: CharSequence, start: Int, before: Int, count: Int): Unit = ()
    def afterTextChanged(s: Editable): Unit =
      ui.removeCallbacks(penRested)
      ui.postDelayed(penRested, SearchDelayMillis)

  private def search(): Unit =
    ui.removeCallbacks(penRested)
    find(written)

  private def find(text: String): Unit =
    searched = text
    if text.nonEmpty then
      show(message, "Searching...")
      background(spotify.tracks(text)): result =>
        // The text may have moved on while Spotify was answering
        if text == searched && written.nonEmpty then
          result match
            case Success(Nil) =>
              results.removeAllViews()
              show(message, s"Nothing found for: $text")
            case Success(tracks) => offer(tracks)
            case Failure(e) =>
              searched = ""
              show(message, PlayerError.explain(e))

  private def offer(tracks: List[Track]): Unit =
    // In pen mode the keyboard covers the results and swallows taps
    hideKeyboard()
    show(message, "")
    results.removeAllViews()
    tracks.foreach: track =>
      val label = s"${track.title}\n${track.artists.mkString(", ")}"
      results.addView(button(label)(command(s"Starting ${track.title}...")(_.play(track.id))))
    Log.i(Tag, s"offered: ${tracks.map(_.title).mkString(" | ")}")

  private def command(progress: String)(action: Sonos => Unit): Unit =
    show(message, progress)
    ask(action):
      case Success(_) => show(message, "")
      case Failure(e) => show(message, PlayerError.explain(e))

  private val pollAgain: Runnable = () => poll()

  private def poll(): Unit =
    ask(_.nowPlaying()): result =>
      show(
        status,
        result match
          case Success(now) => describe(now)
          case Failure(e)   => PlayerError.explain(e)
      )
      ui.removeCallbacks(pollAgain)
      if visible then ui.postDelayed(pollAgain, PollMillis)

  /** A failure forgets the speaker, in case its address or group has changed. */
  private def ask[A](action: Sonos => A)(done: Try[A] => Unit): Unit =
    background {
      val s = speaker.getOrElse(Sonos.find(Room))
      speaker = None
      val result = action(s)
      speaker = Some(s)
      result
    }(done)

  /** Runs on the network thread, then hands the result to the screen. */
  private def background[A](work: => A)(done: Try[A] => Unit): Unit =
    network.execute: () =>
      val result = Try(work)
      result.failed.foreach(e => Log.w(Tag, "Request failed", e))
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
