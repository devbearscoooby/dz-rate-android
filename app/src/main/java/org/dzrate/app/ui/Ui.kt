package org.dzrate.app.ui

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

data class SegOption(val key: String, val label: String, val iconName: String? = null)

fun tr(key: String, vararg args: Any?): String =
    org.dzrate.app.core.Strings.t(key, *args)

private fun String.translated(): String = org.dzrate.app.core.Strings.t(this)

/** View builders, typography, icons and small custom controls. */
object Ui {
    lateinit var appContext: Context
        private set
    private val colorCache = HashMap<String, Int>()
    private val alphaCache = HashMap<String, Int>()
    var tokens: Map<String, String> = Theme.LIGHT
        set(value) {
            if (field !== value) {
                field = value
                colorCache.clear()
                alphaCache.clear()
            }
        }
    var hapticsEnabled: Boolean = true

    private val typefaces = HashMap<String, Typeface>()
    private val systemTypefaces = HashMap<String, Typeface>()
    private var iconFill: Typeface? = null
    private val fonts = mapOf(
        "regular" to "fonts/PlusJakartaSans-Regular.ttf",
        "medium" to "fonts/PlusJakartaSans-Medium.ttf",
        "semibold" to "fonts/PlusJakartaSans-SemiBold.ttf",
        "bold" to "fonts/PlusJakartaSans-Bold.ttf",
        "extrabold" to "fonts/PlusJakartaSans-ExtraBold.ttf"
    )

    val ICONS = mapOf(
        "currency_exchange" to 0xeb70, "show_chart" to 0xe6e1, "swap_horiz" to 0xe8d4,
        "notifications" to 0xe7f5, "notifications_active" to 0xe7f7, "notifications_off" to 0xe7f6,
        "settings" to 0xe8b8, "sync" to 0xe627, "light_mode" to 0xe518, "dark_mode" to 0xe51c,
        "brightness_auto" to 0xe1ab, "wifi_off" to 0xe648, "cloud_off" to 0xe2c1,
        "cloud_done" to 0xe2bf, "arrow_upward" to 0xe5d8, "arrow_downward" to 0xe5db,
        "chevron_right" to 0xe5cc, "chevron_left" to 0xe5cb, "check" to 0xe668,
        "close" to 0xe5cd, "content_copy" to 0xe14d, "share" to 0xe80d, "add" to 0xe145,
        "remove" to 0xe15b, "payments" to 0xef63, "toll" to 0xe8e0, "account_balance" to 0xe84f,
        "info" to 0xe88e, "shield" to 0xe9e0, "lock" to 0xe899, "trending_up" to 0xe8e5,
        "trending_down" to 0xe8e3, "schedule" to 0xefd6, "error" to 0xf8b6, "warning" to 0xf083,
        "insights" to 0xf092, "auto_graph" to 0xe4fb, "monetization_on" to 0xe263,
        "public" to 0xe80b, "download" to 0xf090, "tune" to 0xe429, "update" to 0xe923,
        "history" to 0xe8b3, "calculate" to 0xea5f, "savings" to 0xe2eb, "diamond" to 0xead5,
        "circle" to 0xef4a, "expand_more" to 0xe5cf, "refresh" to 0xe5d5, "open_in_new" to 0xe89e,
        "article" to 0xef42, "database" to 0xf20e, "palette" to 0xe40a, "touch_app" to 0xe913,
        "vibration" to 0xf2cb, "privacy_tip" to 0xf0dc, "delete" to 0xe92e, "verified" to 0xef76,
        "bolt" to 0xea0b, "south_east" to 0xf1e4, "north_east" to 0xf1e1, "east" to 0xf1df,
        "west" to 0xf1e6, "search" to 0xef7a, "filter_list" to 0xe152, "calendar_month" to 0xebcc,
        "today" to 0xe8df, "swap_vert" to 0xe8d5, "compare_arrows" to 0xe915, "paid" to 0xf041,
        "stacked_line_chart" to 0xf22b, "candlestick_chart" to 0xead4, "query_stats" to 0xe4fc,
        "arrow_forward" to 0xe5c8, "arrow_back" to 0xe5c4, "data_usage" to 0xeff2, "person" to 0xf0d3,
        "menu" to 0xe5d2, "more_vert" to 0xe5d4, "flag" to 0xf0c6, "language" to 0xea07,
        "timer" to 0xe425, "hourglass_empty" to 0xe88b, "cloud_sync" to 0xeb5a,
        "offline_bolt" to 0xe932, "cloud_download" to 0xe2c0, "fact_check" to 0xf0c5, "policy" to 0xea17,
        "star" to 0xe838, "star_border" to 0xe83a, "edit" to 0xe3c9, "widgets" to 0xe1bd,
        "get_app" to 0xe884, "upload" to 0xe2c6, "table_chart" to 0xe265, "numbers" to 0xe7b1
    )

