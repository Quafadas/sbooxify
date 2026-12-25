package sbooxify.core

/** @param at when the line is sung, in milliseconds from the start */
case class Line(at: Long, text: String)

case class Lyrics(lines: Vector[Line]):

  /** The line being sung, or -1 before the first. */
  def indexAt(position: Long): Int = lines.lastIndexWhere(_.at <= position)

  /** The lines to show together, as indices. Pages overlap by one line, so the
    * next line can always be read ahead.
    */
  def page(index: Int): Range =
    val step = Lyrics.PageLines - 1
    val start = index.max(0) / step * step
    start until (start + Lyrics.PageLines).min(lines.size)

object Lyrics:
  val PageLines = 6
  private val Stamp = """\[(\d+):(\d+)(?:[.:](\d+))?\]""".r

  /** Reads the common LRC format. None if nothing in it has a time. */
  def parse(lrc: String): Option[Lyrics] =
    val lines =
      for
        row <- lrc.linesIterator.toVector
        text = Stamp.replaceAllIn(row, "").trim
        stamp <- Stamp.findAllMatchIn(row)
      yield
        val fraction = Option(stamp.group(3)).fold(0.0)(f => s"0.$f".toDouble)
        Line(((stamp.group(1).toInt * 60 + stamp.group(2).toInt + fraction) * 1000).round, text)
    Option.when(lines.exists(_.text.nonEmpty))(Lyrics(lines.sortBy(_.at)))
