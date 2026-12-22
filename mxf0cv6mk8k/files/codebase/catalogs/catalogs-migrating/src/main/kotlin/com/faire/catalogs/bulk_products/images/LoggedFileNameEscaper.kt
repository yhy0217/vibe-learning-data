package com.faire.catalogs.bulk_products.images

private const val MAX_LOGGED_CODE_POINTS = 100
private val ESCAPED_TYPES = setOf(
    Character.FORMAT,
    Character.LINE_SEPARATOR,
    Character.PARAGRAPH_SEPARATOR,
    Character.SURROGATE,
).mapTo(mutableSetOf()) { it.toInt() }

/**
 * Brand-chosen file names reach logs only through this, as a structured field. A name can be long, or hold line breaks
 * that would split one log event in two, or invisible marks such as U+202E or the tag characters that make the logged
 * text read differently from what is stored. So a name is cut to its first 100 code points, never inside a surrogate
 * pair, and every control, format, line or paragraph separator and lone surrogate is written as `\uXXXX`, or as
 * `\u{XXXXX}` above U+FFFF.
 */
object LoggedFileNameEscaper {
    fun escape(utf8FileName: String): String {
        return buildString {
            var index = 0
            var codePointCount = 0
            while (index < utf8FileName.length && codePointCount < MAX_LOGGED_CODE_POINTS) {
                val codePoint = utf8FileName.codePointAt(index)
                appendEscaped(codePoint)
                index += Character.charCount(codePoint)
                codePointCount++
            }
        }
    }
}

private fun StringBuilder.appendEscaped(codePoint: Int) {
    when {
        !isEscaped(codePoint) -> appendCodePoint(codePoint)
        Character.isBmpCodePoint(codePoint) -> append("\\u%04x".format(codePoint))
        else -> append("\\u{%x}".format(codePoint))
    }
}

private fun isEscaped(codePoint: Int): Boolean {
    return Character.isISOControl(codePoint) || Character.getType(codePoint) in ESCAPED_TYPES
}
