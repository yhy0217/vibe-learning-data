package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.common.mapNotNullToSet

internal class PreorderKeywords private constructor(val compactKeywords: Set<String>) {
    val maxKeywordLength: Int = compactKeywords.maxOfOrNull { it.length } ?: 0

    operator fun plus(other: PreorderKeywords): PreorderKeywords =
        PreorderKeywords(compactKeywords + other.compactKeywords)

    companion object {
        fun of(keywords: Collection<String>): PreorderKeywords {
            return PreorderKeywords(
                keywords.mapNotNullToSet { keyword -> PreorderTextNormalizer.compact(keyword).ifEmpty { null } },
            )
        }
    }
}

internal data class KeywordMatch(
    val compactKeyword: String,
    val wordsAfterMatch: Int,
)

/**
 * Matches a brand's preorder keywords against Shopify product text.
 *
 * Text and keywords have accents removed (`stripAccents`), so "precommande" matches "Précommande". They are then
 * NFC-normalized, lowercased and split into words on runs of characters that are not letters, combining marks or
 * digits. Input must be plain text: callers strip HTML first.
 */
internal object PreorderKeywordMatcher {
    /**
     * Whether any keyword appears in [text] as one or more consecutive whole words. The words are joined without
     * separators before comparing, so "Pre-Order" and "pre order" match "preorder", but "Preordered" does not.
     */
    fun matchesAny(text: String, keywords: PreorderKeywords): Boolean {
        val words = PreorderTextNormalizer.words(text)
        return words.indices.any { startIndex ->
            keywordMatchesStartingAtIndex(words, startIndex, keywords).isNotEmpty()
        }
    }

    /**
     * Whether the whole [value] equals a keyword after the same normalization, used for tags. "Pre-Order" equals
     * "preorder", but "Preorder - March" does not.
     */
    fun equalsAny(value: String, keywords: PreorderKeywords): Boolean {
        return PreorderTextNormalizer.compact(value) in keywords.compactKeywords
    }

    /**
     * The keyword match in the [words] list that ends last, and how many words come after it. null when no keyword
     * matches.
     *
     * Example: keywords ["soon", "preorder"] and words ["coming", "soon", "pre", "order", "now", "expected"]
     * gives "preorder" with 2 words after it, "now" and "expected".
     */
    fun lastKeywordMatch(words: List<String>, keywords: PreorderKeywords): KeywordMatch? {
        val lastMatch = words.indices
            .flatMap { startIndex -> keywordMatchesStartingAtIndex(words, startIndex, keywords) }
            .maxByOrNull { match -> match.last }
            ?: return null
        return KeywordMatch(
            compactKeyword = words.subList(lastMatch.first, lastMatch.last + 1).joinToString(""),
            wordsAfterMatch = words.size - 1 - lastMatch.last,
        )
    }

    /**
     * The keyword matches in [words] whose first word is at [startIndex]. Each match is the range of word indexes it
     * covers, from its first word to its last word inclusive: "pre", "order" at indexes 2 and 3 matching "preorder"
     * gives 2..3. Empty when no keyword match begins at [startIndex].
     */
    private fun keywordMatchesStartingAtIndex(
        words: List<String>,
        startIndex: Int,
        keywords: PreorderKeywords,
    ): List<IntRange> {
        val matches = mutableListOf<IntRange>()
        val joinedWords = StringBuilder()
        for (endIndex in startIndex until words.size) {
            joinedWords.append(words[endIndex])
            if (joinedWords.length > keywords.maxKeywordLength) break
            if (joinedWords.toString() in keywords.compactKeywords) matches += startIndex..endIndex
        }
        return matches
    }
}
