package org.dzrate.app.ui

import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.dzrate.app.MainActivity
import org.dzrate.app.core.Const
import org.dzrate.app.core.Dashboard
import org.dzrate.app.core.FeatureCalc
import org.dzrate.app.core.FxItem
import org.dzrate.app.core.GoldItem
import org.dzrate.app.core.Presenter
import java.util.Locale

class ConverterScreen(private val app: MainActivity) {
    val view: android.view.View

    var mode: String = app.settings["converter_mode"] as? String ?: "fx"
        private set
    var code: String = app.settings["conv_code"] as? String ?: "EUR"
        private set
    var karat: String = app.settings["conv_karat"] as? String ?: "21K"
        private set

    private var fxInfo: FxItem? = null
    private var goldInfo: GoldItem? = null
    private var lastDataRef: Dashboard? = null
    private var fxByCode: Map<String, FxItem> = emptyMap()
    private var goldByKarat: Map<Int, GoldItem> = emptyMap()

    private val scroll: ScrollView
    private val content: LinearLayout
    private val inputHolder: LinearLayout
    private val resultHolder: LinearLayout

    private val amountInput: EditText
    private val gramsInput: EditText
    private val codePillLabel: TextView
    private val karatControl: Ui.SegmentedControl

    private val fxInputCard: LinearLayout
    private val goldInputCard: LinearLayout
    private val fxPrimaryTitle: TextView
    private val fxRateCap: TextView
    private val goldRateCap: TextView
    private val fxResults: LinearLayout
    private val goldResults: LinearLayout

    private val fxBuyPillLabel: TextView
    private val fxPrimaryVal: TextView
    private val fxPrimaryCap: TextView
    private val fxSellVal: TextView
    private val fxSellCap: TextView
    private val fxOffVal: TextView
    private val fxOffCap: TextView
    private val fxOffTitle: TextView
    private val fxSourceCap: TextView
    private val cmpSpreadVal: TextView
    private val cmpSpreadCap: TextView
    private val cmpTotalCap: TextView
    private val cmpOfficialVal: TextView
    private val cmpOfficialCap: TextView
    private val goldKLabel: TextView
    private val goldVal: TextView
    private val goldCap: TextView
    private val allKaratVals: LinkedHashMap<Int, Pair<TextView, TextView>> = LinkedHashMap()
    private val budgetInput: EditText
    private val budgetGrams: TextView
    private val budgetCap: TextView
    private val emptyNotice: LinearLayout
    private val loadingNotice: LinearLayout

    init {
        if (mode !in listOf("fx", "gold")) mode = "fx"
        if (code !in Const.ALL_TRACKED) code = "EUR"
        if (karat !in listOf("24K", "21K", "18K")) karat = "21K"

        val root = LinearLayout(app)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Ui.c("bg"))
        root.addView(
            Ui.topBar("Converter", "Parallel, official & gold"),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )

        content = LinearLayout(app)
        content.orientation = LinearLayout.VERTICAL
        scroll = Ui.scrollView(content, 16, 6, 24)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        view = root

        val seg = Ui.SegmentedControl(
            listOf(
                SegOption("fx", "Currency", "payments"),
                SegOption("gold", "Gold", "diamond")
            ),
            mode, 48
        ) { key -> setMode(key) }
        content.addView(seg, Ui.lpMatchWrap(bottom = 12))

        // ------------------------------------------------------- FX input
        fxInputCard = Ui.card("surface", "border", 18f, 14, 12).apply {
            orientation = LinearLayout.VERTICAL
        }
        val amountCap = Ui.text("Amount", 11f, "semibold", Ui.c("text3"))
        fxInputCard.addView(amountCap, Ui.lpMatchWrap(bottom = 8))

