package sbooxify.app

import android.app.Activity
import android.content.{ActivityNotFoundException, Intent}
import android.graphics.Color
import android.os.{Bundle, Handler, Looper, SystemClock}
import android.provider.Settings
import android.text.{Editable, TextWatcher}
import android.util.Log
import android.view.{View, WindowManager}
import android.view.inputmethod.{EditorInfo, InputMethodManager}
import android.widget.{Button, LinearLayout, TextView}
import java.util.concurrent.Executors
import sbooxify.core.{
  LyricsSearch, NowPlaying, Player, PlayerError, Sonos, SpotifyLogin, SpotifyPlayer, SpotifySearch, Track, TrackId,
  Transport
}
import scala.util.{Failure, Success, Try}

/** Where songs play.
  *
  * @param leadMillis how early the words move on, as the screen is slow. Negative for the
  *   drums: Bluetooth lags, and Spotify says it is further on than it is
  */
enum Place(val label: String, val icon: Int, val leadMillis: Long):
  case LivingRoom extends Place("Living Room", R.drawable.ic_speaker, 400)
  case Drums extends Place("Drums", R.drawable.ic_headphones, -300)

class MainActivity extends Activity:
  private val Tag = "sbooxify"
  private val PollMillis = 2000L

  /** Out of step with whole seconds, which is how karaoke finds its place on a Sonos. */
  private val KaraokePollMillis = 1300L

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

  private lazy val login = SpotifyLogin(BuildConfig.SPOTIFY_CLIENT_ID, Saved(this, "refreshToken"))
  private lazy val browser = Login(this, login)
  private lazy val drums =
    // The name Spotify gives this tablet
    val name = Settings.Secure.getString(getContentResolver, "bluetooth_name")
    Drums(this, SpotifyPlayer(login, name))

  private lazy val savedPlace = Saved(this, "place")
  private var place = Place.LivingRoom
  private lazy val places = Place.values.toList.map(p => p -> eink.button(p.icon, p.label)(choose(p)))

  private lazy val eink = Eink(this)
  private lazy val song = eink.input("Write a song name")
  private lazy val clear = eink.clear(writeNext())
  private val lyrics = LyricsSearch()

  /** One for each screen, always showing the same. */
  private lazy val playPause = List.fill(2)(eink.button(R.drawable.ic_play, "Play")(switchPlaying()))
  private lazy val karaoke = Karaoke(
    this,
    eink,
    List(eink.button(R.drawable.ic_back, "Back")(stopSinging()), playPause(1)),
    place.leadMillis,
    (now, done) =>
      background(lyrics.find(now.title.getOrElse(""), now.artist.getOrElse(""), now.duration.getOrElse(0))):
        case Success(Some(words)) => done(Right(words))
        case Success(None)        => done(Left("No timed lyrics for this song"))
        case Failure(e)           => done(Left(PlayerError.explain(e)))
  )
  private var singing = false
  private var playing = false
  private lazy val results = eink.column()
  private lazy val message = eink.text(24)
  /** What stops us from knowing what is playing, if anything. */
  private lazy val status = eink.text(24)
  private var writing: View = scala.compiletime.uninitialized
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
    clear.setVisibility(View.GONE)
    column.addView(eink.withClear(song, clear), eink.wide)

    val buttons = LinearLayout(this)
    buttons.addView(eink.button(R.drawable.ic_write, "Write")(startWriting()), eink.share(last = false))
    buttons.addView(eink.button(R.drawable.ic_search, "Search")(search()), eink.share(last = false))
    buttons.addView(playPause(0), eink.share(last = false))
    buttons.addView(eink.button(R.drawable.ic_sing, "Sing")(startSinging()), eink.share(last = true))
    column.addView(buttons, eink.wide)

    val rooms = LinearLayout(this)
    places.foreach((p, b) => rooms.addView(b, eink.share(last = false)))
    rooms.addView(eink.small(R.drawable.ic_apps, "Other apps")(openTablet()), eink.corner)
    column.addView(rooms, eink.wide)
    savedPlace.read().flatMap(s => Place.values.find(_.toString == s)).foreach(place = _)
    showPlace()

    List(results, message, status).foreach(column.addView(_, eink.wide))
    writing = column
    setContentView(writing)
    song.requestFocus()

  override def onResume(): Unit =
    super.onResume()
    visible = true
    poll()
    if singing then karaoke.start()
    // Going to sleep drops a search that was under way
    if written.nonEmpty && results.getChildCount == 0 then find(written)

  /** Android doesn't bring the keyboard back after the lock screen. */
  override def onWindowFocusChanged(focused: Boolean): Unit =
    super.onWindowFocusChanged(focused)
    if focused && written.isEmpty && !singing then ui.post(() => keyboard.showSoftInput(song, 0))

  override def onPause(): Unit =
    visible = false
    if singing then karaoke.stop()
    ui.removeCallbacksAndMessages(null)
    super.onPause()

  override def onDestroy(): Unit =
    browser.cancel()
    network.shutdown()
    super.onDestroy()

  /** Leaves whatever is playing in the other place alone. */
  private def choose(chosen: Place): Unit =
    if chosen != place then
      place = chosen
      savedPlace.write(Some(place.toString))
      // Drops a command still waiting for the other place
      latest += 1
      show(message, "")
      show(status, "")
      offerPause(false)
      mark(None)
      showPlace()
    if place == Place.Drums && !login.isLoggedIn then logIn()
    poll()

  private def showPlace(): Unit =
    places.foreach((p, b) => eink.choose(b, p.icon, p.label, chosen = p == place))

  private def logIn(): Unit =
    hideKeyboard()
    show(message, "Log in to Spotify in the browser, then come back here")
    browser.start: result =>
      ui.post: () =>
        show(message, result.fold(PlayerError.explain, _ => "Logged in to Spotify"))
        if visible then poll()

  private def startSinging(): Unit =
    singing = true
    hideKeyboard()
    setContentView(karaoke.view)
    getWindow.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    karaoke.start()
    poll()

  private def stopSinging(): Unit =
    singing = false
    karaoke.stop()
    getWindow.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    setContentView(writing)

  /** There is nowhere to go back to from a home screen. */
  override def onBackPressed(): Unit = if singing then stopSinging()

  /** The way to the tablet's settings and other apps when we are its home screen. */
  private def openTablet(): Unit =
    hideKeyboard()
    val boox = Intent().setClassName("com.onyx", "com.onyx.StartupActivity")
    try startActivity(boox.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    catch
      case e @ (_: ActivityNotFoundException | _: SecurityException) =>
        Log.w(Tag, "No BOOX home screen", e)
        startActivity(Intent(Settings.ACTION_SETTINGS))

  private lazy val keyboard = getSystemService(classOf[InputMethodManager])

  private def hideKeyboard(): Unit =
    keyboard.hideSoftInputFromWindow(song.getWindowToken, 0)

  private def written = song.getText.toString.trim

  /** Leaves the songs on offer, but drops a search that is under way. */
  private def clearText(): Unit =
    song.setText("")
    searched = ""
    show(message, "")

  /** Brings the keyboard back for another song, leaving the songs on offer. */
  private def writeNext(): Unit =
    clearText()
    song.requestFocus()
    keyboard.showSoftInput(song, 0)

  private def startWriting(): Unit =
    results.removeAllViews()
    writeNext()

  private val penRested: Runnable = () => if written != searched then find(written)

  private object searchAfterWriting extends TextWatcher:
    def beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int): Unit = ()
    def onTextChanged(s: CharSequence, start: Int, before: Int, count: Int): Unit = ()
    def afterTextChanged(s: Editable): Unit =
      clear.setVisibility(if s.length > 0 then View.VISIBLE else View.GONE)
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
    val choices = tracks.map: track =>
      eink.choice(R.drawable.ic_play, track.title, track.artists.mkString(", "), results.getWidth):
        val before = written
        command(s"Starting ${track.title}...", if written == before && !singing then writeNext()):
          _.play(track.id)
    offered = tracks.map(_.id).zip(choices)
    offered.foreach((id, b) => if marked.contains(id) then eink.invert(b, on = true))
    eink.tiles(choices).foreach(results.addView(_, eink.wide))
    Log.i(Tag, s"offered: ${tracks.map(_.title).mkString(" | ")}")

  /** The songs on offer, and which one is playing. */
  private var offered = List.empty[(TrackId, Button)]
  private var marked = Option.empty[TrackId]

  /** Only redraws on a change, to spare the e-ink screen. */
  private def mark(track: Option[TrackId]): Unit =
    if track != marked then
      for (id, b) <- offered if marked.contains(id) || track.contains(id) do
        eink.invert(b, on = track.contains(id))
      marked = track
      Log.i(Tag, s"playing: ${track.fold("nothing")(_.value)}")

  private def switchPlaying(): Unit =
    if playing then command("Pausing...")(_.pause())
    else command("Playing...")(_.resume())

  /** Only redraws on a change, to spare the e-ink screen. */
  private def offerPause(nowPlaying: Boolean): Unit =
    if nowPlaying != playing then
      playing = nowPlaying
      playPause.foreach: b =>
        if playing then eink.relabel(b, R.drawable.ic_pause, "Pause")
        else eink.relabel(b, R.drawable.ic_play, "Play")

  /** A newer command replaces one still waiting for Wi-Fi. */
  private var latest = 0

  private def command(progress: String, afterwards: => Unit = ())(action: Player => Unit): Unit =
    latest += 1
    val mine = latest
    show(message, progress)
    patiently(mine == latest)(ask(action)):
      case Success(_) =>
        show(message, "")
        afterwards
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
    val asked = place
    ask(s => (s.nowPlaying(), SystemClock.elapsedRealtime)): result =>
      // Choosing another place starts its own polling
      if asked == place then
        result match
          case Success((now, at)) =>
            if singing then karaoke.update(now, at)
            val active = now.transport == Transport.Playing || now.transport == Transport.Changing
            offerPause(active)
            mark(now.track.filter(_ => active))
            show(status, "")
          case Failure(e) =>
            if !PlayerError.mayPass(e) then
              offerPause(false)
              mark(None)
              if singing then karaoke.update(NowPlaying(Transport.Stopped), SystemClock.elapsedRealtime)
            show(status, PlayerError.explain(e))
        ui.removeCallbacks(pollAgain)
        if visible then ui.postDelayed(pollAgain, if singing then KaraokePollMillis else PollMillis)

  private def ask[A](action: Player => A)(done: Try[A] => Unit): Unit =
    val where = place
    background(
      where match
        case Place.LivingRoom => onSonos(action)
        case Place.Drums      => action(drums)
    )(done)

  /** A failure forgets the speaker, in case its address or group has changed. */
  private def onSonos[A](action: Player => A): A =
    val s = speaker.getOrElse(Sonos.find(Place.LivingRoom.label))
    speaker = None
    val result = action(s)
    speaker = Some(s)
    result

  /** Runs on the network thread, then hands the result to the screen. */
  private def background[A](work: => A)(done: Try[A] => Unit): Unit =
    network.execute: () =>
      val result = Try(work)
      result.failed.foreach(e => Log.w(Tag, "Request failed", e))
      ui.post(() => done(result))

  /** Only redraws on a change, to spare the e-ink screen. */
  private def show(view: TextView, text: String): Unit =
    if view.getText.toString != text then
      view.setText(text)
      Log.i(Tag, s"shown: ${text.replace("\n", " | ")}")
