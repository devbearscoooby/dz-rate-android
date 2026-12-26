package org.dzrate.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import org.dzrate.app.core.Presenter
import org.dzrate.app.core.SeriesPoint
import org.dzrate.app.core.dayOrdinal
import org.dzrate.app.core.ordinalToDay
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Canvas-drawn line chart with parallel vs official lines and a touch crosshair.
 *
 * Localization / RTL: the time axis intentionally stays left-to-right in every
 * locale (standard for financial time series); localized month names come from
 * [org.dzrate.app.core.Strings], and the tooltip flips to the left of the
 * crosshair whenever it would overflow the right edge. Text sizes use sp and
 * the view height grows with the system font scale; the left gutter is sized
 * from the measured Y-axis labels so large font scales never clip numbers.
 *
 * Accessibility: the view is exposed as a single focusable chart whose
 * contentDescription summarises the point count; precise values are also
 * available in the readout row above the chart and in the history table.
 *
 * Touch/gesture yielding: ACTION_DOWN never claims the gesture from an
 * ancestor. If the initial movement is predominantly vertical beyond touch
 * slop the view yields to the enclosing ListView for smooth scrolling; once
 * horizontal movement wins it requests disallow-intercept and drags the
 * crosshair. Taps and horizontal drags trigger haptic feedback.
 */
class ChartView(context: Context) : View(context) {
    private var series: List<SeriesPoint> = emptyList()
    private var ords: LongArray = LongArray(0)
    private var isGold: Boolean = false
    private var officialOnly: Boolean = false
    var showOfficial: Boolean = true
        set(value) {
            if (field != value) {
                field = value
                geometryDirty = true
                invalidate()
            }
        }
    var onPick: ((SeriesPoint) -> Unit)? = null

    private var selectedIndex: Int? = null
    private var geometryDirty = true
    private var geomValid = false
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var touchDownX = 0f
    private var touchDownY = 0f
    private var touchActive = false
    private var draggingChart = false

    // Cached geometry for fast frame drawing (no allocations per animation frame).
    private val fillPaths = ArrayList<Path>()
    private val primaryPaths = ArrayList<Path>()
    private val officialPaths = ArrayList<Path>()
    private val primarySingles = ArrayList<FloatArray>()
    private val officialSingles = ArrayList<FloatArray>()
    private var pX = FloatArray(0)
    private var pY = FloatArray(0)
    private var oX = FloatArray(0)
    private var oY = FloatArray(0)
    private val gridY = FloatArray(4)
    private val gridText = Array(4) { "" }
    private val xLabelX = FloatArray(4)
    private val xLabelText = Array(4) { "" }
    private var x0 = 0f
    private var x1 = 0f
    private var y0 = 0f
    private var y1 = 0f
    private var minOrd = 0L
    private var maxOrd = 0L
    private var minV = 0.0
    private var maxV = 0.0
    private var lineColor = 0
    private var officialColor = 0
    private var gridColor = 0
    private var surfaceColor = 0
    private var borderStrongColor = 0
    private var fillShader: LinearGradient? = null
    private var lastX = Float.NaN
    private var lastY = Float.NaN
    private var lastValid = false
    private var highIndex = -1
    private var lowIndex = -1
    private var highValue = Double.NaN
    private var lowValue = Double.NaN

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val axisPaint = textPaint(9f, "medium", Ui.c("text3"))
    private val emptyPaint = textPaint(11f, "medium", Ui.c("text3"))
    private val tipTitlePaint = textPaint(9f, "semibold", Ui.c("chart_tooltip_fg"))
    private val tipBodyPaint = textPaint(9f, "medium", Ui.c("chart_tooltip_fg"))

    private val monthNames = arrayOf(
        "Jan", "Feb", "Mar", "Apr", "May", "Jun",
        "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"
    )

