package sbooxify.app

import android.content.Context
import android.graphics.{Canvas, Color, Paint, Typeface}
import android.graphics.drawable.{Drawable, GradientDrawable}
import android.text.{SpannableString, Spanned}
import android.text.style.{RelativeSizeSpan, ReplacementSpan, StyleSpan}
import android.view.Gravity
import android.view.ViewGroup.{LayoutParams, MarginLayoutParams}
import android.widget.{Button, EditText, LinearLayout, TextView}

/** Black on white, with outlines rather than shading, and nothing that animates. */
class Eink(context: Context):
  private val Gap = 12
  private val IconSize = 52

  private def outline(width: Int, fill: Int = Color.WHITE): GradientDrawable =
    val box = GradientDrawable()
    box.setColor(fill)
    box.setStroke(width, Color.BLACK)
    box.setCornerRadius(12)
    box

  private def icon(id: Int): Drawable =
    val d = context.getDrawable(id)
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
    val image = icon(iconId).mutate()
    if inverted then image.setTint(Color.WHITE)
    text.setSpan(Inline(image), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    b.setText(text)
    b.setContentDescription(label)

  /** One of a row of choices, filled in black when it is the chosen one. */
  def choose(b: Button, iconId: Int, label: String, chosen: Boolean): Unit =
    relabel(b, iconId, label, inverted = chosen)
    b.setTextColor(if chosen then Color.WHITE else Color.BLACK)
    b.setBackground(outline(3, if chosen then Color.BLACK else Color.WHITE))
    b.setSelected(chosen)

  private def plain(label: CharSequence)(onTap: => Unit): Button =
    val b = Button(context)
    b.setText(label)
    b.setTextSize(24)
    b.setTextColor(Color.BLACK)
    b.setBackground(outline(3))
    b.setStateListAnimator(null)
    b.setPadding(32, 20, 32, 20)
    b.setOnClickListener(_ => onTap)
    b

  /** A match to choose, with its title standing out from the artist. */
  def choice(iconId: Int, title: String, detail: String)(onTap: => Unit): Button =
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
    b.setCompoundDrawablePadding(28)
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
    e.setPadding(32, 24, 32, 24)
    e

  def column(): LinearLayout =
    val c = LinearLayout(context)
    c.setOrientation(LinearLayout.VERTICAL)
    c

  /** Full width, with a gap below. */
  def wide: MarginLayoutParams =
    val p = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
    p.setMargins(0, 0, 0, Gap)
    p

  /** An equal share of a row. */
  def share(last: Boolean): MarginLayoutParams =
    val p = LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1)
    p.setMargins(0, 0, if last then 0 else Gap, 0)
    p
