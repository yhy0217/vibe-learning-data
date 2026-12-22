package com.faire.catalogs.bulk_products.images

import java.text.Normalizer

private const val SEPARATOR = ' '
private val SEPARATOR_RUN_REGEX = Regex("""(?U)[\s_-]+""")

/**
 * Folds photo names, SKUs and product names into one comparable form, so the automatic photo rules can tell that
 * `AD2477-VR_BLACK.jpg` names the option SKU `AD2477-VR-BLACK`. It is not the staging key: uploads are still stored and
 * matched to image cells under today's file-name form, and the rules derive this form from it.
 *
 * Only space, `_` and `-` separate tokens, so `B1 (3)` has the token `(3)` while `B1(3)` is one token. Only a final
 * extension from the image cell parser's list is removed, in any case, so `a.jpg.jpg` keeps `a.jpg` and `AB.123` keeps
 * its dot.
 */
object PhotoNameNormalizer {
    /** Returns null for a name with nothing left to compare, which therefore identifies nothing. */
    fun normalize(name: String): String? {
        val folded = Normalizer.normalize(name, Normalizer.Form.NFKC).lowercase().trim()
        val withoutExtension = folded.takeUnless(ImageCellParser::hasImageExtension) ?: folded.substringBeforeLast('.')
        return SEPARATOR_RUN_REGEX.replace(withoutExtension, SEPARATOR.toString()).trim().ifEmpty { null }
    }

    fun tokens(normalized: String): List<String> = normalized.split(SEPARATOR)

    fun joinTokens(tokens: List<String>): String = tokens.joinToString(SEPARATOR.toString())

    fun isSeparator(char: Char): Boolean = char == SEPARATOR

    /**
     * A stem of digits alone, such as a camera counter, is likely to collide with another product's number, so the
     * rules match it only under [DigitsOnlyPhotoStemGuard].
     */
    fun isDigitsOnly(normalized: String): Boolean = normalized.all { it.isDigit() || it == SEPARATOR }
}