    init {
        setWillNotDraw(false)
        // Time flows left-to-right even in RTL locales.
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        layoutParams = android.widget.LinearLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(128)
        )
    }

    private fun textPaint(sizeSp: Float, weight: String, color: Int): Paint {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.textSize = Ui.sp(sizeSp)
        p.typeface = Ui.typeface(weight)
        p.color = color
        return p
    }

    fun setData(points: List<SeriesPoint>, gold: Boolean, officialOnly: Boolean = false) {
        series = points
        isGold = gold
        this.officialOnly = officialOnly
        selectedIndex = null
        ords = LongArray(points.size) { dayOrdinal(points[it].day) ?: Long.MIN_VALUE }
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        contentDescription = tr("Price chart · %d points", points.size)
        geometryDirty = true
        geomValid = false
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = resolveSize(suggestedMinimumWidth, widthMeasureSpec)
        val fontScale = resources.configuration.fontScale.coerceIn(1f, 1.6f)
        val desiredH = Ui.dp(128f * fontScale).toInt().coerceAtLeast(Ui.dp(116f).toInt())
        setMeasuredDimension(w, resolveSize(desiredH, heightMeasureSpec))
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        geometryDirty = true
    }

    private fun px(ord: Long): Float = x0 + (ord - minOrd) / (maxOrd - minOrd).toFloat() * (x1 - x0)
    // Screen Y grows downward: the maximum value belongs at the top (y0), minimum at bottom (y1).
    private fun py(v: Double): Float = y1 - ((v - minV) / (maxV - minV)).toFloat() * (y1 - y0)

    private fun buildGeometry(w: Float, h: Float) {
        fillPaths.clear()
        primaryPaths.clear()
        officialPaths.clear()
        primarySingles.clear()
        officialSingles.clear()
        lastValid = false
        lastX = Float.NaN
        lastY = Float.NaN
        highIndex = -1
        lowIndex = -1
        highValue = Double.NaN
        lowValue = Double.NaN

        val n = series.size
        pX = FloatArray(n) { Float.NaN }
        pY = FloatArray(n) { Float.NaN }
        oX = FloatArray(n) { Float.NaN }
        oY = FloatArray(n) { Float.NaN }
        if (n == 0) {
            geomValid = false
            return
        }

        var any = false
        var loOrd = Long.MAX_VALUE
        var hiOrd = Long.MIN_VALUE
        var loV = Double.MAX_VALUE
        var hiV = -Double.MAX_VALUE
        for (i in 0 until n) {
            val ord = ords[i]
            if (ord == Long.MIN_VALUE) continue
            val item = series[i]
            val pv = if (isGold) item.price else if (officialOnly) null else item.mid
            if (pv != null && pv.isFinite()) {
                any = true
                if (ord < loOrd) loOrd = ord
                if (ord > hiOrd) hiOrd = ord
                if (pv < loV) loV = pv
                if (pv > hiV) hiV = pv
            }
            if (!isGold && showOfficial) {
                val ov = item.official
                if (ov != null && ov.isFinite()) {
                    any = true
                    if (ord < loOrd) loOrd = ord
                    if (ord > hiOrd) hiOrd = ord
                    if (ov < loV) loV = ov
                    if (ov > hiV) hiV = ov
                }
            }
        }
        if (!any) {
            geomValid = false
            return
        }

        minOrd = loOrd
        maxOrd = hiOrd
        if (minOrd == maxOrd) {
            minOrd -= 1
            maxOrd += 1
        }
        if (loV == hiV) {
            val pad = max(abs(loV) * 0.015, 1.0)
            minV = loV - pad
            maxV = hiV + pad
        } else {
            val pad = (hiV - loV) * 0.10
            minV = loV - pad
            maxV = hiV + pad
        }

        val vspan = maxV - minV
        for (i in 0..3) {
            val frac = i / 3f
            // Top grid line is the highest value, bottom line the lowest.
            gridText[i] = Presenter.fmtAxis(maxV - frac * vspan, vspan)
        }
        val widestY = (0..3).maxOf { axisPaint.measureText(gridText[it]) }
        x0 = max(Ui.dp(46f), widestY + Ui.dp(12f))
        x1 = w - Ui.dp(12f)
        y0 = Ui.dp(24f) * resources.configuration.fontScale.coerceIn(1f, 1.4f)
        y1 = h - Ui.dp(24f) * resources.configuration.fontScale.coerceIn(1f, 1.4f)
        if (x1 <= x0 || y1 <= y0) {
            geomValid = false
            return
        }

        lineColor = Ui.c(if (isGold) "chart_gold" else "chart_primary")
        officialColor = Ui.c("chart_official")
        gridColor = Ui.c("chart_grid")
        surfaceColor = Ui.c("surface")
        borderStrongColor = Ui.c("border_strong")
        fillShader = LinearGradient(
            0f, y0, 0f, y1,
            Color.argb(42, Color.red(lineColor), Color.green(lineColor), Color.blue(lineColor)),
            Color.argb(2, Color.red(lineColor), Color.green(lineColor), Color.blue(lineColor)),
            Shader.TileMode.CLAMP
        )

        for (i in 0..3) {
            gridY[i] = y0 + (i / 3f) * (y1 - y0)
        }
        val ordSpan = maxOrd - minOrd
        val monthYear = ordSpan > 200
        for (i in 0..3) {
            val ord = minOrd + (ordSpan * i / 3.0).toLong()
            val day = ordinalToDay(ord)
            val yy = day.substring(0, 4)
            val mm = day.substring(5, 7).toIntOrNull() ?: 1
            val dd = day.substring(8, 10)
            xLabelText[i] = if (monthYear) {
                org.dzrate.app.core.Strings.monthShort(mm) + " " + yy.substring(2)
            } else {
                dd + " " + org.dzrate.app.core.Strings.monthShort(mm)
            }
            xLabelX[i] = when (i) {
                0 -> x0
                3 -> x1
                else -> px(ord)
            }
        }

        val spanX = (x1 - x0)
        val spanOrd = (maxOrd - minOrd).toFloat()
        val spanY = (y1 - y0)
        val spanV = (maxV - minV).toFloat()

        fun drawX(ord: Long): Float = x0 + (ord - minOrd) / spanOrd * spanX
        fun drawY(v: Double): Float = y1 - ((v - minV) / spanV).toFloat() * spanY

        // Primary series segments (breaks at missing calendar days).
        val pxs = ArrayList<Float>()
        val pys = ArrayList<Float>()
        val ordsSeg = ArrayList<Long>()
        fun flushPrimary() {
            if (pxs.isEmpty()) return
            if (pxs.size == 1) {
                primarySingles.add(floatArrayOf(pxs[0], pys[0]))
            } else {
                val lp = Path()
                val fp = Path()
                lp.moveTo(pxs[0], pys[0])
                fp.moveTo(pxs[0], pys[0])
                for (j in 1 until pxs.size) {
                    lp.lineTo(pxs[j], pys[j])
                    fp.lineTo(pxs[j], pys[j])
                }
                fp.lineTo(pxs[pxs.size - 1], y1)
                fp.lineTo(pxs[0], y1)
                fp.close()
                primaryPaths.add(lp)
                fillPaths.add(fp)
            }
            pxs.clear()
            pys.clear()
            ordsSeg.clear()
        }

        for (i in 0 until n) {
            val ord = ords[i]
            val pv = if (isGold) series[i].price else series[i].mid
            if (ord == Long.MIN_VALUE || pv == null || !pv.isFinite()) {
                flushPrimary()
                continue
            }
            if (ordsSeg.isNotEmpty() && ord - ordsSeg.last() > 1L) flushPrimary()
            val cx = drawX(ord)
            val cy = drawY(pv)
            pX[i] = cx
            pY[i] = cy
            pxs.add(cx)
            pys.add(cy)
            ordsSeg.add(ord)
            lastX = cx
            lastY = cy
            lastValid = true
            if (highIndex < 0 || pv > highValue) {
                highIndex = i
                highValue = pv
            }
            if (lowIndex < 0 || pv < lowValue) {
                lowIndex = i
                lowValue = pv
            }
        }
        flushPrimary()

        // Official series segments.
        if (!isGold && showOfficial) {
            val oxs = ArrayList<Float>()
            val oys = ArrayList<Float>()
            val oords = ArrayList<Long>()
            fun flushOfficial() {
                if (oxs.isEmpty()) return
                if (oxs.size == 1) {
                    officialSingles.add(floatArrayOf(oxs[0], oys[0]))
                } else {
                    val lp = Path()
                    lp.moveTo(oxs[0], oys[0])
                    for (j in 1 until oxs.size) lp.lineTo(oxs[j], oys[j])
                    officialPaths.add(lp)
                }
                oxs.clear()
                oys.clear()
                oords.clear()
            }
            for (i in 0 until n) {
                val ord = ords[i]
                val ov = series[i].official
                if (ord == Long.MIN_VALUE || ov == null || !ov.isFinite()) {
                    flushOfficial()
                    continue
                }
                if (oords.isNotEmpty() && ord - oords.last() > 1L) flushOfficial()
                val cx = drawX(ord)
                val cy = drawY(ov)
                oX[i] = cx
                oY[i] = cy
                oxs.add(cx)
                oys.add(cy)
                oords.add(ord)
            }
            flushOfficial()
        }
        geomValid = true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w < Ui.dp(40f) || h < Ui.dp(40f)) return
        if (geometryDirty) {
            buildGeometry(w, h)
            geometryDirty = false
        }
        if (!geomValid) {
            emptyPaint.textAlign = Paint.Align.CENTER
            canvas.drawText(tr("No observations to plot"), w / 2f, h / 2f + Ui.dp(4f), emptyPaint)
            return
        }

        paint.shader = null
        paint.alpha = 255
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = Ui.dp(1f).coerceAtLeast(1f)
        paint.color = gridColor
        for (i in 0..3) canvas.drawLine(x0, gridY[i], x1, gridY[i], paint)

        axisPaint.textAlign = Paint.Align.RIGHT
        val yBaselineOffset = Ui.sp(3f)
        for (i in 0..3) {
            canvas.drawText(gridText[i], x0 - Ui.dp(8f), gridY[i] + yBaselineOffset, axisPaint)
        }
        axisPaint.textAlign = Paint.Align.CENTER
        val xBaseline = Ui.dp(6f) + Ui.sp(9f)
        for (i in 0..3) {
            axisPaint.textAlign = when (i) {
                0 -> Paint.Align.LEFT
                3 -> Paint.Align.RIGHT
                else -> Paint.Align.CENTER
            }
            canvas.drawText(xLabelText[i], xLabelX[i], xBaseline, axisPaint)
        }

        if (fillPaths.isNotEmpty()) {
            paint.style = Paint.Style.FILL
            paint.shader = fillShader
            paint.color = Color.WHITE
            for (path in fillPaths) canvas.drawPath(path, paint)
            paint.shader = null
        }

        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        paint.strokeWidth = Ui.dp(2.5f)
        paint.color = lineColor
        for (path in primaryPaths) canvas.drawPath(path, paint)
        paint.style = Paint.Style.FILL
        paint.color = lineColor
        for (pt in primarySingles) canvas.drawCircle(pt[0], pt[1], Ui.dp(2.5f), paint)

        if (officialPaths.isNotEmpty() || officialSingles.isNotEmpty()) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = Ui.dp(1.7f)
            paint.color = officialColor
            paint.alpha = 220
            for (path in officialPaths) canvas.drawPath(path, paint)
            paint.style = Paint.Style.FILL
            for (pt in officialSingles) canvas.drawCircle(pt[0], pt[1], Ui.dp(2.2f), paint)
            paint.alpha = 255
        }

        // Historical high / low markers on the primary series.
        drawExtremes(canvas)

        if (lastValid) {
            paint.style = Paint.Style.FILL
            paint.color = lineColor
            paint.alpha = 46
            canvas.drawCircle(lastX, lastY, Ui.dp(9f), paint)
            paint.alpha = 255
            canvas.drawCircle(lastX, lastY, Ui.dp(3.8f), paint)
        }

        val sel = selectedIndex
        if (sel != null && sel in 0 until series.size) {
            drawHover(canvas, series[sel], sel)
        }
    }

    private fun drawExtremes(canvas: Canvas) {
        if (highIndex < 0 || lowIndex < 0 || highIndex >= pX.size || lowIndex >= pX.size) return
        fun marker(index: Int, letter: String, abovePoint: Boolean) {
            val cx = pX.getOrNull(index) ?: return
            val cy = pY.getOrNull(index) ?: return
            if (cx.isNaN() || cy.isNaN()) return
            paint.style = Paint.Style.FILL
            paint.color = surfaceColor
            canvas.drawCircle(cx, cy, Ui.dp(4.6f), paint)
            paint.color = lineColor
            canvas.drawCircle(cx, cy, Ui.dp(2.2f), paint)
            axisPaint.textAlign = Paint.Align.CENTER
            val ty = if (abovePoint) (cy - Ui.dp(6f)).coerceAtLeast(y0 + Ui.sp(8f)) else
                (cy + Ui.dp(12f)).coerceAtMost(y1)
            canvas.drawText(letter, cx, ty, axisPaint)
        }
        if (highIndex == lowIndex) return
        marker(highIndex, "H", true)
        marker(lowIndex, "L", false)
    }

    private fun drawHover(canvas: Canvas, item: SeriesPoint, index: Int) {
        val ord = ords.getOrNull(index) ?: return
        if (ord == Long.MIN_VALUE) return
        val hx = px(ord)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = Ui.dp(1f).coerceAtLeast(1f)
        paint.color = borderStrongColor
        canvas.drawLine(hx, y0 - Ui.dp(2f), hx, y1 + Ui.dp(2f), paint)

        fun dot(cx: Float, cy: Float, color: Int) {
            paint.style = Paint.Style.FILL
            paint.color = surfaceColor
            canvas.drawCircle(cx, cy, Ui.dp(5.5f), paint)
            paint.color = color
            canvas.drawCircle(cx, cy, Ui.dp(3.4f), paint)
        }
        if (!pX[index].isNaN() && !pY[index].isNaN()) dot(pX[index], pY[index], lineColor)
        if (showOfficial && !isGold && !oX[index].isNaN() && !oY[index].isNaN()) {
            dot(oX[index], oY[index], officialColor)
        }

        val line1 = Presenter.friendlyDay(item.day)
        val line2 = if (isGold) {
            "${Presenter.fmtRate(item.price, 0)} DZD/g"
        } else if (officialOnly) {
            val derived = series.any { it.source == "world_cross" }
            if (derived) {
                tr("Derived %s", Presenter.fmtRate(item.official))
            } else {
                tr("Official %s", Presenter.fmtRate(item.official))
            }
        } else {
            val parts = ArrayList<String>(2)
            parts.add(tr("Parallel %s", Presenter.fmtRate(item.mid)))
            if (showOfficial && item.official != null) {
                if (item.source == "world_cross") {
                    parts.add(tr("Derived %s", Presenter.fmtRate(item.official)))
                } else {
                    parts.add(tr("Official %s", Presenter.fmtRate(item.official)))
                }
            }
            parts.joinToString(" · ")
        }
        val tw = max(tipTitlePaint.measureText(line1), tipBodyPaint.measureText(line2)) + Ui.dp(18f)
        val lineH = Ui.dp(12f)
        val bh = lineH * 2 + Ui.dp(13f)
        var bx = hx + Ui.dp(8f)
        if (bx + tw > x1) bx = hx - tw - Ui.dp(8f)
        bx = bx.coerceIn(x0, max(x0, x1 - tw))
        val by = y1 - bh - Ui.dp(2f)
        paint.style = Paint.Style.FILL
        paint.color = Ui.c("chart_tooltip_bg")
        paint.alpha = 240
        rect.set(bx, by, bx + tw, by + bh)
        canvas.drawRoundRect(rect, Ui.dp(9f), Ui.dp(9f), paint)
        paint.alpha = 255
        tipTitlePaint.textAlign = Paint.Align.LEFT
        tipBodyPaint.textAlign = Paint.Align.LEFT
        canvas.drawText(line1, bx + Ui.dp(9f), by + Ui.dp(5f) + Ui.sp(9f), tipTitlePaint)
        canvas.drawText(line2, bx + Ui.dp(9f), by + Ui.dp(5f) + lineH + Ui.sp(9f), tipBodyPaint)
    }

    private fun pickAt(x: Float) {
        if (!geomValid || series.isEmpty()) return
        val left = x0
        val right = x1
        if (right <= left) return
        val t = ((x - left) / (right - left)).coerceIn(0f, 1f)
        val target = minOrd + (t * (maxOrd - minOrd)).toLong()
        var best: Int? = null
        var bestDist = Long.MAX_VALUE
        for (i in ords.indices) {
            val o = ords[i]
            if (o == Long.MIN_VALUE) continue
            val dist = abs(o - target)
            if (dist < bestDist) {
                bestDist = dist
                best = i
            }
        }
        val chosen = best ?: return
        if (chosen != selectedIndex) {
            selectedIndex = chosen
            invalidate()
            onPick?.invoke(series[chosen])
        }
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchDownX = event.x
                touchDownY = event.y
                touchActive = true
                draggingChart = false
                // Let an ancestor (History's ListView) scroll vertically from the chart.
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!touchActive) return false
                val dx = abs(event.x - touchDownX)
                val dy = abs(event.y - touchDownY)
                if (!draggingChart) {
                    if (dy > touchSlop && dy > dx) {
                        // Vertical gesture: yield to the list so scrolling stays smooth.
                        touchActive = false
                        parent?.requestDisallowInterceptTouchEvent(false)
                        return false
                    }
                    if (dx > touchSlop) {
                        draggingChart = true
                        parent?.requestDisallowInterceptTouchEvent(true)
                    }
                }
                if (draggingChart) pickAt(event.x)
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (touchActive && !draggingChart) {
                    pickAt(event.x)
                    Ui.haptic(this, "tap")
                }
                performClick()
                touchActive = false
                draggingChart = false
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                touchActive = false
                draggingChart = false
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
