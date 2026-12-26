package org.dzrate.app.ui

import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import org.dzrate.app.MainActivity
import org.dzrate.app.core.Const
import org.dzrate.app.core.Logic
import org.dzrate.app.core.Presenter
import java.util.Locale

class AlertsScreen(private val app: MainActivity) {
    val view: android.view.View

    private val thresholdInput: android.widget.EditText
    private val saveBtn: Ui.ActionButton
    private val saveStatus: TextView
    private val trigPill: LinearLayout
    private val trigLabel: TextView
    private val trigHolder: LinearLayout
    private val levelsHolder: LinearLayout
    private val levelForm: LinearLayout
    private val levelAssetBtn: TextView
    private val levelValueInput: EditText
    private val levelStatus: TextView
    private var levelKindControl: Ui.SegmentedControl
    private var formKind: String = "above"
    private var formAssetKey: String = "EUR"
    private var levelFormOpen: Boolean = false
    private var editingLevel: Pair<String, String>? = null

    init {
        val root = LinearLayout(app)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Ui.c("bg"))
        val shareBtn = Ui.iconButton("share", contentDesc = tr("Share")) { onShare() }
        root.addView(
            Ui.topBar("Alerts", "Daily moves & thresholds", actions = listOf(shareBtn)),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )

        val content = LinearLayout(app)
        content.orientation = LinearLayout.VERTICAL
        val scroll = Ui.scrollView(content, 16, 6, 24)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        view = root

        // ------------------------------------------------- threshold card
        val edit = Ui.card("surface", "border", 18f, 16, 14).apply {
            orientation = LinearLayout.VERTICAL
        }
        edit.addView(Ui.text("Daily move threshold", 15f, "bold", Ui.c("text")), Ui.lpMatchWrap(bottom = 6))
        val body = Ui.text(
            "Flag a currency or gold when its daily move is at least this percent.",
            11.5f, "regular", Ui.c("text2")
        )
        body.setLineSpacing(Ui.dp(1f), 1.15f)
        edit.addView(body, Ui.lpMatchWrap(bottom = 8))