    fun init(context: Context) {
        appContext = context.applicationContext
        typefaces.clear()
        systemTypefaces.clear()
        colorCache.clear()
        alphaCache.clear()
        iconFill = null
    }

    // tokens are assigned directly by the activity when the theme changes

    fun c(key: String): Int = colorCache.getOrPut(key) { Theme.color(tokens, key) }
    fun hex(key: String): String = tokens[key] ?: "#000000"

    fun dp(v: Float): Float = v * appContext.resources.displayMetrics.density
    fun dp(v: Int): Int = dp(v.toFloat()).toInt()
    /** Height that grows modestly with the user's font scale (capped at 1.5x). */
    fun scaledDp(v: Int): Int {
        val scale = appContext.resources.configuration.fontScale.coerceIn(1f, 1.5f)
        return dp((v * scale).toInt())
    }
    fun sp(v: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, appContext.resources.displayMetrics)

    fun typeface(weight: String): Typeface {
        val key = if (fonts.containsKey(weight)) weight else "regular"
        // Arabic glyphs are not in Plus Jakarta Sans; use Android's Arabic-capable system family.
        if (org.dzrate.app.core.Strings.isRtl) {
            return systemTypefaces.getOrPut(key) {
                try {
                    when (key) {
                        "medium" -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
                        "semibold", "bold", "extrabold" -> Typeface.create("sans-serif", Typeface.BOLD)
                        else -> Typeface.create("sans-serif", Typeface.NORMAL)
                    }
                } catch (_: Exception) {
                    Typeface.DEFAULT
                }
            }
        }
        return typefaces.getOrPut(key) {
            try {
                Typeface.createFromAsset(appContext.assets, fonts.getValue(key))
            } catch (_: Exception) {
                Typeface.DEFAULT
            }
        }
    }

    fun iconChar(name: String): String {
        val cp = ICONS[name] ?: return "\u25CF"
        return String(Character.toChars(cp))
    }

    private fun iconFont(): Typeface {
        iconFill?.let { return it }
        val tf = try {
            Typeface.createFromAsset(appContext.assets, "fonts/MaterialSymbolsRounded-Fill.ttf")
        } catch (_: Exception) {
            Typeface.DEFAULT
        }
        iconFill = tf
        return tf
    }

    fun assetIconFont(filled: Boolean): Typeface = iconFont()