        val fxField = LinearLayout(app)
        fxField.orientation = LinearLayout.HORIZONTAL
        fxField.gravity = Gravity.CENTER_VERTICAL
        fxField.setPadding(Ui.dp(12), 0, Ui.dp(8), 0)
        fxField.background = Ui.roundedBg(Ui.c("surface_alt"), 14f, Ui.c("border"))
        amountInput = makeInput(app.settings["conv_amount"] as? String ?: "100", 23f, "0")
        amountInput.addTextChangedListener(watcher {
            app.settings["conv_amount"] = amountInput.text.toString()
            app.scheduleSave()
            updateFromData()
        })
        fxField.addView(amountInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))

        val codePill = LinearLayout(app)
        codePill.orientation = LinearLayout.HORIZONTAL
        codePill.gravity = Gravity.CENTER_VERTICAL
        codePill.setPadding(Ui.dp(10), 0, Ui.dp(10), 0)
        codePill.background = Ui.roundedBg(Ui.c("primary_soft"), 12f)
        codePillLabel = Ui.text(code, 13f, "bold", Ui.c("on_primary_soft"))
        codePillLabel.isSingleLine = true
        codePill.addView(codePillLabel)
        val expand = Ui.icon("expand_more", 16f, Ui.c("on_primary_soft"))
        expand.layoutParams = LinearLayout.LayoutParams(Ui.dp(16), Ui.dp(16)).apply {
            marginStart = Ui.dp(4)
        }
        codePill.addView(expand)
        codePill.minimumHeight = Ui.dp(48)
        codePill.isClickable = true
        codePill.isFocusable = true
        codePill.contentDescription = tr("Currency")
        Ui.applyRipple(codePill)
        codePill.setOnClickListener {
            Ui.haptic(it, "tap")
            openCodeSheet()
        }
        fxField.addView(codePill, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(48)
        ))
        fxInputCard.addView(fxField, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Ui.scaledDp(54)
        ))
        fxRateCap = Ui.text("", 10.5f, "medium", Ui.c("text3"))
        fxRateCap.isSingleLine = true
        fxInputCard.addView(fxRateCap, Ui.lpMatchWrap(top = 8))

        // ----------------------------------------------------- Gold input
        goldInputCard = Ui.card("surface", "border", 18f, 14, 12).apply {
            orientation = LinearLayout.VERTICAL
        }
        goldInputCard.addView(
            Ui.text("Gold weight (grams)", 11f, "semibold", Ui.c("text3")),
            Ui.lpMatchWrap(bottom = 8)
        )
        val goldField = LinearLayout(app)
        goldField.orientation = LinearLayout.HORIZONTAL
        goldField.gravity = Gravity.CENTER_VERTICAL
        goldField.setPadding(Ui.dp(12), 0, Ui.dp(8), 0)
        goldField.background = Ui.roundedBg(Ui.c("surface_alt"), 14f, Ui.c("border"))
        gramsInput = makeInput(app.settings["conv_grams"] as? String ?: "1", 23f, "1")
        gramsInput.addTextChangedListener(watcher {
            app.settings["conv_grams"] = gramsInput.text.toString()
            app.scheduleSave()
            updateFromData()
        })
        goldField.addView(gramsInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        val gramUnit = Ui.text("g", 15f, "bold", Ui.c("text3"), Gravity.CENTER)
        goldField.addView(gramUnit, LinearLayout.LayoutParams(Ui.dp(24), ViewGroup.LayoutParams.WRAP_CONTENT))
        goldInputCard.addView(goldField, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Ui.scaledDp(54)
        ))

        val karatRow = LinearLayout(app)
        karatRow.orientation = LinearLayout.HORIZONTAL
        karatRow.gravity = Gravity.CENTER_VERTICAL
        val karatCap = Ui.text("Karat", 11f, "semibold", Ui.c("text3"))
        karatRow.addView(karatCap, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { marginEnd = Ui.dp(8) })
        karatControl = Ui.SegmentedControl(
            listOf(
                SegOption("24K", "24K"),
                SegOption("21K", "21K"),
                SegOption("18K", "18K")
            ),
            karat, 48
        ) { key -> setKarat(key) }
        karatRow.addView(karatControl, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        goldInputCard.addView(karatRow, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Ui.dp(8) })
        val presetRow = FlowLayout(app, 6f)
        for (value in listOf("1", "5", "10", "20")) {
            presetRow.addView(
                Ui.softButton("${value}g", style = "ghost", heightDp = 48) {
                    gramsInput.setText(value)
                    gramsInput.setSelection(gramsInput.text.length)
                }
            )
        }
        goldInputCard.addView(presetRow, Ui.lpMatchWrap(top = 6))
        goldRateCap = Ui.text("", 10.5f, "medium", Ui.c("text3"))
        goldRateCap.isSingleLine = true
        goldInputCard.addView(goldRateCap, Ui.lpMatchWrap(top = 8))

        inputHolder = LinearLayout(app)
        inputHolder.orientation = LinearLayout.VERTICAL
        inputHolder.addView(fxInputCard, Ui.lpMatchWrap())
        inputHolder.addView(goldInputCard, Ui.lpMatchWrap())
        content.addView(inputHolder, Ui.lpMatchWrap(bottom = 12))

        // ---------------------------------------------------- FX results
        fxResults = Ui.vbox(10)

        val primary = Ui.card("primary_soft", null, 18f, 16, 14).apply {
            orientation = LinearLayout.VERTICAL
        }
        val pTop = Ui.hbox(6)
        fxPrimaryTitle = Ui.text("Sell to a changer", 11.5f, "semibold", Ui.c("on_primary_soft"))
        pTop.addView(
            fxPrimaryTitle,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        val (buyPill, buyLabel) = coloredPill(
            "buy rate",
            Theme.blend(Ui.c("primary_soft"), Ui.c("surface"), 0.55f),
            Ui.c("on_primary_soft")
        )
        fxBuyPillLabel = buyLabel
        pTop.addView(buyPill)
        primary.addView(pTop, Ui.lpMatchWrap())

        val amtRow = Ui.hbox(6)
        fxPrimaryVal = Ui.text("—", 27f, "extrabold", Ui.c("on_primary_soft"))
        amtRow.addView(fxPrimaryVal, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val dzdLabel = Ui.text("DZD", 14f, "bold", Ui.c("on_primary_soft"), Gravity.END)
        amtRow.addView(dzdLabel, LinearLayout.LayoutParams(Ui.dp(44), ViewGroup.LayoutParams.WRAP_CONTENT))
        primary.addView(amtRow, Ui.lpMatchWrap(top = 4))
        fxPrimaryCap = Ui.text("", 10.5f, "medium", Ui.c("on_primary_soft"))
        fxPrimaryCap.isSingleLine = true
        primary.addView(fxPrimaryCap, Ui.lpMatchWrap(top = 2))
        fxResults.addView(primary)

        val second = Ui.card("surface", "border", 18f, 14, 12).apply {
            orientation = LinearLayout.VERTICAL
        }
        val sellRow = resultRow(
            "Buy from a changer", "at sell rate", Ui.c("text")
        )
        fxSellVal = sellRow.value
        fxSellCap = sellRow.caption
        second.addView(sellRow.row, Ui.lpMatchWrap())
        second.addView(Ui.divider("border", 8, 8))
        val offRow = resultRow(
            "Official Bank of Algeria", "official rate", Ui.c("official")
        )
        fxOffVal = offRow.value
        fxOffCap = offRow.caption
        fxOffTitle = offRow.title
        second.addView(offRow.row, Ui.lpMatchWrap())
        fxSourceCap = Ui.text("", 9.5f, "medium", Ui.c("text3"))
        fxSourceCap.isSingleLine = true
        second.addView(fxSourceCap, Ui.lpMatchWrap(top = 8))
        fxResults.addView(second)

        // Buy/sell comparison: spread and official difference for the entered amount.
        val cmp = Ui.card("surface", "border", 18f, 14, 12).apply {
            orientation = LinearLayout.VERTICAL
        }
        cmp.addView(Ui.text("Buy/sell comparison", 12.5f, "bold", Ui.c("text")), Ui.lpMatchWrap(bottom = 6))
        val spreadRow = resultRow("Spread", "Sell − buy", Ui.c("gold_text"))
        cmpSpreadVal = spreadRow.value
        cmpSpreadCap = spreadRow.caption
        cmp.addView(spreadRow.row, Ui.lpMatchWrap())
        cmpTotalCap = Ui.text("", 10f, "medium", Ui.c("text3"))
        cmpTotalCap.isSingleLine = true
        cmp.addView(cmpTotalCap, Ui.lpMatchWrap(top = 2))
        cmp.addView(Ui.divider("border", 8, 8))
        val offDiffRow = resultRow("Official difference", "parallel vs official", Ui.c("official"))
        cmpOfficialVal = offDiffRow.value
        cmpOfficialCap = offDiffRow.caption
        cmp.addView(offDiffRow.row, Ui.lpMatchWrap())
        fxResults.addView(cmp)

        val fxActions = FlowLayout(app, 8f)
        fxActions.addView(Ui.softButton("Copy", "content_copy", "outline", 48) { copyResult() })
        fxActions.addView(Ui.softButton("Share", "share", "outline", 48) { shareResult() })
        fxResults.addView(fxActions)

        // -------------------------------------------------- Gold results
        goldResults = Ui.vbox(10)
        val gp = Ui.card("gold_soft", null, 18f, 16, 14).apply {
            orientation = LinearLayout.VERTICAL
        }
        val gpTop = Ui.hbox(6)
        gpTop.addView(
            Ui.text("Reference value", 11.5f, "semibold", Ui.c("on_gold_soft")),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        val (kPill, kLabel) = coloredPill(
            karat,
            Theme.blend(Ui.c("gold_soft"), Ui.c("surface"), 0.55f),
            Ui.c("on_gold_soft")
        )
        goldKLabel = kLabel
        gpTop.addView(kPill)
        gp.addView(gpTop, Ui.lpMatchWrap())

        val gAmt = Ui.hbox(6)
        goldVal = Ui.text("—", 27f, "extrabold", Ui.c("on_gold_soft"))
        gAmt.addView(goldVal, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        gAmt.addView(
            Ui.text("DZD", 14f, "bold", Ui.c("on_gold_soft"), Gravity.END),
            LinearLayout.LayoutParams(Ui.dp(44), ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        gp.addView(gAmt, Ui.lpMatchWrap(top = 4))
        goldCap = Ui.text("", 10.5f, "medium", Ui.c("on_gold_soft"))
        goldCap.isSingleLine = true
        gp.addView(goldCap, Ui.lpMatchWrap(top = 2))
        goldResults.addView(gp)

        // Karat-by-karat reference table for the entered weight.
        val allK = Ui.card("surface", "border", 18f, 14, 12).apply {
            orientation = LinearLayout.VERTICAL
        }
        allK.addView(Ui.text("All karats", 12.5f, "bold", Ui.c("text")), Ui.lpMatchWrap(bottom = 6))
        for (k in Const.GOLD_KARATS) {
            val row = LinearLayout(app)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.addView(
                Ui.pill("${k}K", "gold_soft", "gold_text", sizeSp = 10f, heightDp = 24, padXDp = 8),
                LinearLayout.LayoutParams(Ui.dp(48), Ui.dp(24))
            )
            val perGram = Ui.text("—", 10f, "medium", Ui.c("text3"))
            perGram.isSingleLine = true
            row.addView(perGram, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = Ui.dp(8)
            })
            val total = Ui.text("—", 13f, "bold", Ui.c("text"), Gravity.END)
            total.isSingleLine = true
            row.addView(total, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = Ui.dp(8) })
            allKaratVals[k] = Pair(total, perGram)
            allK.addView(row, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { row.minimumHeight = Ui.dp(44) })
        }
        goldResults.addView(allK)

        // Budget to grams calculator.
        val budgetCard = Ui.card("surface", "border", 18f, 14, 12).apply {
            orientation = LinearLayout.VERTICAL
        }
        budgetCard.addView(Ui.text("DZD to grams", 12.5f, "bold", Ui.c("text")), Ui.lpMatchWrap(bottom = 6))
        budgetCard.addView(Ui.text("Budget (DZD)", 10f, "semibold", Ui.c("text3")), Ui.lpMatchWrap(bottom = 6))
        val budgetField = LinearLayout(app)
        budgetField.orientation = LinearLayout.HORIZONTAL
        budgetField.gravity = Gravity.CENTER_VERTICAL
        budgetField.setPadding(Ui.dp(12), 0, Ui.dp(8), 0)
        budgetField.background = Ui.roundedBg(Ui.c("surface_alt"), 14f, Ui.c("border"))
        budgetInput = makeInput(app.settings["conv_budget"] as? String ?: "10000", 18f, "10000")
        budgetInput.addTextChangedListener(watcher {
            app.settings["conv_budget"] = budgetInput.text.toString()
            app.scheduleSave()
            updateFromData()
        })
        budgetField.addView(budgetInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        budgetField.addView(
            Ui.text("DZD", 12f, "bold", Ui.c("text3"), Gravity.CENTER),
            LinearLayout.LayoutParams(Ui.dp(40), ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        budgetCard.addView(budgetField, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Ui.scaledDp(46)
        ))
        val budgetResult = LinearLayout(app)
        budgetResult.orientation = LinearLayout.HORIZONTAL
        budgetResult.gravity = Gravity.CENTER_VERTICAL
        budgetResult.setPadding(0, Ui.dp(8), 0, 0)
        val bcol = LinearLayout(app)
        bcol.orientation = LinearLayout.VERTICAL
        bcol.addView(Ui.text("Grams you can buy", 10f, "semibold", Ui.c("text3")))
        budgetCap = Ui.text("", 9.5f, "medium", Ui.c("text3"))
        budgetCap.isSingleLine = true
        bcol.addView(budgetCap, Ui.lpMatchWrap(top = 2))
        budgetResult.addView(bcol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        budgetGrams = Ui.text("—", 17f, "extrabold", Ui.c("text"), Gravity.END)
        budgetGrams.isSingleLine = true
        budgetResult.addView(budgetGrams, LinearLayout.LayoutParams(Ui.dp(124), ViewGroup.LayoutParams.WRAP_CONTENT))
        budgetCard.addView(budgetResult, Ui.lpMatchWrap())
        goldResults.addView(budgetCard)

        goldResults.addView(
            Ui.notice(
                "quiet",
                iconName = "info",
                body = "Reference price per gram. Jewellers and shops usually quote different buy-back prices."
            )
        )
        val goldActions = FlowLayout(app, 8f)
        goldActions.addView(Ui.softButton("Copy", "content_copy", "outline", 48) { copyResult() })
        goldActions.addView(Ui.softButton("Share", "share", "outline", 48) { shareResult() })
        goldResults.addView(goldActions)

        emptyNotice = Ui.notice(
            "warning", "No data yet",
            "Sync from the Market tab to download rates and unlock conversions.",
            actionText = "Market",
            onAction = { app.go("market") }
        )
        loadingNotice = Ui.notice(
            "quiet", "Loading saved rates…",
            "Preparing your offline rates and conversions.",
            iconName = "hourglass_empty"
        )
        resultHolder = LinearLayout(app)
        resultHolder.orientation = LinearLayout.VERTICAL
        resultHolder.addView(fxResults, Ui.lpMatchWrap())
        resultHolder.addView(goldResults, Ui.lpMatchWrap())
        resultHolder.addView(emptyNotice, Ui.lpMatchWrap())
        resultHolder.addView(loadingNotice, Ui.lpMatchWrap())
        content.addView(resultHolder, Ui.lpMatchWrap())

        updateFromData()
    }

    private data class ResultRow(
        val row: LinearLayout, val title: TextView, val caption: TextView, val value: TextView
    )

    private fun resultRow(title: String, caption: String, valueColor: Int): ResultRow {
        val row = LinearLayout(app)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        val col = LinearLayout(app)
        col.orientation = LinearLayout.VERTICAL
        val titleTv = Ui.text(title, 12.5f, "semibold", Ui.c("text"))
        col.addView(titleTv)
        val cap = Ui.text(caption, 10f, "medium", Ui.c("text3"))
        cap.isSingleLine = true
        col.addView(cap, Ui.lpMatchWrap(top = 1))
        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val value = Ui.text("—", 15f, "bold", valueColor, Gravity.END)
        value.isSingleLine = true
        row.addView(value, LinearLayout.LayoutParams(Ui.dp(132), ViewGroup.LayoutParams.WRAP_CONTENT))
        return ResultRow(row, titleTv, cap, value)
    }

    private fun coloredPill(label: String, bgColor: Int, fgColor: Int): Pair<LinearLayout, TextView> {
        val pill = LinearLayout(app)
        pill.orientation = LinearLayout.HORIZONTAL
        pill.gravity = Gravity.CENTER_VERTICAL
        pill.setPadding(Ui.dp(8), 0, Ui.dp(8), 0)
        pill.background = Ui.roundedBg(bgColor, 11f)
        val tv = Ui.text(label, 9.5f, "semibold", fgColor)
        tv.isSingleLine = true
        pill.addView(tv)
        return Pair(pill, tv)
    }

    private fun makeInput(text: String, sizeSp: Float, hint: String): EditText {
        val et = EditText(app)
        et.setText(text)
        et.hint = hint
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        et.typeface = Ui.typeface("extrabold")
        et.setTextColor(Ui.c("text"))
        et.setHintTextColor(Ui.c("text3"))
        et.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        et.isSingleLine = true
        et.background = null
        et.gravity = Gravity.END or Gravity.CENTER_VERTICAL
        et.setPadding(Ui.dp(4), 0, Ui.dp(8), 0)
        et.includeFontPadding = false
        return et
    }

    private fun watcher(onChange: () -> Unit) = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: Editable?) = onChange()
    }

    private fun syncVisibility() {
        val hasData = !app.data.empty
        val ready = app.dataReady
        fxInputCard.visibility = if (mode == "fx") android.view.View.VISIBLE else android.view.View.GONE
        goldInputCard.visibility = if (mode == "gold") android.view.View.VISIBLE else android.view.View.GONE
        fxResults.visibility = if (hasData && mode == "fx") android.view.View.VISIBLE else android.view.View.GONE
        goldResults.visibility = if (hasData && mode == "gold") android.view.View.VISIBLE else android.view.View.GONE
        emptyNotice.visibility = if (!hasData && ready) android.view.View.VISIBLE else android.view.View.GONE
        loadingNotice.visibility = if (!hasData && !ready) android.view.View.VISIBLE else android.view.View.GONE
    }

    private fun setMode(key: String) {
        if (key !in listOf("fx", "gold") || key == mode) return
        mode = key
        app.settings["converter_mode"] = key
        app.scheduleSave()
        updateFromData()
        scroll.post { scroll.scrollTo(0, 0) }
    }

    private fun setKarat(key: String) {
        if (key !in listOf("24K", "21K", "18K") || key == karat) return
        karat = key
        app.settings["conv_karat"] = key
        app.scheduleSave()
        updateFromData()
    }

    private fun openCodeSheet() {
        app.openSheet(
            title = "Select currency",
            options = Const.ALL_TRACKED.map { it to it },
            selected = code,
            columns = 4,
            caption = "All world currencies · rates per 1 unit in DZD"
        ) { picked ->
            if (picked in Const.ALL_TRACKED && picked != code) {
                selectCurrency(picked)
            }
        }
    }

    fun selectCurrency(newCode: String) {
        if (newCode !in Const.ALL_TRACKED) return
        if (newCode != code) {
            code = newCode
            app.settings["conv_code"] = newCode
            app.scheduleSave()
            codePillLabel.text = newCode
            updateFromData()
        }
        scroll.post { scroll.scrollTo(0, 0) }
    }

    fun updateFromData() {
        val data = app.data
        if (data !== lastDataRef) {
            lastDataRef = data
            fxByCode = if (data.fx.isEmpty()) emptyMap() else data.fx.associateBy { it.code }
            goldByKarat = if (data.gold.isEmpty()) emptyMap() else data.gold.associateBy { it.karat }
        }
        syncVisibility()
        if (data.empty) {
            val cap = if (app.dataReady) tr("Waiting for data") else tr("Loading rates…")
            fxRateCap.text = cap
            goldRateCap.text = cap
            return
        }
        // Only compute/update the visible conversion: input keystrokes stay cheap.
        if (mode == "fx") updateFx() else updateGold()
    }

    private fun updateFx() {
        val amount = Presenter.parseAmount(amountInput.text.toString(), 0.0)
        val info = fxByCode[code]
        fxInfo = info
        val res = Presenter.converterFx(amount, info)
        if (res.ok && info != null) {
            val cmp = FeatureCalc.compareFx(amount, info)
            if (info.buy == null && info.sell == null && info.official != null) {
                // Official-only currency (e.g. BDA CHF/JPY/KWD) or derived world
                // cross-rate (world_cross): no parallel quote exists, so present
                // the official/derived conversion as the primary value.
                val derived = info.source == "world_cross"
                fxPrimaryTitle.text = if (derived) tr("Derived cross-rate") else tr("Official Bank of Algeria")
                fxOffTitle.text = if (derived) tr("Derived world cross-rate") else tr("Official Bank of Algeria")
                fxBuyPillLabel.text =
                    tr(if (derived) "derived rate" else "official rate") +
                        " " + Presenter.fmtRate(info.official)
                fxPrimaryVal.text = Presenter.fmtDzd(res.officialTotal)
                fxPrimaryCap.text =
                    "${Presenter.fmtG(amount)} $code × ${Presenter.fmtRate(info.official)} DZD"
                fxSellVal.text = "—"
                fxSellCap.text = tr("parallel rate not published")
                fxOffVal.text = Presenter.fmtDzd(res.officialTotal) + " DZD"
                fxOffCap.text = if (derived) {
                    tr("1 %s = %s DZD · derived, not BoA-published", code, Presenter.fmtRate(info.official))
                } else {
                    "1 $code = ${Presenter.fmtRate(info.official)} DZD"
                }
                fxSourceCap.text = if (derived) {
                    tr(
                        "Derived from BoA official USD/DZD × CC0 currency-api · %s",
                        Presenter.friendlyDay(info.day)
                    )
                } else {
                    tr("Official rate from %s · %s", info.source, Presenter.friendlyDay(info.day))
                }
                fxRateCap.text = if (derived) {
                    tr(
                        "1 %s = %s DZD derived official-equivalent",
                        code, Presenter.fmtRate(info.official)
                    )
                } else {
                    tr("1 %s = %s DZD official only", code, Presenter.fmtRate(info.official))
                }
                cmpSpreadVal.text = "—"
                cmpSpreadCap.text = tr("Sell − buy")
                cmpTotalCap.text = ""
                cmpOfficialVal.text = "—"
                cmpOfficialCap.text = tr("parallel rate not published")
                return
            }
            val offDerived = info.officialSource == "world_cross"
            fxPrimaryTitle.text = tr("Sell to a changer")
            fxOffTitle.text = if (offDerived) tr("Derived world cross-rate") else tr("Official Bank of Algeria")
            fxBuyPillLabel.text = tr("buy rate") + " " + Presenter.fmtRate(info.buy)
            fxPrimaryVal.text = Presenter.fmtDzd(res.sellToChanger)
            fxPrimaryCap.text =
                "${Presenter.fmtG(amount)} $code × ${Presenter.fmtRate(info.buy)} DZD"
            fxSellVal.text = Presenter.fmtDzd(res.buyFromChanger) + " DZD"
            fxSellCap.text = tr("at sell rate") + " · 1 $code = ${Presenter.fmtRate(info.sell)} DZD"
            if (res.officialTotal != null) {
                fxOffVal.text = Presenter.fmtDzd(res.officialTotal) + " DZD"
                fxOffCap.text = if (offDerived) {
                    tr("1 %s = %s DZD · derived, not BoA-published", code, Presenter.fmtRate(info.official))
                } else {
                    "1 $code = ${Presenter.fmtRate(info.official)} DZD"
                }
            } else {
                fxOffVal.text = "—"
                fxOffCap.text = tr("official rate not published")
            }
            var src = tr("Rates from %s · %s", info.source, Presenter.friendlyDay(info.day))
            if (offDerived) src += " · " + tr("official-equivalent derived from BoA USD")
            if (res.gapPct != null) {
                src += tr(" · parallel mid %.1f%% above official", res.gapPct)
            }
            fxSourceCap.text = src
            fxRateCap.text = tr("1 %s = %s DZD parallel mid", code, Presenter.fmtRate(info.mid))

            if (cmp.spread != null) {
                cmpSpreadVal.text = Presenter.fmtRate(cmp.spread) + " DZD"
                cmpSpreadCap.text = tr("Sell − buy") +
                    (cmp.spreadPct?.let { " · " + String.format(Locale.US, "%.2f%%", it) } ?: "")
            } else {
                cmpSpreadVal.text = "—"
                cmpSpreadCap.text = tr("Sell − buy")
            }
            if (cmp.spreadTotal != null) {
                cmpTotalCap.text = tr(
                    "For %s %s: +%s DZD spread between buy and sell",
                    Presenter.fmtG(amount), code, Presenter.fmtInt(cmp.spreadTotal)
                )
            } else {
                cmpTotalCap.text = ""
            }
            if (cmp.officialDiff != null) {
                cmpOfficialVal.text = Presenter.fmtDzd(cmp.officialDiff) + " DZD"
                val pct = cmp.officialDiffPct?.let { String.format(Locale.US, "%.1f%%", it) } ?: "—"
                cmpOfficialCap.text = tr(
                    if (offDerived) "parallel vs derived cross-rate" else "parallel vs official"
                ) + " · " + tr("%s above official", pct)
            } else {
                cmpOfficialVal.text = "—"
                cmpOfficialCap.text = tr("official rate not published")
            }
        } else {
            fxPrimaryTitle.text = tr("Sell to a changer")
            fxOffTitle.text = tr("Official Bank of Algeria")
            fxBuyPillLabel.text = tr("no rate")
            fxPrimaryVal.text = "—"
            fxPrimaryCap.text = tr("No rate available for %s", code)
            fxSellVal.text = "—"
            fxSellCap.text = tr("sync to refresh rates")
            fxOffVal.text = "—"
            fxOffCap.text = tr("official rate not published")
            fxSourceCap.text = ""
            fxRateCap.text = tr("No rate available for %s", code)
            cmpSpreadVal.text = "—"
            cmpSpreadCap.text = tr("Sell − buy")
            cmpTotalCap.text = ""
            cmpOfficialVal.text = "—"
            cmpOfficialCap.text = tr("official rate not published")
        }
    }

    private fun updateGold() {
        val chosenKarat = Presenter.assetKarat(karat, 21)
        val grams = Presenter.parseAmount(gramsInput.text.toString(), 0.0)
        val ginfo = goldByKarat[chosenKarat]
        goldInfo = ginfo
        val gres = Presenter.converterGold(grams, ginfo)
        goldKLabel.text = tr("%dK gold", chosenKarat)
        if (gres.ok && ginfo != null) {
            goldVal.text = Presenter.fmtInt(gres.total)
            goldCap.text =
                "${Presenter.fmtG(grams)} g × ${Presenter.fmtRate(ginfo.price, 0)} DZD/g" +
                    " · ${ginfo.source} · ${Presenter.friendlyDay(ginfo.day)}"
            goldRateCap.text = tr("1 g = %s DZD reference", Presenter.fmtRate(ginfo.price, 0))
        } else {
            goldVal.text = "—"
            goldCap.text = tr("No price available for %sK gold", chosenKarat)
            goldRateCap.text = tr("No price available for %sK gold", chosenKarat)
        }

        // All karats for the entered weight.
        val prices = goldByKarat.mapValues { it.value.price }
        for (item in FeatureCalc.compareGold(grams, prices)) {
            val pair = allKaratVals[item.karat] ?: continue
            if (item.total != null) {
                pair.first.text = Presenter.fmtInt(item.total) + " DZD"
                pair.second.text = Presenter.fmtRate(item.perGram, 0) + " DZD/g"
            } else {
                pair.first.text = "—"
                pair.second.text = "—"
            }
        }

        // Budget -> grams at the selected karat's reference price.
        val budget = Presenter.parseAmount(budgetInput.text.toString(), 0.0)
        val perGram = goldByKarat[chosenKarat]?.price
        val gramsFor = FeatureCalc.gramsForBudget(budget, perGram)
        if (gramsFor != null) {
            budgetGrams.text = String.format(Locale.US, "%.2f g", gramsFor)
            budgetCap.text = tr(
                "At %dK reference price · %s DZD/g",
                chosenKarat, Presenter.fmtRate(perGram, 0)
            )
        } else {
            budgetGrams.text = "—"
            budgetCap.text = if (budget <= 0.0) tr("Enter a weight or budget") else
                tr("No price available for %sK gold", chosenKarat)
        }
    }

    private fun shareText(): String {
        if (app.data.empty) return tr("DZ Rate · no data synced yet")
        if (mode == "fx") {
            val info = fxInfo ?: return tr("No rate available for %s", code)
            val amount = Presenter.parseAmount(amountInput.text.toString(), 0.0)
            val res = Presenter.converterFx(amount, info)
            val lines = ArrayList<String>()
            val cmp = FeatureCalc.compareFx(amount, info)
            lines.add(tr("DZ Rate · %s", "${Presenter.fmtG(amount)} ${info.code}"))
            if (info.buy == null && info.sell == null && info.official != null) {
                if (info.source == "world_cross") {
                    lines.add(tr("Derived world cross-rate · not published by the Bank of Algeria"))
                    lines.add(
                        tr("Derived cross-rate: %s DZD", Presenter.fmtDzd(res.officialTotal)) +
                            " (${Presenter.fmtRate(info.official)})"
                    )
                } else {
                    lines.add(tr("Official rate only · parallel not published"))
                    lines.add(
                        tr("Official BoA: %s DZD", Presenter.fmtDzd(res.officialTotal)) +
                            " (${Presenter.fmtRate(info.official)})"
                    )
                }
            } else {
                lines.add(
                    tr("Sell to a changer: %s DZD", Presenter.fmtDzd(res.sellToChanger)) +
                        " (${tr("buy rate")} ${Presenter.fmtRate(info.buy)})"
                )
                lines.add(
                    tr("Buy from a changer: %s DZD", Presenter.fmtDzd(res.buyFromChanger)) +
                        " (${tr("at sell rate")} ${Presenter.fmtRate(info.sell)})"
                )
                if (res.officialTotal != null) {
                    if (info.officialSource == "world_cross") {
                        lines.add(
                            tr("Derived cross-rate: %s DZD", Presenter.fmtDzd(res.officialTotal)) +
                                " (${Presenter.fmtRate(info.official)}) · " +
                                tr("not published by the Bank of Algeria")
                        )
                    } else {
                        lines.add(
                            tr("Official BoA: %s DZD", Presenter.fmtDzd(res.officialTotal)) +
                                " (${Presenter.fmtRate(info.official)})"
                        )
                    }
                }
                if (cmp.spread != null) {
                    lines.add(
                        tr("Spread") + ": ${Presenter.fmtRate(cmp.spread)} DZD" +
                            (cmp.spreadPct?.let { " (${String.format(Locale.US, "%.2f%%", it)})" } ?: "")
                    )
                }
            }
            if (cmp.officialDiff != null) {
                lines.add(
                    tr("Official difference") + ": ${Presenter.fmtDzd(cmp.officialDiff)} DZD"
                )
            }
            lines.add(tr("Source") + ": ${info.source} · ${info.day} · " + tr("Informational only · not financial advice"))
            return lines.joinToString("\n")
        }
        val info = goldInfo ?: return tr("DZ Rate · no gold price available")
        val grams = Presenter.parseAmount(gramsInput.text.toString(), 0.0)
        val res = Presenter.converterGold(grams, info)
        val lines = ArrayList<String>()
        lines.add(tr("DZ Rate · %s", "${Presenter.fmtG(grams)} g · ${info.karat}K"))
        lines.add(tr("Value: %s DZD (%s DZD/g)", Presenter.fmtInt(res.total), Presenter.fmtRate(info.price, 0)))
        val prices = goldByKarat.mapValues { it.value.price }
        for (k in FeatureCalc.compareGold(grams, prices)) {
            if (k.total != null) lines.add("${k.karat}K: ${Presenter.fmtInt(k.total)} DZD")
        }
        val budget = Presenter.parseAmount(budgetInput.text.toString(), 0.0)
        FeatureCalc.gramsForBudget(budget, info.price)?.let {
            lines.add(tr("Budget (DZD)") + ": ${Presenter.fmtG(budget)} → ${String.format(Locale.US, "%.2f g", it)} (${info.karat}K)")
        }
        lines.add(tr("Source") + ": ${info.source} · ${info.day} · " + tr("Informational only · not financial advice"))
        return lines.joinToString("\n")
    }

    private fun copyResult() {
        app.copyText(shareText())
    }

    private fun shareResult() {
        app.shareText(tr("DZ Rate conversion"), shareText())
    }
}
