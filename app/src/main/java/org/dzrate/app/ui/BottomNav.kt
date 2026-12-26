package org.dzrate.app.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

data class NavEntry(val key: String, val label: String, val iconName: String)

/** Bottom navigation bar with pill-highlighted icon items. */
class BottomNav(context: Context, items: List<NavEntry>, private val onSelect: (String) -> Unit) :
    LinearLayout(context) {

    private val navItems = LinkedHashMap<String, NavItem>()

    init {
        orientation = VERTICAL
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(66)
        ).apply { height = Ui.dp(66) }
        setBackgroundColor(Ui.c("nav_bar"))

        val line = View(context)
        line.setBackgroundColor(Ui.c("border"))
        addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(1).coerceAtLeast(1)))

        val row = LinearLayout(context)
        row.orientation = HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        for (entry in items) {
            val item = NavItem(context, entry) { onSelect(entry.key) }
            navItems[entry.key] = item
            row.addView(item, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        }
    }

    fun setActive(key: String, animate: Boolean = true) {
        for ((k, item) in navItems) item.setActive(k == key, animate)
    }
}

class NavItem(
    context: Context,
    entry: NavEntry,
    private val onClick: () -> Unit
) : LinearLayout(context) {
    private val iconView: TextView
    private val labelView: TextView
    private val pill: FrameLayout
    private var active = false

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        isClickable = true
        isFocusable = true
        contentDescription = entry.label
        Ui.applyRipple(this)

        pill = FrameLayout(context)
        val pillLp = LinearLayout.LayoutParams(Ui.dp(56), Ui.dp(30)).apply {
            topMargin = Ui.dp(6)
        }
        addView(pill, pillLp)

        iconView = Ui.icon(entry.iconName, 23f, Ui.c("nav_inactive"), filled = false)
        val iconLp = FrameLayout.LayoutParams(Ui.dp(23), Ui.dp(23))
        iconLp.gravity = Gravity.CENTER
        pill.addView(iconView, iconLp)

        labelView = Ui.text(entry.label, 10.5f, "medium", Ui.c("nav_inactive"), Gravity.CENTER)
        labelView.isSingleLine = true
        addView(labelView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Ui.dp(2) })

        setOnClickListener {
            Ui.haptic(it, "tap")
            onClick()
        }
    }

    fun setActive(active: Boolean, animate: Boolean = true) {
        this.active = active
        isSelected = active
        pill.background = if (active) Ui.roundedBg(Ui.c("primary_soft"), 15f) else null
        iconView.typeface = if (active) {
            Ui.assetIconFont(true)
        } else {
            Ui.assetIconFont(false)
        }
        val color = Ui.c(if (active) "primary" else "nav_inactive")
        iconView.setTextColor(color)
        labelView.setTextColor(color)
        labelView.typeface = Ui.typeface(if (active) "semibold" else "medium")
        if (animate && width > 0) {
            pill.alpha = 0.4f
            labelView.alpha = 0.7f
            pill.animate().alpha(1f).setDuration(160).start()
            labelView.animate().alpha(1f).setDuration(160).start()
        } else {
            pill.alpha = 1f
            labelView.alpha = 1f
        }
    }
}
