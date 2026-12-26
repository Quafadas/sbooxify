package sbooxify.app

import android.content.Context
import android.graphics.{Canvas, Color, Paint, Typeface}
import android.graphics.drawable.{Drawable, GradientDrawable}
import android.text.{SpannableString, Spanned, TextPaint, TextUtils}
import android.text.style.{RelativeSizeSpan, ReplacementSpan, StyleSpan}
import android.util.TypedValue
import android.view.{Gravity, View}
import android.view.ViewGroup.{LayoutParams, MarginLayoutParams}
import android.widget.{Button, EditText, FrameLayout, ImageButton, LinearLayout, Space, TextView}

/** Black on white, with outlines rather than shading, and nothing that animates. */
class Eink(context: Context):
  private val Gap = 12
  private val IconSize = 52
  private val IconGap = 28
  private val ClearWidth = 112
  private val Padding = 32
  private val ButtonText = 24f

  private def outline(width: Int, fill: Int = Color.WHITE): GradientDrawable =
    val box = GradientDrawable()
    box.setColor(fill)
    box.setStroke(width, Color.BLACK)
    box.setCornerRadius(12)
    box

  private def icon(id: Int): Drawable =
    val d = context.getDrawable(id).mutate()
    d.setBounds(0, 0, IconSize, IconSize)
    d

  /** An icon as part of a line of text, level with the middle of the letters. */
  private class Inline(image: Drawable) extends ReplacementSpan:
    override def getSize(
        paint: Paint, text: CharSequence, start: Int, end: Int, metrics: Paint.FontMetricsInt
    ): Int = image.getBounds.width

    override def draw(
        canvas: Canvas, text: CharSequence, start: Int, end: Int,
        x: Float, top: Int, baseline: Int, bottom: Int, paint: Paint
    ): Unit =
      val capitals = android.graphics.Rect()
      paint.getTextBounds("H", 0, 1, capitals)
      canvas.save()
      canvas.translate(x, baseline + capitals.exactCenterY - image.getBounds.height / 2f)
      image.draw(canvas)
      canvas.restore()

  def button(iconId: Int, label: String)(onTap: => Unit): Button =
    val b = plain("")(onTap)
    relabel(b, iconId, label)
    b

  def relabel(b: Button, iconId: Int, label: String, inverted: Boolean = false): Unit =
    val text = SpannableString(s"i  $label")
    val image = icon(iconId)
    if inverted then image.setTint(Color.WHITE)
    text.setSpan(Inline(image), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    b.setText(text)
    b.setContentDescription(label)

  /** One of a row of choices, filled in black when it is the chosen one. */
  def choose(b: Button, iconId: Int, label: String, chosen: Boolean): Unit =
    relabel(b, iconId, label, inverted = chosen)
    invert(b, chosen)

  /** White on black, to stand out. */
  def invert(b: Button, on: Boolean): Unit =
    val ink = if on then Color.WHITE else Color.BLACK
    b.setTextColor(ink)
    b.getCompoundDrawables.filter(_ != null).foreach(_.setTint(ink))
    b.setBackground(outline(3, if on then Color.BLACK else Color.WHITE))
    b.setSelected(on)

  private def plain(label: CharSequence)(onTap: => Unit): Button =
    val b = Button(context)
    b.setText(label)
    b.setTextSize(ButtonText)
    b.setTextColor(Color.BLACK)
    b.setBackground(outline(3))
    b.setStateListAnimator(null)
    b.setPadding(Padding, 20, Padding, 20)
    b.setOnClickListener(_ => onTap)
    b

  /** Tiles in rows of two, the best first. */
  def tiles(buttons: List[Button]): List[LinearLayout] =
    buttons.grouped(2).toList.map: pair =>
      val row = LinearLayout(context)
      // An odd one out still takes only half the width
      val cells = if pair.size == 1 then pair :+ Space(context) else pair
      cells.zipWithIndex.foreach: (cell, n) =>
        val p = share(last = n == 1)
        // All as tall as the tallest. If only some were, the row would ignore them
        p.height = LayoutParams.MATCH_PARENT
        row.addView(cell, p)
      row

  /** A match to choose, with its title standing out from the artist. Sized for a tile.
    *
    * @param width of the whole row
    */
  def choice(iconId: Int, fullTitle: String, fullDetail: String, width: Int)(onTap: => Unit): Button =
    val room = (width - Gap) / 2f - 2 * Padding - IconSize - IconGap
    val paint = TextPaint()
    paint.setTextSize(TypedValue.applyDimension(
      TypedValue.COMPLEX_UNIT_SP, ButtonText, context.getResources.getDisplayMetrics))
    paint.setTypeface(Typeface.DEFAULT_BOLD)
    // Two lines, less what is lost by breaking between words
    val title = TextUtils.ellipsize(fullTitle, paint, room * 1.7f, TextUtils.TruncateAt.END).toString
    val detail = TextUtils.ellipsize(fullDetail, paint, room, TextUtils.TruncateAt.END).toString
    val label = SpannableString(s"$title\n$detail")
    label.setSpan(StyleSpan(Typeface.BOLD), 0, title.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    label.setSpan(
      RelativeSizeSpan(0.8f),
      title.length,
      label.length,
      Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
    )
    val b = plain(label)(onTap)
    b.setCompoundDrawables(icon(iconId), null, null, null)
    b.setCompoundDrawablePadding(IconGap)
    b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL)
    b

  def text(size: Float): TextView =
    val t = TextView(context)
    t.setTextSize(size)
    t.setTextColor(Color.BLACK)
    t.setPadding(8, 8, 8, 8)
    t

  def input(hint: String): EditText =
    val e = EditText(context)
    e.setHint(hint)
    e.setHintTextColor(Color.DKGRAY)
    e.setTextColor(Color.BLACK)
    e.setTextSize(32)
    e.setSingleLine(true)
    e.setBackground(outline(5))
    e.setPadding(32, 24, ClearWidth, 24)
    e

  /** An x for the end of a text box. */
  def clear(onTap: => Unit): ImageButton =
    val b = ImageButton(context)
    b.setImageDrawable(icon(R.drawable.ic_clear))
    b.setBackground(null)
    b.setContentDescription("Clear")
    b.setOnClickListener(_ => onTap)
    b

  /** Just an icon, for something rarely needed. */
  def small(iconId: Int, description: String)(onTap: => Unit): ImageButton =
    val b = ImageButton(context)
    b.setImageDrawable(icon(iconId))
    b.setBackground(outline(3))
    b.setStateListAnimator(null)
    b.setContentDescription(description)
    b.setOnClickListener(_ => onTap)
    b

  def withClear(input: EditText, clear: View): FrameLayout =
    val box = FrameLayout(context)
    box.addView(input, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    box.addView(clear, FrameLayout.LayoutParams(ClearWidth, LayoutParams.MATCH_PARENT, Gravity.END))
    box

  def column(): LinearLayout =
    val c = LinearLayout(context)
    c.setOrientation(LinearLayout.VERTICAL)
    c

  /** Full width, with a gap below. */
  def wide: MarginLayoutParams =
    val p = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
    p.setMargins(0, 0, 0, Gap)
    p

  /** For a small button at the end of a row. */
  def corner: MarginLayoutParams =
    LinearLayout.LayoutParams(ClearWidth, LayoutParams.MATCH_PARENT)

  /** An equal share of a row. */
  def share(last: Boolean): MarginLayoutParams =
    val p = LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1)
    p.setMargins(0, 0, if last then 0 else Gap, 0)
    p
