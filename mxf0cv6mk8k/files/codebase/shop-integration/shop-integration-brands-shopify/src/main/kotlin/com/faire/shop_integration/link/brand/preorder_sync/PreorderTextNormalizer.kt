package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.common.stripAccents
import java.text.Normalizer

internal object PreorderTextNormalizer {
    // Matches runs of characters that are not letters, combining marks (accents) or digits in any script.
    // These runs are treated as word separators.
    private val NON_ALPHANUMERIC_RUN = Regex("[^\\p{L}\\p{M}\\p{N}]+")

    fun words(text: String): List<String> {
        return Normalizer.normalize(text.stripAccents(), Normalizer.Form.NFC)
            .lowercase()
            .replace(NON_ALPHANUMERIC_RUN, " ")
            .split(" ")
            .filter { it.isNotEmpty() }
    }

    fun compact(text: String): String = words(text).joinToString("")
}
