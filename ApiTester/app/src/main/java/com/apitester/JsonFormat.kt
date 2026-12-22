package com.apitester

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * Re-indents JSON by changing only the whitespace between tokens, so numbers, escapes, key order
 * and duplicate keys stay exactly as the server sent them. It also copes with truncated input.
 */
fun indentJson(source: String): String {
    val out = StringBuilder(source.length + source.length / 4)
    var depth = 0
    var i = 0
    fun newLine() {
        out.append('\n')
        // Capped so that hostile nesting can't produce quadratic output.
        repeat(minOf(depth, 100)) { out.append("  ") }
    }
    while (i < source.length) {
        when (val c = source[i]) {
            '"' -> {
                val start = i++
                while (i < source.length && source[i] != '"') i += if (source[i] == '\\') 2 else 1
                i = minOf(i, source.length - 1)
                out.append(source, start, i + 1)
            }
            '{', '[' -> {
                out.append(c)
                var next = i + 1
                while (next < source.length && source[next].isWhitespace()) next++
                if (next < source.length && source[next] == (if (c == '{') '}' else ']')) {
                    out.append(source[next])
                    i = next
                } else {
                    depth++
                    newLine()
                }
            }
            '}', ']' -> {
                depth = maxOf(0, depth - 1)
                newLine()
                out.append(c)
            }
            ',' -> {
                out.append(c)
                newLine()
            }
            ':' -> out.append(": ")
            else -> if (!c.isWhitespace()) out.append(c)
        }
        i++
    }
    return out.toString()
}

/** Returns a short description of what is wrong with [text], or null if it is valid JSON. */
fun jsonError(text: String): String? = try {
    Json.parseToJsonElement(text)
    null
} catch (e: SerializationException) {
    e.message?.lineSequence()?.first() ?: "Invalid JSON"
}
