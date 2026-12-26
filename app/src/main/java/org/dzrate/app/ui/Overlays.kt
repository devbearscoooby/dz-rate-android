package org.dzrate.app.ui

import android.content.Context
import android.graphics.Color
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Small dark toast used for confirmations and errors. */
class ToastView(context: Context, text: String, iconName: String?) : LinearLayout(context) {
    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(Ui.dp(16), Ui.dp(8), Ui.dp(16), Ui.dp(8))
        background = Ui.roundedBg(Ui.c("chart_tooltip_bg"), 14f)
        minimumHeight = Ui.dp(44)
        layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        ).apply { bottomMargin = Ui.dp(80) }
        val fg = Ui.c("chart_tooltip_fg")
        if (!iconName.isNullOrEmpty()) {
            val ic = Ui.icon(iconName, 18f, fg)
            ic.layoutParams = LinearLayout.LayoutParams(Ui.dp(18), Ui.dp(18)).apply {
                marginEnd = Ui.dp(8)
            }
            addView(ic)
        }
        val tv = Ui.text(text, 12f, "semibold", fg)
        tv.isSingleLine = true
        tv.ellipsize = TextUtils.TruncateAt.END
        tv.maxWidth = Ui.dp(280)
        addView(tv)
    }
}

/** Modal bottom sheet with a grid of options. */
class ChoiceSheet(
    context: Context,
    title: String,
    options: List<Pair<String, String>>,
    selected: String?,
    columns: Int,
    caption: String?,
    private val onSelect: (String) -> Unit,
    private val onClose: () -> Unit
) : FrameLayout(context) {
    private val panel: LinearLayout
    private var closing = false

    init {
        layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        )
        isClickable = true

        val scrim = View(context)
        scrim.setBackgroundColor(Color.argb(115, 0, 0, 0))
        scrim.isClickable = true
        scrim.setOnClickListener { close() }
        addView(scrim, LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        scrim.alpha = 0f
        scrim.animate().alpha(1f).setDuration(180).start()

        panel = Ui.card("surface", "border", 24f, 18, 12)
        panel.isClickable = true
        val panelLp = LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.BOTTOM
            marginStart = Ui.dp(8)
            marginEnd = Ui.dp(8)
            bottomMargin = Ui.dp(12)
        }
        addView(panel, panelLp)

        val handle = View(context)
        handle.background = Ui.roundedBg(Ui.c("border_strong"), 2f)
        panel.addView(handle, LinearLayout.LayoutParams(Ui.dp(38), Ui.dp(4)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = Ui.dp(8)
        })

        val titleTv = Ui.text(title, 17f, "bold", Ui.c("text"))
        titleTv.isSingleLine = true
        panel.addView(titleTv, Ui.lpMatchWrap(bottom = 4))

        if (!caption.isNullOrEmpty()) {
            val cap = Ui.text(caption, 11f, "regular", Ui.c("text3"))
            panel.addView(cap, Ui.lpMatchWrap(bottom = 4))
        }

        val grid = GridLayout(context)
        grid.columnCount = maxOf(1, columns)

        for ((key, label) in options) {
            val isSelected = key == selected
            val cell = LinearLayout(context)
            cell.orientation = LinearLayout.HORIZONTAL
            cell.gravity = Gravity.CENTER
            cell.setPadding(Ui.dp(4), 0, Ui.dp(4), 0)
            cell.background = Ui.roundedBg(
                Ui.c(if (isSelected) "primary_soft" else "surface_alt"), 14f,
                Ui.c(if (isSelected) "primary" else "border")
            )
            val lab = Ui.text(
                label, 13.5f, "semibold",
                Ui.c(if (isSelected) "on_primary_soft" else "text"), Gravity.CENTER
            )
            lab.isSingleLine = true
            cell.addView(lab)
            cell.isClickable = true
            cell.isFocusable = true
            Ui.applyRipple(cell)
            cell.setOnClickListener {
                Ui.haptic(it, "tap")
                choose(key)
            }
            val glp = GridLayout.LayoutParams().apply {
                width = 0
                height = Ui.dp(48)
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                setMargins(Ui.dp(4), Ui.dp(4), Ui.dp(4), Ui.dp(4))
            }
            grid.addView(cell, glp)
        }

        // Large currency lists (150+ world currencies) must stay scrollable and
        // never push the sheet past the top of the screen.
        val gridCols = maxOf(1, columns)
        val rows = (options.size + gridCols - 1) / gridCols
        val maxGridHeight = (context.resources.displayMetrics.heightPixels * 0.56f).toInt()
        val gridHeight = minOf(rows * Ui.dp(54), maxGridHeight).coerceAtLeast(Ui.dp(46))
        val gridScroll = ScrollView(context)
        gridScroll.isVerticalScrollBarEnabled = false
        gridScroll.clipToPadding = false
        gridScroll.addView(
            grid,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        panel.addView(
            gridScroll,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, gridHeight).apply {
                topMargin = Ui.dp(4)
            }
        )

        panel.translationY = Ui.dp(48).toFloat()
        panel.alpha = 0f
        panel.post {
            if (!closing) {
                panel.animate().translationY(0f).alpha(1f).setDuration(220).start()
            }
        }
    }

    private fun choose(key: String) {
        if (closing) return
        close { onSelect(key) }
    }

    fun close(then: (() -> Unit)? = null) {
        if (closing) return
        closing = true
        panel.animate()
            .translationY(Ui.dp(40).toFloat())
            .alpha(0f)
            .setDuration(150)
            .withEndAction {
                onClose()
                then?.invoke()
            }
            .start()
    }
}