    fun roundedBg(bg: Int, radiusDp: Float, stroke: Int? = null, strokeDp: Float = 1f): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp)
            setColor(bg)
            if (stroke != null) setStroke(dp(strokeDp).toInt().coerceAtLeast(1), stroke)
        }
    }

    fun applyRipple(view: View, rippleKey: String = "ripple", alpha: Float = 0.10f) {
        try {
            val cacheKey = "$rippleKey|$alpha"
            val color = alphaCache.getOrPut(cacheKey) {
                val base = c(rippleKey)
                val a = (alpha.coerceIn(0f, 1f) * 255f).toInt()
                Color.argb(a, Color.red(base), Color.green(base), Color.blue(base))
            }
            view.foreground = RippleDrawable(ColorStateList.valueOf(color), null, null)
        } catch (_: Exception) {
        }
    }

    @android.annotation.SuppressLint("InlinedApi")
    fun haptic(view: View, kind: String = "tap") {
        if (!hapticsEnabled) return
        val sdk = Build.VERSION.SDK_INT
        val const = when (kind) {
            "confirm" -> if (sdk >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY
            "long" -> HapticFeedbackConstants.LONG_PRESS
            "reject" -> if (sdk >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.VIRTUAL_KEY
            else -> HapticFeedbackConstants.KEYBOARD_TAP
        }
        try {
            view.performHapticFeedback(const)
        } catch (_: Exception) {
        }
    }

    // ------------------------------------------------------------ typography
    fun styleText(
        view: TextView, sizeSp: Float, weight: String = "regular",
        color: Int = c("text"), gravity: Int = Gravity.START
    ) {
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        view.typeface = typeface(weight)
        view.setTextColor(color)
        view.gravity = gravity
        view.includeFontPadding = false
        view.setLineSpacing(0f, 1.12f)
    }

    fun text(
        value: String, sizeSp: Float, weight: String = "regular",
        color: Int = c("text"), gravity: Int = Gravity.START
    ): TextView {
        val tv = TextView(appContext)
        tv.text = org.dzrate.app.core.Strings.t(value)
        styleText(tv, sizeSp, weight, color, gravity)
        return tv
    }

    private val MIRRORED_ICONS = setOf(
        "arrow_back", "arrow_forward", "chevron_left", "chevron_right",
        "east", "west", "send", "logout", "login", "reply", "undo", "redo"
    )

    fun icon(name: String, sizeDp: Float, color: Int, filled: Boolean = true): TextView {
        val tv = TextView(appContext)
        tv.text = iconChar(name)
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, dp(sizeDp))
        tv.typeface = iconFont()
        tv.setTextColor(color)
        tv.gravity = Gravity.CENTER
        tv.includeFontPadding = false
        if (org.dzrate.app.core.Strings.isRtl && name in MIRRORED_ICONS) tv.scaleX = -1f
        tv.layoutParams = LinearLayout.LayoutParams(dp(sizeDp).toInt(), dp(sizeDp).toInt())
        return tv
    }

    // ------------------------------------------------------------- layout
    fun lpMatchWrap(top: Int = 0, bottom: Int = 0): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = dp(top)
            bottomMargin = dp(bottom)
        }

    fun lpWrapWrap(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)

    fun lpWeight(weight: Float, width: Int = 0, height: Int = ViewGroup.LayoutParams.WRAP_CONTENT, marginEnd: Int = 0, marginStart: Int = 0): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(width, height, weight).apply {
            this.marginEnd = dp(marginEnd)
            this.marginStart = dp(marginStart)
        }

    fun addFull(parent: LinearLayout, child: View, top: Int = 0, bottom: Int = 0) {
        parent.addView(child, lpMatchWrap(top, bottom))
    }

    fun spacer(): View {
        val v = View(appContext)
        v.layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        return v
    }

    fun hbox(spacingDp: Int = 0, gravity: Int = Gravity.CENTER_VERTICAL): LinearLayout {
        return LinearLayout(appContext).apply {
            orientation = LinearLayout.HORIZONTAL
            this.gravity = gravity
            if (spacingDp > 0) {
                val s = dp(spacingDp)
                setOnHierarchyChangeListener(object : ViewGroup.OnHierarchyChangeListener {
                    override fun onChildViewAdded(parent: View?, child: View?) {
                        val lp = child?.layoutParams as? LinearLayout.LayoutParams ?: return
                        val p = parent as? ViewGroup ?: return
                        if (p.indexOfChild(child) > 0) lp.marginStart = s
                    }
                    override fun onChildViewRemoved(parent: View?, child: View?) {}
                })
            }
        }
    }

    fun vbox(spacingDp: Int = 0): LinearLayout = LinearLayout(appContext).apply {
        orientation = LinearLayout.VERTICAL
        if (spacingDp > 0) {
            val s = dp(spacingDp)
            setOnHierarchyChangeListener(object : ViewGroup.OnHierarchyChangeListener {
                override fun onChildViewAdded(parent: View?, child: View?) {
                    val lp = child?.layoutParams as? LinearLayout.LayoutParams ?: return
                    val p = parent as? ViewGroup ?: return
                    if (p.indexOfChild(child) > 0) lp.topMargin = s
                }
                override fun onChildViewRemoved(parent: View?, child: View?) {}
            })
        }
    }

    fun card(
        bgKey: String = "surface", strokeKey: String? = "border",
        radiusDp: Float = 18f, padH: Int = 14, padV: Int = 12
    ): LinearLayout {
        val ll = LinearLayout(appContext)
        ll.orientation = LinearLayout.VERTICAL
        ll.background = roundedBg(c(bgKey), radiusDp, strokeKey?.let { c(it) })
        ll.setPadding(dp(padH), dp(padV), dp(padH), dp(padV))
        return ll
    }

    fun separator(colorKey: String = "border"): View {
        val v = View(appContext)
        v.setBackgroundColor(c(colorKey))
        v.layoutParams = lpMatchWrap().apply { height = dp(1).coerceAtLeast(1) }
        return v
    }

    fun hseparator(colorKey: String = "border", top: Int = 0, bottom: Int = 0): View {
        val v = View(appContext)
        v.setBackgroundColor(c(colorKey))
        v.layoutParams = lpMatchWrap(top, bottom).apply { height = dp(1).coerceAtLeast(1) }
        return v
    }

    /** Fixed-height divider with margins; safe to add with addView(child) (no LP override). */
    fun divider(colorKey: String = "border", top: Int = 0, bottom: Int = 0): View {
        val v = View(appContext)
        v.setBackgroundColor(c(colorKey))
        v.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(1).coerceAtLeast(1)
        ).apply {
            topMargin = dp(top)
            bottomMargin = dp(bottom)
        }
        return v
    }

    // ------------------------------------------------------------- widgets
    fun pill(
        label: String, bgKey: String, fgKey: String,
        iconName: String? = null, sizeSp: Float = 10f, heightDp: Int = 24, padXDp: Int = 8,
        weight: String = "semibold"
    ): LinearLayout {
        val row = LinearLayout(appContext)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(dp(padXDp), 0, dp(padXDp), 0)
        row.background = roundedBg(c(bgKey), heightDp / 2f)
        row.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, dp(heightDp)
        )
        if (iconName != null) {
            val ic = icon(iconName, (sizeSp + 2).toFloat(), c(fgKey))
            ic.layoutParams = LinearLayout.LayoutParams(dp(13).toInt(), dp(13).toInt()).apply {
                marginEnd = dp(3)
            }
            row.addView(ic)
        }
        val tv = text(label, sizeSp, weight, c(fgKey))
        tv.isSingleLine = true
        row.addView(tv)
        return row
    }

    class PillView(val row: LinearLayout, val label: TextView, val iconView: TextView?) {
        fun setLabel(value: String) { label.text = value }
        fun setStyle(bgKey: String, fgKey: String) {
            row.background = roundedBg(c(bgKey), 12f)
            label.setTextColor(c(fgKey))
            iconView?.setTextColor(c(fgKey))
        }
    }

    fun changePill(changePct: Double?): LinearLayout {
        val dir = PresenterCompat.direction(changePct)
        val (bg, fg, ic) = when (dir) {
            "up" -> Triple("up_soft", "up", "arrow_upward")
            "down" -> Triple("down_soft", "down", "arrow_downward")
            else -> Triple("flat_soft", "flat", "remove")
        }
        val pctText = PresenterCompat.fmtPct(changePct)
        return pill(pctText, bg, fg, if (pctText == "—") "remove" else ic, 10f, 22, 7)
    }

    fun circleIcon(
        iconName: String, sizeDp: Int, bgKey: String, fgKey: String,
        radiusDp: Float = 10f, iconSizeDp: Float = sizeDp * 0.52f, filled: Boolean = true
    ): FrameLayout {
        val frame = FrameLayout(appContext)
        frame.background = roundedBg(c(bgKey), radiusDp)
        frame.layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        val ic = icon(iconName, iconSizeDp, c(fgKey), filled)
        val flp = FrameLayout.LayoutParams(dp(iconSizeDp).toInt(), dp(iconSizeDp).toInt())
        flp.gravity = Gravity.CENTER
        frame.addView(ic, flp)
        return frame
    }

    fun brandTile(sizeDp: Int = 42): FrameLayout {
        val frame = FrameLayout(appContext)
        frame.background = roundedBg(c("primary"), 13f)
        frame.layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        val ic = icon("currency_exchange", sizeDp * 0.52f, c("on_primary"))
        val flp = FrameLayout.LayoutParams(dp(sizeDp * 0.52f).toInt(), dp(sizeDp * 0.52f).toInt())
        flp.gravity = Gravity.CENTER
        frame.addView(ic, flp)
        return frame
    }

    class ActionButton(
        label: String, iconName: String?, style: String = "primary",
        heightDp: Int = 48, onClick: (() -> Unit)? = null
    ) : LinearLayout(appContext) {
        private val labelView: TextView
        private val iconView: TextView?
        private var styleName = style
        var onClick: (() -> Unit)? = onClick
        private var enabled = true

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(4), dp(12), dp(4))
            // Interactive controls keep a >=48dp touch target and can still grow
            // vertically when the user increases the system font scale.
            minimumHeight = dp(maxOf(heightDp, 48))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            iconView = if (iconName != null) {
                icon(iconName, 16f, c("on_primary")).also {
                    it.layoutParams = LinearLayout.LayoutParams(dp(16), dp(16)).apply {
                        marginEnd = dp(6)
                    }
                    addView(it)
                }
            } else null
            labelView = text(label, 12.5f, "bold", c("on_primary"), Gravity.CENTER)
            addView(labelView)
            isClickable = true
            isFocusable = true
            applyStyle()
            setOnClickListener {
                if (!enabled) return@setOnClickListener
                haptic(it)
                onClick?.invoke()
            }
        }

        fun setLabel(v: String) { labelView.text = tr(v) }
        fun setIconName(name: String) {
            iconView?.text = iconChar(name)
        }
        fun setEnabledState(enabled: Boolean) {
            this.enabled = enabled
            isEnabled = enabled
            alpha = if (enabled) 1f else 0.55f
        }
        fun setStyle(style: String) {
            styleName = style
            applyStyle()
        }
        private fun applyStyle() {
            val (bg, fg) = when (styleName) {
                "primary" -> c("primary") to c("on_primary")
                "tonal" -> c("primary_soft") to c("on_primary_soft")
                "outline" -> c("surface") to c("text")
                "ghost" -> Color.TRANSPARENT to c("text2")
                "danger" -> c("error_soft") to c("error_text")
                else -> c("primary") to c("on_primary")
            }
            background = roundedBg(bg, 12f, if (styleName == "outline") c("border") else null)
            labelView.setTextColor(fg)
            iconView?.setTextColor(fg)
            applyRipple(this)
        }
    }

    fun softButton(
        label: String, iconName: String? = null, style: String = "primary",
        heightDp: Int = 48, onClick: () -> Unit
    ): ActionButton = ActionButton(label, iconName, style, heightDp, onClick)

    fun iconButton(
        iconName: String, card: Boolean = true, sizeDp: Int = 48,
        contentDesc: String? = null, onClick: () -> Unit
    ): FrameLayout {
        val safeSize = maxOf(sizeDp, 48)
        val frame = FrameLayout(appContext)
        frame.contentDescription = contentDesc ?: tr(iconName.replace('_', ' '))
        frame.layoutParams = LinearLayout.LayoutParams(dp(safeSize), dp(safeSize))
        frame.minimumWidth = dp(48)
        frame.minimumHeight = dp(48)
        frame.background = roundedBg(if (card) c("surface") else Color.TRANSPARENT, 12f, if (card) c("border") else null)
        val ic = icon(iconName, 20f, c("text"))
        val flp = FrameLayout.LayoutParams(dp(20), dp(20))
        flp.gravity = Gravity.CENTER
        frame.addView(ic, flp)
        frame.isClickable = true
        frame.isFocusable = true
        applyRipple(frame)
        frame.setOnClickListener {
            haptic(it)
            onClick()
        }
        return frame
    }

    fun topBar(
        title: String, subtitle: String, leading: View? = null,
        actions: List<View> = emptyList()
    ): LinearLayout {
        val bar = LinearLayout(appContext)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setPadding(dp(16), dp(10), dp(16), dp(8))
        if (leading != null) {
            bar.addView(leading)
        }
        val col = LinearLayout(appContext)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(if (leading != null) dp(10) else 0, 0, 0, 0)
        val titleTv = text(title, 20f, "extrabold", c("text"))
        titleTv.isSingleLine = true
        val subTv = text(subtitle, 11f, "medium", c("text2"))
        subTv.isSingleLine = true
        subTv.ellipsize = TextUtils.TruncateAt.END
        subTv.setPadding(0, dp(2), 0, 0)
        col.addView(titleTv)
        col.addView(subTv)
        bar.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        for (action in actions) {
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(8) }
            bar.addView(action, lp)
        }
        return bar
    }

    fun sectionHeader(title: String, caption: String? = null): LinearLayout {
        val row = LinearLayout(appContext)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.BOTTOM
        row.setPadding(dp(2), dp(4), dp(2), 0)
        row.addView(text(title, 13f, "bold", c("text")), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (!caption.isNullOrEmpty()) {
            row.addView(text(caption, 10f, "medium", c("text3"), Gravity.END))
        }
        return row
    }

    fun notice(
        kind: String, title: String? = null, body: String = "",
        iconName: String? = null, actionText: String? = null,
        onAction: (() -> Unit)? = null, onClick: (() -> Unit)? = null
    ): LinearLayout {
        val (bg, fg) = when (kind) {
            "error" -> "error_soft" to "error_text"
            "warning" -> "warning_soft" to "warning_text"
            "gold" -> "gold_soft" to "on_gold_soft"
            "primary" -> "primary_soft" to "on_primary_soft"
            else -> "surface_alt" to "text2"
        }
        val row = LinearLayout(appContext)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(dp(12), dp(10), dp(12), dp(10))
        row.background = roundedBg(c(bg), 14f)
        val ic = icon(
            iconName ?: when (kind) {
                "error" -> "error"
                "warning" -> "warning"
                "gold" -> "bolt"
                else -> "info"
            }, 18f, c(fg)
        )
        row.addView(ic)
        val col = LinearLayout(appContext)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(10), 0, dp(6), 0)
        if (!title.isNullOrEmpty()) {
            col.addView(text(title, 12.5f, "bold", c(fg)))
        }
        val bodyTv = text(body, if (title.isNullOrEmpty()) 10.8f else 11f, "medium", if (title.isNullOrEmpty()) c("text2") else c(fg))
        bodyTv.setLineSpacing(dp(2f), 1.15f)
        col.addView(bodyTv)
        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (actionText != null && onAction != null) {
            val btn = softButton(actionText, style = "outline", heightDp = 48, onClick = onAction)
            row.addView(btn)
        }
        if (onClick != null) {
            row.isClickable = true
            applyRipple(row)
            row.setOnClickListener {
                haptic(it)
                onClick()
            }
        }
        return row
    }

    fun emptyState(
        iconName: String, title: String, body: String,
        buttonText: String, onButton: () -> Unit
    ): LinearLayout {
        val col = LinearLayout(appContext)
        col.orientation = LinearLayout.VERTICAL
        col.gravity = Gravity.CENTER_HORIZONTAL
        col.setPadding(dp(24), dp(34), dp(24), dp(30))
        col.background = roundedBg(c("surface"), 18f, c("border"))
        val circle = circleIcon(iconName, 56, "primary_soft", "primary", 18f, 28f)
        col.addView(circle)
        val titleTv = text(title, 16f, "bold", c("text"), Gravity.CENTER)
        titleTv.setPadding(0, dp(14), 0, 0)
        col.addView(titleTv)
        val bodyTv = text(body, 11.5f, "regular", c("text2"), Gravity.CENTER)
        bodyTv.setLineSpacing(dp(2f), 1.2f)
        bodyTv.setPadding(dp(4), dp(8), dp(4), dp(16))
        col.addView(bodyTv)
        col.addView(softButton(buttonText, iconName = iconName, style = "primary", heightDp = 48, onClick = onButton))
        return col
    }

    fun scrollView(content: LinearLayout, paddingH: Int = 16, paddingTop: Int = 6, paddingBottom: Int = 24): ScrollView {
        val scroll = ScrollView(appContext)
        scroll.isFillViewport = true
        scroll.overScrollMode = View.OVER_SCROLL_NEVER
        scroll.isVerticalScrollBarEnabled = false
        content.setPadding(dp(paddingH), dp(paddingTop), dp(paddingH), dp(paddingBottom))
        scroll.addView(content, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return scroll
    }

    fun horizontalScroll(content: LinearLayout, heightDp: Int = 44, paddingH: Int = 16): ScrollView {
        val scroll = ScrollView(appContext)
        scroll.isHorizontalScrollBarEnabled = false
        scroll.overScrollMode = View.OVER_SCROLL_NEVER
        scroll.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(heightDp)
        )
        content.setPadding(dp(paddingH), dp(4), dp(paddingH), dp(4))
        scroll.addView(content, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
        return scroll
    }

    fun statCell(caption: String, value: String, valueColor: Int = c("text"), valueSizeSp: Float = 12.5f): LinearLayout {
        val col = LinearLayout(appContext)
        col.orientation = LinearLayout.VERTICAL
        val cap = text(caption, 9f, "semibold", c("text3"))
        val valTv = text(value, valueSizeSp, "bold", valueColor)
        valTv.isSingleLine = true
        valTv.setPadding(0, dp(2), 0, 0)
        col.addView(cap)
        col.addView(valTv)
        return col
    }

    fun scrollToTop(scroll: ScrollView) {
        scroll.post { scroll.scrollTo(0, 0) }
    }

    // ------------------------------------------------------------- toggles
    class ToggleSwitch(context: Context, initiallyChecked: Boolean = false) : View(context) {
        var checked: Boolean = initiallyChecked
            private set
        var onChanged: ((Boolean) -> Unit)? = null
        var disabled: Boolean = false
        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val trackRect = RectF()

        init {
            isClickable = true
            isFocusable = true
            setPadding(0, 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            minimumWidth = dp(48)
            minimumHeight = dp(48)
            setOnClickListener {
                if (disabled) return@setOnClickListener
                setChecked(!checked, notify = true)
                haptic(it, "tap")
            }
        }

        fun setChecked(value: Boolean, notify: Boolean = false) {
            if (checked == value) return
            checked = value
            invalidate()
            if (notify) onChanged?.invoke(checked)
        }

        override fun setEnabled(enabled: Boolean) {
            super.setEnabled(enabled)
            alpha = if (enabled) 1f else 0.45f
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            setMeasuredDimension(dp(48).toInt(), dp(48).toInt())
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val trackW = dp(42f)
            val trackH = dp(24f)
            val left = (w - trackW) / 2f
            val top = (h - trackH) / 2f
            trackPaint.style = Paint.Style.FILL
            trackPaint.color = if (checked) c("primary") else c("border_strong")
            trackRect.set(left, top, left + trackW, top + trackH)
            canvas.drawRoundRect(trackRect, trackH / 2f, trackH / 2f, trackPaint)
            val pad = dp(3f)
            val radius = (trackH - pad * 2) / 2f
            val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
            val cx = if (checked != rtl) left + trackW - pad - radius else left + pad + radius
            thumbPaint.style = Paint.Style.FILL
            thumbPaint.strokeWidth = 0f
            thumbPaint.color = if (checked) c("on_primary") else c("surface")
            canvas.drawCircle(cx, h / 2f, radius, thumbPaint)
            if (!checked) {
                thumbPaint.style = Paint.Style.STROKE
                thumbPaint.strokeWidth = dp(1f)
                thumbPaint.color = c("border")
                canvas.drawCircle(cx, h / 2f, radius, thumbPaint)
            }
        }
    }

    // ------------------------------------------------------- segmented control
    class SegmentedControl(
        private val options: List<SegOption>,
        selectedKey: String,
        heightDp: Int = 48,
        private val onSelect: ((String) -> Unit)? = null
    ) : LinearLayout(appContext) {
        var selected: String = selectedKey
            private set
        private val cells = LinkedHashMap<String, LinearLayout>()
        private val labels = LinkedHashMap<String, TextView>()
        private val icons = LinkedHashMap<String, TextView>()

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(3), dp(3), dp(3), dp(3))
            minimumHeight = dp(maxOf(heightDp, 48))
            background = roundedBg(c("sunken"), 12f, c("border"))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            for (opt in options) {
                val cell = LinearLayout(appContext)
                cell.orientation = HORIZONTAL
                cell.gravity = Gravity.CENTER
                cell.setPadding(dp(4), dp(4), dp(4), dp(4))
                cell.minimumHeight = dp(42)
                cell.contentDescription = tr(opt.label)
                if (opt.iconName != null) {
                    val ic = icon(opt.iconName, 14f, c("text2"))
                    ic.layoutParams = LinearLayout.LayoutParams(dp(14), dp(14)).apply { marginEnd = dp(4) }
                    cell.addView(ic)
                    icons[opt.key] = ic
                }
                val tv = text(opt.label, 11.5f, "semibold", c("text2"), Gravity.CENTER)
                cell.addView(tv)
                labels[opt.key] = tv
                cells[opt.key] = cell
                addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                cell.isClickable = true
                cell.isFocusable = true
                cell.setOnClickListener {
                    select(opt.key, notify = true)
                    haptic(it, "tap")
                }
            }
            render()
        }

        fun select(key: String, notify: Boolean = false) {
            if (key == selected) return
            selected = key
            render()
            if (notify) onSelect?.invoke(key)
        }

        private fun render() {
            for ((key, cell) in cells) {
                val active = key == selected
                cell.background = if (active) {
                    roundedBg(c("surface"), 9f, c("border"))
                } else null
                labels[key]?.setTextColor(if (active) c("primary") else c("text2"))
                icons[key]?.setTextColor(if (active) c("primary") else c("text2"))
            }
        }
    }

    // ----------------------------------------------------------- progress
    class ProgressLine(context: Context) : View(context) {
        private var animator: ValueAnimator? = null
        private var phase = 0f
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        var running: Boolean = false
            private set

        init {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3).coerceAtLeast(1))
            setWillNotDraw(false)
        }

        fun start() {
            if (running) return
            running = true
            visibility = VISIBLE
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 1100
                repeatCount = ValueAnimator.INFINITE
                addUpdateListener {
                    phase = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        fun stop() {
            running = false
            animator?.cancel()
            animator = null
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (!running) return
            val w = width.toFloat()
            val h = height.toFloat()
            val seg = w * 0.38f
            val x = (w + seg) * phase - seg
            paint.color = c("primary")
            canvas.drawRect(x, 0f, x + seg, h, paint)
        }
    }
}

