package org.dzrate.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Guards localization completeness: FR and AR must expose the same keys, all
 * placeholders must survive translation, long-form documents exist in every
 * language, and every UI key literal passed to `tr`/`Ui.text`/etc. has a
 * translation in both French and Arabic.
 */
class StringsCompletenessTest {
    private val placeholderRegex = Regex("%[0-9.]*[sd]")

    private fun sourceRoot(): File {
        val candidates = listOf(
            File("src/main/java/org/dzrate/app"),
            File("app/src/main/java/org/dzrate/app")
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("cannot locate app source from ${File("").absolutePath}")
    }

    @Test
    fun frenchAndArabicKeySetsMatchAndHavePlaceholders() {
        val fr = Strings.translationKeys(Strings.FR)
        val ar = Strings.translationKeys(Strings.AR)
        assertTrue("FR map unexpectedly small: ${fr.size}", fr.size > 250)
        assertEquals("missing in AR: ${fr - ar}", emptySet<String>(), fr - ar)
        assertEquals("missing in FR: ${ar - fr}", emptySet<String>(), ar - fr)
        for (lang in listOf(Strings.FR, Strings.AR)) {
            for (key in Strings.translationKeys(lang)) {
                val template = Strings.template(key, lang)
                assertTrue("empty translation for '$key' ($lang)", template.isNotBlank())
                val keyPh = placeholderRegex.findAll(key).map { it.value }.sorted().toList()
                val trPh = placeholderRegex.findAll(template).map { it.value }.sorted().toList()
                assertEquals("placeholder mismatch for '$key' ($lang)", keyPh, trPh)
            }
        }
    }

    @Test
    fun longFormDocumentsExistInEveryLanguage() {
        val keys = Strings.longTextKeys(Strings.EN)
        assertEquals(setOf("method", "privacy", "license"), keys)
        assertEquals(keys, Strings.longTextKeys(Strings.FR))
        assertEquals(keys, Strings.longTextKeys(Strings.AR))
        val previous = Strings.lang
        try {
            for (lang in listOf(Strings.EN, Strings.FR, Strings.AR)) {
                Strings.setLanguage(lang)
                for (key in keys) {
                    assertTrue("missing long text '$key' in $lang", Strings.longText(key).length > 100)
                }
            }
        } finally {
            Strings.setLanguage(previous)
        }
    }

    @Test
    fun everyUiLiteralHasFrenchAndArabicTranslations() {
        // Literals matched by the crude scanner that are intentionally not keys
        // (icon names, notice kinds, symbols, abbreviations, fragment templates).
        val nonKeys = setOf(
            "", "%", "—", "DZD", "g", "EUR",
            "error", "gold", "warning", "quiet", "cloud_download",
            "\${value}g", "\$value%", "\${tr(entry.kind)} \${Presenter.fmtG(entry.value)}",
            "\${Const.SOURCE_LABELS[item.source] ?: item.source} · \${PresenterCompat.friendlyDay(item.day)}"
        )
        val call = Regex(
            "\\b(?:tr|text|notice|sectionHeader|softButton|emptyState|topBar|Strings\\.t)\\(\\s*\"((?:[^\"\\\\]|\\\\.)*)\""
        )
        val frenchKeys = Strings.translationKeys(Strings.FR)
        val arabicKeys = Strings.translationKeys(Strings.AR)
        val missing = LinkedHashMap<String, MutableList<String>>()
        val root = sourceRoot()
        root.walkTopDown().filter { it.isFile && it.extension == "kt" && it.name != "Strings.kt" }
            .forEach { file ->
                val text = file.readText()
                call.findAll(text).forEach { match ->
                    val key = match.groupValues[1]
                    if (key in nonKeys || key.contains('$')) return@forEach
                    if (key !in frenchKeys || key !in arabicKeys) {
                        missing.getOrPut(key) { ArrayList() }.add(file.name)
                    }
                }
            }
        assertTrue("UI strings missing FR/AR translations: ${missing.entries.joinToString { "${it.key} (${it.value.distinct()})" }}", missing.isEmpty())
    }
}
