package sbooxify.app

import android.app.Activity
import android.graphics.Color
import android.os.{Handler, Looper, SystemClock}
import android.view.{Gravity, View}
import android.widget.{LinearLayout, TextView}
import sbooxify.core.{Lyrics, NowPlaying, PlayClock, Transport}

/** Shows the words as they are sung. A highlight moves down a still page, since
  * scrolling smears on e-ink.
  *
  * @param leadMillis how early to move on, as the screen takes a moment to change
  * @param findLyrics looks up a song, and calls back with its lyrics or a message
  */
class Karaoke(
    activity: Activity,
    eink: Eink,
    controls: List[View],
    leadMillis: => Long,
    findLyrics: (NowPlaying, Either[String, Lyrics] => Unit) => Unit
):
  private val TickMillis = 100L

  private val ui = Handler(Looper.getMainLooper)
  private val heading = eink.text(22)
  private val note = eink.text(28)
  private val rows = Vector.fill(Lyrics.PageLines)(eink.text(36))

  private var song: Option[(String, String)] = None
  private var lyrics: Option[Lyrics] = None
  private var clock: Option[PlayClock] = None
  private var shownPage = 0 until 0
  private var shownLine = -1

  val view: View =
    val column = eink.column()
    column.setBackgroundColor(Color.WHITE)
    column.setPadding(48, 48, 48, 48)
    val buttons = LinearLayout(activity)
    controls.foreach(c => buttons.addView(c, eink.share(last = c eq controls.last)))
    column.addView(buttons, eink.wide)
    (heading :: note :: rows.toList).foreach(column.addView(_, eink.wide))
    rows.foreach: row =>
      row.setGravity(Gravity.CENTER_VERTICAL)
      row.setPadding(24, 16, 24, 16)
    column

  def start(): Unit =
    ui.removeCallbacks(tick)
    ui.post(tick)

  def stop(): Unit = ui.removeCallbacks(tick)

  /** @param at when this was heard from the Sonos, on the elapsed clock */
  def update(now: NowPlaying, at: Long): Unit =
    val current = for t <- now.title; a <- now.artist yield (t, a)
    if current != song then
      song = current
      clock = None
      load(now)
    clock = now.position match
      case Some(p) if now.transport == Transport.Playing =>
        Some(clock.fold(PlayClock.from(p, at))(_.heard(p, at)))
      case _ => None

  private def load(now: NowPlaying): Unit =
    lyrics = None
    turnTo(0 until 0)
    heading.setText(song.fold("")((t, a) => s"$t - $a"))
    if song.isEmpty then note.setText("Nothing is playing")
    else
      note.setText("Looking for the words...")
      val wanted = song
      findLyrics(now, result =>
        if song == wanted then
          note.setText(result.left.getOrElse(""))
          lyrics = result.toOption
          lyrics.foreach(l => turnTo(l.page(0)))
      )

  private val tick: Runnable = () =>
    for l <- lyrics; c <- clock do
      val line = l.indexAt(c.positionAt(SystemClock.elapsedRealtime) + leadMillis)
      if l.page(line) != shownPage then turnTo(l.page(line))
      if line != shownLine then
        highlight(shownLine, on = false)
        highlight(line, on = true)
        shownLine = line
    ui.postDelayed(tick, TickMillis)

  private def turnTo(page: Range): Unit =
    shownPage = page
    shownLine = -1
    rows.zipWithIndex.foreach: (row, n) =>
      val text = for l <- lyrics; i <- page.lift(n) yield l.lines(i).text
      row.setText(text.getOrElse(""))
      paint(row, on = false)

  private def highlight(line: Int, on: Boolean): Unit =
    if shownPage.contains(line) then paint(rows(line - shownPage.start), on)

  private def paint(row: TextView, on: Boolean): Unit =
    val visible = on && row.getText.length > 0
    row.setBackgroundColor(if visible then Color.BLACK else Color.WHITE)
    row.setTextColor(if visible then Color.WHITE else Color.BLACK)
