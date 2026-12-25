package sbooxify.app

import android.app.Activity
import android.graphics.Color
import android.os.{Bundle, Handler, Looper, SystemClock}
import android.text.{Editable, TextWatcher}
import android.util.Log
import android.view.inputmethod.{EditorInfo, InputMethodManager}
import android.widget.{LinearLayout, TextView}
import java.util.concurrent.Executors
import sbooxify.core.{NowPlaying, PlayerError, Sonos, SpotifySearch, Track, Transport}
import scala.util.{Failure, Success, Try}

class MainActivity extends Activity:
  private val Tag = "sbooxify"
  private val Room = "Living Room"
  private val PollMillis = 2000L

  /** How long to keep trying while Wi-Fi comes back after sleep. */
  private val PatienceMillis = 60000L
  private val RetryMillis = 1000L

  /** How long the pen must rest before searching. */
  private val SearchDelayMillis = 2000L

  private val ui = Handler(Looper.getMainLooper)

  /** One thread, so that requests happen in the order asked for. */
  private val network = Executors.newSingleThreadExecutor()

  /** Only touched from the network thread. */
  private var speaker: Option[Sonos] = None
  private val spotify = SpotifySearch(BuildConfig.SPOTIFY_CLIENT_ID, BuildConfig.SPOTIFY_CLIENT_SECRET)

  private lazy val eink = Eink(this)
  private lazy val song = eink.input("Write a song name")
  private lazy val playPause = eink.button(R.drawable.ic_play, "Play")(switchPlaying())
  private var playing = false
  private lazy val results = eink.column()
  private lazy val message = eink.text(24)
  private lazy val status = eink.text(24)
  private var visible = false
  private var searched = ""

  override def onCreate(saved: Bundle): Unit =
    super.onCreate(saved)
    val column = eink.column()
    column.setBackgroundColor(Color.WHITE)
    column.setPadding(48, 48, 48, 48)

    song.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI)
    song.setOnEditorActionListener: (_, _, _) =>
      search()
      true
    song.addTextChangedListener(searchAfterWriting)
    column.addView(song, eink.wide)

    val buttons = LinearLayout(this)
    buttons.addView(eink.button(R.drawable.ic_write, "Write")(startWriting()), eink.share(last = false))
    buttons.addView(eink.button(R.drawable.ic_search, "Search")(search()), eink.share(last = false))
    buttons.addView(playPause, eink.share(last = true))
    column.addView(buttons, eink.wide)

    List(results, message, status).foreach(column.addView(_, eink.wide))
    setContentView(column)
    song.requestFocus()

  override def onResume(): Unit =
    super.onResume()
    visible = true
    poll()
    // Going to sleep drops a search that was under way
    if written.nonEmpty && results.getChildCount == 0 then find(written)

  /** Android doesn't bring the keyboard back after the lock screen. */
  override def onWindowFocusChanged(focused: Boolean): Unit =
    super.onWindowFocusChanged(focused)
    if focused && written.isEmpty then ui.post(() => keyboard.showSoftInput(song, 0))

  override def onPause(): Unit =
    visible = false
    ui.removeCallbacksAndMessages(null)
    super.onPause()

  override def onDestroy(): Unit =
    network.shutdown()
    super.onDestroy()

  private lazy val keyboard = getSystemService(classOf[InputMethodManager])

  private def hideKeyboard(): Unit =
    keyboard.hideSoftInputFromWindow(song.getWindowToken, 0)

  private def written = song.getText.toString.trim

  /** Clears the last song and brings the keyboard back. */
  private def startWriting(): Unit =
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
      patiently(text == searched)(background(spotify.tracks(text))): result =>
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
      val choice = eink.choice(R.drawable.ic_play, track.title, track.artists.mkString(", ")):
        command(s"Starting ${track.title}...")(_.play(track.id))
      results.addView(choice, eink.wide)
    Log.i(Tag, s"offered: ${tracks.map(_.title).mkString(" | ")}")

  private def switchPlaying(): Unit =
    if playing then command("Pausing...")(_.pause())
    else command("Playing...")(_.resume())

  /** Only redraws on a change, to spare the e-ink screen. */
  private def offerPause(nowPlaying: Boolean): Unit =
    if nowPlaying != playing then
      playing = nowPlaying
      if playing then eink.relabel(playPause, R.drawable.ic_pause, "Pause")
      else eink.relabel(playPause, R.drawable.ic_play, "Play")

  /** A newer command replaces one still waiting for Wi-Fi. */
  private var latest = 0

  private def command(progress: String)(action: Sonos => Unit): Unit =
    latest += 1
    val mine = latest
    show(message, progress)
    patiently(mine == latest)(ask(action)):
      case Success(_) =>
        show(message, "")
        poll()
      case Failure(e) => show(message, PlayerError.explain(e))

  /** Retries problems that may pass, for as long as the result is still wanted. */
  private def patiently[A](wanted: => Boolean)(attempt: (Try[A] => Unit) => Unit)(
      done: Try[A] => Unit
  ): Unit =
    val deadline = SystemClock.elapsedRealtime + PatienceMillis
    def go(): Unit = attempt: result =>
      if wanted then
        result match
          case Failure(e) if PlayerError.mayPass(e) && SystemClock.elapsedRealtime < deadline =>
            show(message, "Waiting for Wi-Fi...")
            ui.postDelayed(() => if wanted then go(), RetryMillis)
          case _ => done(result)
    go()

  private val pollAgain: Runnable = () => poll()

  private def poll(): Unit =
    ask(_.nowPlaying()): result =>
      result.foreach: now =>
        offerPause(now.transport == Transport.Playing || now.transport == Transport.Changing)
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
