package org.dzrate.app.core

import java.util.Locale

/** Tiny dependency-free JSON reader/writer (org.json is stubbed in JVM tests). */
object Json {
    class ParseException(message: String) : RuntimeException(message)

    fun parse(text: String): Any? = Parser(text).parseDocument()

    fun stringify(value: Any?, pretty: Boolean = false): String {
        val sb = StringBuilder()
        write(value, sb, if (pretty) 0 else -1)
        return sb.toString()
    }

    private fun write(value: Any?, sb: StringBuilder, indent: Int) {
        when (value) {
            null -> sb.append("null")
            is String -> writeString(value, sb)
            is Boolean -> sb.append(if (value) "true" else "false")
            is Number -> {
                val d = value.toDouble()
                if (!d.isFinite()) sb.append("null")
                else if (value is Long || value is Int) sb.append(value.toString())
                else if (d == Math.floor(d) && Math.abs(d) < 1e15) sb.append(d.toLong().toString())
                else sb.append(String.format(Locale.US, "%.10f", d).trimEnd('0').trimEnd('.'))
            }
            is Map<*, *> -> {
                if (value.isEmpty()) {
                    sb.append("{}")
                    return
                }
                sb.append('{')
                var first = true
                for ((k, v) in value) {
                    if (!first) sb.append(',')
                    first = false
                    newline(sb, indent, indent + 1)
                    writeString(k.toString(), sb)
                    sb.append(if (indent >= 0) ": " else ":")
                    write(v, sb, if (indent >= 0) indent + 1 else -1)
                }
                newline(sb, indent, indent)
                sb.append('}')
            }
            is List<*> -> {
                if (value.isEmpty()) {
                    sb.append("[]")
                    return
                }
                sb.append('[')
                var first = true
                for (v in value) {
                    if (!first) sb.append(',')
                    first = false
                    newline(sb, indent, indent + 1)
                    write(v, sb, if (indent >= 0) indent + 1 else -1)
                }
                newline(sb, indent, indent)
                sb.append(']')
            }
            else -> writeString(value.toString(), sb)
        }
    }

    private fun newline(sb: StringBuilder, indent: Int, level: Int) {
        if (indent >= 0) {
            sb.append('\n')
            repeat(level * 2) { sb.append(' ') }
        }
    }

    private fun writeString(s: String, sb: StringBuilder) {
        sb.append('"')
        for (ch in s) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                else -> if (ch.code < 0x20) {
                    sb.append(String.format(Locale.US, "\\u%04x", ch.code))
                } else {
                    sb.append(ch)
                }
            }
        }
        sb.append('"')
    }

    private class Parser(private val text: String) {
        private var pos = 0

        fun parseDocument(): Any? {
            skipWs()
            val result = readValue()
            skipWs()
            return result
        }

        private fun skipWs() {
            while (pos < text.length && text[pos].let { it == ' ' || it == '\n' || it == '\r' || it == '\t' }) {
                pos++
            }
        }

        private fun fail(msg: String): Nothing = throw ParseException("$msg at $pos")

        private fun readValue(): Any? {
            skipWs()
            if (pos >= text.length) fail("Unexpected end")
            return when (val c = text[pos]) {
                '{' -> readObject()
                '[' -> readArray()
                '"' -> readString()
                't' -> { expect("true"); true }
                'f' -> { expect("false"); false }
                'n' -> { expect("null"); null }
                else -> if (c == '-' || c.isDigit()) readNumber() else fail("Unexpected '$c'")
            }
        }

        private fun expect(word: String) {
            if (!text.startsWith(word, pos)) fail("Expected $word")
            pos += word.length
        }

        private fun readObject(): Map<String, Any?> {
            pos++ // {
            val out = LinkedHashMap<String, Any?>()
            skipWs()
            if (pos < text.length && text[pos] == '}') {
                pos++
                return out
            }
            while (true) {
                skipWs()
                if (pos >= text.length || text[pos] != '"') fail("Expected string key")
                val key = readString()
                skipWs()
                if (pos >= text.length || text[pos] != ':') fail("Expected ':'")
                pos++
                out[key] = readValue()
                skipWs()
                if (pos >= text.length) fail("Unterminated object")
                when (text[pos]) {
                    ',' -> pos++
                    '}' -> { pos++; return out }
                    else -> fail("Expected ',' or '}'")
                }
            }
        }

        private fun readArray(): List<Any?> {
            pos++ // [
            val out = ArrayList<Any?>()
            skipWs()
            if (pos < text.length && text[pos] == ']') {
                pos++
                return out
            }
            while (true) {
                out.add(readValue())
                skipWs()
                if (pos >= text.length) fail("Unterminated array")
                when (text[pos]) {
                    ',' -> pos++
                    ']' -> { pos++; return out }
                    else -> fail("Expected ',' or ']'")
                }
            }
        }

        private fun readString(): String {
            pos++ // opening quote
            val sb = StringBuilder()
            while (pos < text.length) {
                val c = text[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= text.length) fail("Unterminated escape")
                        when (val e = text[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > text.length) fail("Bad unicode escape")
                                val hex = text.substring(pos, pos + 4)
                                pos += 4
                                sb.append(hex.toInt(16).toChar())
                            }
                            else -> fail("Bad escape '\\$e'")
                        }
                    }
                    else -> sb.append(c)
                }
            }
            fail("Unterminated string")
        }

        private fun readNumber(): Number {
            val start = pos
            if (text[pos] == '-') pos++
            while (pos < text.length && text[pos].isDigit()) pos++
            var isFloat = false
            if (pos < text.length && text[pos] == '.') {
                isFloat = true
                pos++
                while (pos < text.length && text[pos].isDigit()) pos++
            }
            if (pos < text.length && (text[pos] == 'e' || text[pos] == 'E')) {
                isFloat = true
                pos++
                if (pos < text.length && (text[pos] == '+' || text[pos] == '-')) pos++
                while (pos < text.length && text[pos].isDigit()) pos++
            }
            val raw = text.substring(start, pos)
            return if (isFloat) raw.toDouble() else raw.toLongOrNull() ?: raw.toDouble()
        }
    }
}

@Suppress("UNCHECKED_CAST")
fun Any?.asStringMap(): Map<String, Any?>? = this as? Map<String, Any?>
fun Any?.asListValue(): List<Any?>? = this as? List<Any?>
fun Any?.asNumber(): Double? = when (this) {
    is Number -> toDouble()
    is String -> replace(',', '.').trim().toDoubleOrNull()
    else -> null
}
