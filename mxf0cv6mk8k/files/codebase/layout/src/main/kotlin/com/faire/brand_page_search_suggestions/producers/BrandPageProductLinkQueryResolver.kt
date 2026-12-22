package com.faire.brand_page_search_suggestions.producers

import java.text.Normalizer

private val ACCENT_MARKS = Regex("\\p{M}+")

/**
 * Works out the brand search query (`bQ`) to carry on a product suggestion link, so the back link from the product page
 * returns to a search that matches the clicked product.
 *
 * Each typed word is replaced with the first product name word it is a prefix of, in product name order
 * ("go" + "Goose Stuffy" -> "goose"). A typed word with no matching product name word is passed through unchanged.
 */
internal object BrandPageProductLinkQueryResolver {
    fun resolve(typedQuery: String, productName: String): String {
        val typedWords = typedQuery.splitIntoWords()
        if (typedWords.isEmpty()) {
            return typedQuery.trim()
        }
        val nameWords = productName.splitIntoWords()
            .asSequence()
            .map { it.trim { character -> !character.isLetterOrDigit() } }
            .filter { it.isNotEmpty() }
            .distinctBy { it.folded() }
            .toList()

        val replacements = typedWords.map { typedWord ->
            val prefix = typedWord.trim { !it.isLetterOrDigit() }.folded()
            nameWords.firstOrNull { prefix.isNotEmpty() && it.folded().startsWith(prefix) }?.lowercase() ?: typedWord
        }
        return replacements.joinToString(" ")
    }

    private fun String.splitIntoWords(): List<String> {
        return trim().split(' ', '\t', '\n', '\r', '\u000B', '\u000C')
            .filter { it.isNotEmpty() }
    }

    private fun String.folded(): String {
        return Normalizer.normalize(lowercase(), Normalizer.Form.NFD).replace(ACCENT_MARKS, "")
    }
}