/** Small indirection so Ui can call Presenter without import ambiguity. */
object PresenterCompat {
    fun direction(v: Double?): String = org.dzrate.app.core.Presenter.direction(v)
    fun fmtPct(v: Double?): String = org.dzrate.app.core.Presenter.fmtPct(v)
    fun fmtRate(v: Double?, digits: Int = 2): String = org.dzrate.app.core.Presenter.fmtRate(v, digits)
    fun fmtInt(v: Double?): String = org.dzrate.app.core.Presenter.fmtInt(v)
    fun fmtCompact(v: Double?): String = org.dzrate.app.core.Presenter.fmtCompact(v)
    fun friendlyDay(v: String?): String = org.dzrate.app.core.Presenter.friendlyDay(v)
    fun shortDay(v: String?): String = org.dzrate.app.core.Presenter.shortDay(v)
    fun relativeTime(v: String?): String = org.dzrate.app.core.Presenter.relativeTime(v)
    fun thresholds(cfg: Map<String, Any?>?): Double = org.dzrate.app.core.Presenter.thresholds(cfg)
    fun fmtG(v: Any?): String = org.dzrate.app.core.Presenter.fmtG(v)
}

/**
 * Lightweight wrapping chip row: shows every asset without hidden horizontal
 * scrolling. Wrap measurement is direction-neutral; layout mirrors child order
 * and x positions in RTL locales.
 */