        val field = LinearLayout(app)
        field.orientation = LinearLayout.HORIZONTAL
        field.gravity = Gravity.CENTER_VERTICAL
        field.setPadding(Ui.dp(12), 0, Ui.dp(8), 0)
        field.background = Ui.roundedBg(Ui.c("surface_alt"), 14f, Ui.c("border"))
        thresholdInput = android.widget.EditText(app)
        thresholdInput.setText("1.5")
        thresholdInput.hint = "1.5"
        thresholdInput.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 21f)
        thresholdInput.typeface = Ui.typeface("extrabold")
        thresholdInput.setTextColor(Ui.c("text"))
        thresholdInput.setHintTextColor(Ui.c("text3"))
        thresholdInput.inputType = android.text.InputType.TYPE_CLASS_NUMBER or
            android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
        thresholdInput.isSingleLine = true
        thresholdInput.background = null
        thresholdInput.gravity = Gravity.END or Gravity.CENTER_VERTICAL
        thresholdInput.setPadding(Ui.dp(4), 0, Ui.dp(8), 0)
        thresholdInput.includeFontPadding = false
        field.addView(thresholdInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        val pct = Ui.text("%", 16f, "bold", Ui.c("text3"), Gravity.CENTER)
        field.addView(pct, LinearLayout.LayoutParams(Ui.dp(22), ViewGroup.LayoutParams.WRAP_CONTENT))
        edit.addView(field, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.scaledDp(52)))

        val presets = FlowLayout(app, 6f)
        for (value in listOf("1", "1.5", "2", "3")) {
            val btn = Ui.softButton("$value%", style = "ghost", heightDp = 48) {
                thresholdInput.setText(value)
                onSave()
            }
            presets.addView(btn)
        }
        edit.addView(presets, Ui.lpMatchWrap(top = 10))

        saveBtn = Ui.softButton("Save threshold", "check", "primary", 48) { onSave() }
        saveBtn.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        edit.addView(saveBtn, Ui.lpMatchWrap(top = 10))

        saveStatus = Ui.text("", 11f, "medium", Ui.c("down"))
        saveStatus.setLineSpacing(Ui.dp(1f), 1.15f)
        edit.addView(saveStatus, Ui.lpMatchWrap(top = 8))
        content.addView(edit, Ui.lpMatchWrap(bottom = 12))

        // ------------------------------------------------ triggered card
        val trig = Ui.card("surface", "border", 18f, 16, 14).apply {
            orientation = LinearLayout.VERTICAL
        }
        val thead = Ui.hbox(6)
        thead.addView(
            Ui.text("Currently triggered", 15f, "bold", Ui.c("text")),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        trigPill = LinearLayout(app)
        trigPill.orientation = LinearLayout.HORIZONTAL
        trigPill.gravity = Gravity.CENTER_VERTICAL
        trigPill.setPadding(Ui.dp(8), 0, Ui.dp(8), 0)
        trigPill.background = Ui.roundedBg(Ui.c("down_soft"), 11f)
        trigLabel = Ui.text("quiet", 9.5f, "semibold", Ui.c("down"))
        trigLabel.isSingleLine = true
        trigPill.addView(trigLabel)
        thead.addView(trigPill, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(22)
        ))
        trig.addView(thead, Ui.lpMatchWrap(bottom = 8))
        trigHolder = Ui.vbox(6)
        trig.addView(trigHolder, Ui.lpMatchWrap())
        content.addView(trig, Ui.lpMatchWrap(bottom = 12))

        // --------------------------------------------------- levels card
        val levels = Ui.card("surface", "border", 18f, 16, 14).apply {
            orientation = LinearLayout.VERTICAL
        }
        val lhead = Ui.hbox(6)
        lhead.addView(
            Ui.text("Absolute levels", 15f, "bold", Ui.c("text")),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        lhead.addView(
            Ui.text("Saved locally", 10f, "medium", Ui.c("text3"), Gravity.END)
        )
        levels.addView(lhead, Ui.lpMatchWrap(bottom = 8))
        levelsHolder = Ui.vbox(6)
        levels.addView(levelsHolder, Ui.lpMatchWrap())

        // Inline add/edit form for absolute levels.
        levelForm = LinearLayout(app)
        levelForm.orientation = LinearLayout.VERTICAL
        levelForm.background = Ui.roundedBg(Ui.c("surface_alt"), 14f, Ui.c("border"))
        levelForm.setPadding(Ui.dp(12), Ui.dp(10), Ui.dp(12), Ui.dp(10))
        levelForm.visibility = View.GONE
        val fRow = LinearLayout(app)
        fRow.orientation = LinearLayout.HORIZONTAL
        fRow.gravity = Gravity.CENTER_VERTICAL
        levelAssetBtn = Ui.text("EUR", 12.5f, "bold", Ui.c("on_primary_soft"), Gravity.CENTER)
        levelAssetBtn.setPadding(Ui.dp(12), Ui.dp(8), Ui.dp(12), Ui.dp(8))
        levelAssetBtn.minimumWidth = Ui.dp(48)
        levelAssetBtn.minimumHeight = Ui.dp(48)
        levelAssetBtn.background = Ui.roundedBg(Ui.c("primary_soft"), 11f)
        levelAssetBtn.isClickable = true
        levelAssetBtn.isFocusable = true
        levelAssetBtn.contentDescription = tr("Asset")
        fRow.addView(levelAssetBtn, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        levelKindControl = Ui.SegmentedControl(
            listOf(
                SegOption("above", "Higher"),
                SegOption("below", "Lower")
            ),
            formKind, 48
        ) { key ->
            formKind = key
        }
        fRow.addView(levelKindControl, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = Ui.dp(8)
        })
        levelForm.addView(fRow, Ui.lpMatchWrap())
        val valueLabel = Ui.text("Value (DZD)", 10f, "semibold", Ui.c("text3"))
        levelForm.addView(valueLabel, Ui.lpMatchWrap(top = 8, bottom = 4))
        levelValueInput = EditText(app)
        levelValueInput.hint = "300"
        levelValueInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        levelValueInput.typeface = Ui.typeface("bold")
        levelValueInput.setTextColor(Ui.c("text"))
        levelValueInput.setHintTextColor(Ui.c("text3"))
        levelValueInput.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        levelValueInput.isSingleLine = true
        levelValueInput.background = Ui.roundedBg(Ui.c("surface"), 12f, Ui.c("border"))
        levelValueInput.setPadding(Ui.dp(10), Ui.dp(8), Ui.dp(10), Ui.dp(8))
        levelValueInput.minimumHeight = Ui.dp(48)
        levelForm.addView(levelValueInput, Ui.lpMatchWrap())
        levelStatus = Ui.text("", 10.5f, "medium", Ui.c("error_text"))
        levelStatus.visibility = View.GONE
        levelForm.addView(levelStatus, Ui.lpMatchWrap(top = 4))
        val fActions = FlowLayout(app, 8f)
        fActions.addView(Ui.softButton("Save", "check", "primary", 48) { saveLevelForm() })
        fActions.addView(Ui.softButton("Cancel", style = "outline", heightDp = 48) {
            closeLevelForm()
        })
        levelForm.addView(fActions, Ui.lpMatchWrap(top = 8))
        levels.addView(levelForm, Ui.lpMatchWrap(top = 8))

        val addBtn = Ui.softButton("Add level", "add", "tonal", 48) {
            editingLevel = null
            formAssetKey = "EUR"
            formKind = "above"
            levelValueInput.setText("")
            openLevelForm()
        }
        levels.addView(addBtn, Ui.lpMatchWrap(top = 8))
        content.addView(levels, Ui.lpMatchWrap(bottom = 12))

        content.addView(
            Ui.notice(
                "quiet", iconName = "notifications",
                body = "Alerts are evaluated after every sync and highlighted on the Market tab. " +
                    "You can enable Android notifications in Settings."
            ),
            Ui.lpMatchWrap(bottom = 12)
        )
        refresh()
    }

    fun refresh() {
        val cfg = app.alertsCfg
        val threshold = Presenter.thresholds(cfg, 1.5)
        thresholdInput.setText(Presenter.fmtG(threshold))

        val alerts = app.data.alerts
        trigHolder.removeAllViews()
        if (alerts.isNotEmpty()) {
            setTrigPill(tr("%d active", alerts.size), "gold_soft", "on_gold_soft")
            for (msg in alerts) trigHolder.addView(alertRow(msg), Ui.lpMatchWrap())
        } else {
            setTrigPill(tr("quiet"), "down_soft", "down")
            trigHolder.addView(quietRow(threshold), Ui.lpMatchWrap())
        }
        fillLevels(cfg)
    }

    private fun setTrigPill(text: String, bgKey: String, fgKey: String) {
        trigPill.background = Ui.roundedBg(Ui.c(bgKey), 11f)
        trigLabel.text = text
        trigLabel.setTextColor(Ui.c(fgKey))
    }

    private fun alertRow(message: String): LinearLayout {
        val kind = Presenter.alertKind(message)
        val lower = message.lowercase()
        var bgKey: String
        var fgKey: String
        var iconName: String
        if (kind == "above") {
            bgKey = "up_soft"; fgKey = "up"; iconName = "arrow_upward"
        } else if (kind == "below") {
            bgKey = "down_soft"; fgKey = "down"; iconName = "arrow_downward"
        } else if ("-" in message.split(":", limit = 2).getOrElse(1) { "" }.take(8)) {
            bgKey = "down_soft"; fgKey = "down"; iconName = "south_east"
        } else {
            bgKey = "up_soft"; fgKey = "up"; iconName = "north_east"
        }
        if ("gold" in lower && kind == "move") {
            bgKey = "gold_soft"; fgKey = "on_gold_soft"; iconName = "bolt"
        }
        val row = LinearLayout(app)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(Ui.dp(10), Ui.dp(8), Ui.dp(10), Ui.dp(8))
        row.background = Ui.roundedBg(Ui.c("surface_alt"), 12f)
        val circle = Ui.circleIcon(iconName, 28, bgKey, fgKey, 9f, 15f)
        row.addView(circle, LinearLayout.LayoutParams(Ui.dp(28), Ui.dp(28)).apply {
            marginEnd = Ui.dp(8)
        })
        val msg = Ui.text(message, 11.5f, "medium", Ui.c("text"))
        msg.setLineSpacing(Ui.dp(1f), 1.15f)
        row.addView(msg, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        return row
    }

    private fun quietRow(threshold: Double): LinearLayout {
        val row = LinearLayout(app)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        val circle = Ui.circleIcon("check", 36, "down_soft", "down", 12f, 18f)
        row.addView(circle, LinearLayout.LayoutParams(Ui.dp(36), Ui.dp(36)).apply {
            marginEnd = Ui.dp(10)
        })
        val col = LinearLayout(app)
        col.orientation = LinearLayout.VERTICAL
        col.addView(Ui.text("All quiet", 13f, "semibold", Ui.c("text")))
        val sub = Ui.text(
            tr("No asset moved more than %s%% today", Presenter.fmtG(threshold)),
            10.5f, "regular", Ui.c("text3")
        )
        sub.isSingleLine = true
        sub.ellipsize = TextUtils.TruncateAt.END
        col.addView(sub, Ui.lpMatchWrap(top = 1))
        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        return row
    }

    private fun fillLevels(cfg: Map<String, Any?>) {
        levelsHolder.removeAllViews()
        val rows = Presenter.parseLevels(cfg)
        if (rows.isEmpty()) {
            val tv = Ui.text("No absolute levels configured yet.", 11f, "regular", Ui.c("text3"))
            tv.setLineSpacing(Ui.dp(1f), 1.15f)
            levelsHolder.addView(tv, Ui.lpMatchWrap())
            return
        }
        for (entry in rows) {
            val above = entry.kind == "above"
            val row = LinearLayout(app)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            val circle = Ui.circleIcon(
                if (above) "north_east" else "south_east", 28,
                if (above) "up_soft" else "down_soft",
                if (above) "up" else "down", 9f, 15f
            )
            row.addView(circle, LinearLayout.LayoutParams(Ui.dp(28), Ui.dp(28)).apply {
                marginEnd = Ui.dp(10)
            })
            row.addView(
                Ui.text(levelLabel(entry.label), 12.5f, "semibold", Ui.c("text")),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
            row.addView(
                Ui.text(
                    "${tr(entry.kind)} ${Presenter.fmtG(entry.value)}", 11.5f, "medium",
                    Ui.c("text2"), Gravity.END
                ),
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = Ui.dp(6) }
            )
            row.addView(
                Ui.iconButton("edit", card = false, sizeDp = 48, contentDesc = tr("Edit level")) {
                    editingLevel = Pair(entry.kind, entry.key)
                    formAssetKey = entry.key
                    formKind = entry.kind
                    levelValueInput.setText(Presenter.fmtG(entry.value))
                    openLevelForm()
                },
                LinearLayout.LayoutParams(Ui.dp(48), Ui.dp(48)).apply { marginStart = Ui.dp(4) }
            )
            row.addView(
                Ui.iconButton("delete", card = false, sizeDp = 48, contentDesc = tr("Delete")) {
                    deleteLevel(entry.kind, entry.key)
                },
                LinearLayout.LayoutParams(Ui.dp(48), Ui.dp(48))
            )
            row.minimumHeight = Ui.dp(48)
            levelsHolder.addView(row, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
    }

    private fun levelLabel(key: String): String {
        if (!key.startsWith("gold_")) return key
        val k = key.removePrefix("gold_").toIntOrNull() ?: return key
        return tr("%dK gold", k)
    }

    private fun openLevelForm() {
        levelFormOpen = true
        levelForm.visibility = View.VISIBLE
        levelAssetBtn.text = levelLabel(formAssetKey)
        levelKindControl.select(formKind)
        levelStatus.visibility = View.GONE
        levelAssetBtn.setOnClickListener {
            Ui.haptic(it, "tap")
            val options = Const.ALL_TRACKED.map { it to it } +
                Const.GOLD_KARATS.map { k -> "gold_$k" to tr("%dK gold", k) }
            app.openSheet(
                title = tr("Asset"), options = options, selected = formAssetKey, columns = 4
            ) { picked ->
                formAssetKey = picked
                levelAssetBtn.text = levelLabel(picked)
            }
        }
    }

    private fun closeLevelForm() {
        levelFormOpen = false
        editingLevel = null
        levelForm.visibility = View.GONE
    }

    private fun saveLevelForm() {
        val raw = levelValueInput.text.toString().replace(',', '.').trim()
        val value = raw.toDoubleOrNull()
        if (value == null || value <= 0.0 || !value.isFinite()) {
            levelStatus.text = tr("Enter a positive number")
            levelStatus.setTextColor(Ui.c("error_text"))
            levelStatus.visibility = View.VISIBLE
            Ui.haptic(levelForm, "reject")
            return
        }
        val previous = editingLevel
        try {
            if (previous != null && (previous.first != formKind || previous.second != formAssetKey)) {
                Logic.removeLevel(app.alertsPath, previous.first, previous.second)
            }
            val saved = Logic.saveLevel(app.alertsPath, formKind, formAssetKey, value)
            app.alertsCfg = saved
            app.showToast(tr("Threshold saved"), "check")
            Ui.haptic(levelForm, "confirm")
            closeLevelForm()
            refresh()
            app.reloadAll()
        } catch (e: Exception) {
            levelStatus.text = tr("Could not save: %s", e.message ?: "")
            levelStatus.setTextColor(Ui.c("error_text"))
            levelStatus.visibility = View.VISIBLE
            Ui.haptic(levelForm, "reject")
        }
    }

    private fun deleteLevel(kind: String, key: String) {
        try {
            app.alertsCfg = Logic.removeLevel(app.alertsPath, kind, key)
            refresh()
            app.reloadAll()
            app.showToast(tr("Delete") + " · " + levelLabel(key), "delete")
        } catch (e: Exception) {
            app.showToast(tr("Could not save: %s", e.message ?: ""), "error")
        }
    }

    private fun onSave() {
        val raw = thresholdInput.text.toString().replace(',', '.').trim()
        val value = raw.toDoubleOrNull()
        if (value == null || value <= 0.0 || !value.isFinite()) {
            saveStatus.text = tr("Enter a positive number")
            saveStatus.setTextColor(Ui.c("error_text"))
            Ui.haptic(saveBtn, "reject")
            return
        }
        try {
            Logic.saveThreshold(app.alertsPath, value)
        } catch (e: Exception) {
            saveStatus.text = tr("Could not save: %s", e.message ?: "")
            saveStatus.setTextColor(Ui.c("error_text"))
            Ui.haptic(saveBtn, "reject")
            return
        }
        app.reloadAll()
        saveStatus.text = tr("Saved · moves of %s%% or more", Presenter.fmtG(value))
        saveStatus.setTextColor(Ui.c("down"))
        Ui.haptic(saveBtn, "confirm")
        app.showToast(tr("Threshold saved"), "check")
    }

    private fun onShare() {
        val cfg = app.alertsCfg
        val threshold = Presenter.thresholds(cfg, 1.5)
        val alerts = app.data.alerts
        val lines = ArrayList<String>()
        lines.add(tr("DZ Rate alerts · threshold %s%%", Presenter.fmtG(threshold)))
        if (alerts.isNotEmpty()) {
            lines.add(tr("Triggered today:"))
            for (msg in alerts) lines.add("- $msg")
        } else {
            lines.add(tr("No moves above the threshold today."))
        }
        for (entry in Presenter.parseLevels(cfg)) {
            lines.add(
                "- " + tr(entry.kind) + " " + levelLabel(entry.key) + " " +
                    Presenter.fmtG(entry.value) + " DZD"
            )
        }
        lines.add(tr("Informational only · not financial advice"))
        app.shareText(tr("DZ Rate alerts"), lines.joinToString("\n"))
    }
}