class FlowLayout(context: Context, spacingDp: Float = 6f) : ViewGroup(context) {
    private val spacing = Ui.dp(spacingDp).toInt().coerceAtLeast(0)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val widthMode = MeasureSpec.getMode(widthMeasureSpec)
        val widthSize = MeasureSpec.getSize(widthMeasureSpec)
        val avail = if (widthMode == MeasureSpec.UNSPECIFIED) Int.MAX_VALUE
        else (widthSize - paddingLeft - paddingRight).coerceAtLeast(0)
        var x = 0
        var y = 0
        var rowH = 0
        var maxW = 0
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.visibility == GONE) continue
            val lp = child.layoutParams
            val cwSpec = if (lp.width > 0) MeasureSpec.makeMeasureSpec(lp.width, MeasureSpec.EXACTLY)
            else MeasureSpec.makeMeasureSpec(avail, MeasureSpec.AT_MOST)
            val chSpec = if (lp.height > 0) MeasureSpec.makeMeasureSpec(lp.height, MeasureSpec.EXACTLY)
            else MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            child.measure(cwSpec, chSpec)
            val cw = child.measuredWidth
            val ch = child.measuredHeight
            if (x > 0 && x + cw > avail) {
                x = 0
                y += rowH + spacing
                rowH = 0
            }
            x += cw + spacing
            if (x - spacing > maxW) maxW = x - spacing
            if (ch > rowH) rowH = ch
        }
        val contentH = if (rowH == 0 && y == 0) 0 else y + rowH
        val measuredW = when (widthMode) {
            MeasureSpec.EXACTLY -> widthSize
            MeasureSpec.AT_MOST -> minOf(maxW + paddingLeft + paddingRight, widthSize)
            else -> maxW + paddingLeft + paddingRight
        }
        val measuredH = resolveSize(contentH + paddingTop + paddingBottom, heightMeasureSpec)
        setMeasuredDimension(measuredW, measuredH)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val avail = (r - l - paddingLeft - paddingRight).coerceAtLeast(0)
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val start = if (rtl) r - paddingRight else l + paddingLeft
        var x = 0
        var y = paddingTop
        var rowH = 0
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.visibility == GONE) continue
            val cw = child.measuredWidth
            val ch = child.measuredHeight
            if (x > 0 && x + cw > avail) {
                x = 0
                y += rowH + spacing
                rowH = 0
            }
            if (rtl) {
                child.layout(start - x - cw, y, start - x, y + ch)
            } else {
                child.layout(start + x, y, start + x + cw, y + ch)
            }
            x += cw + spacing
            if (ch > rowH) rowH = ch
        }
    }
}
