package com.faire.catalogs.bulk_products.images

import com.faire.catalogs.bulk_products.settings.BulkImageMatcher

private const val STYLE_GROUP = 0
private const val PRODUCT_NAME_GROUP = 1
private const val FIRST_OPTION_GROUP = 2
private const val NO_SUFFIX_RANK = 0
private const val NUMERIC_SUFFIX_RANK = 1
private const val WORD_SUFFIX_RANK = 2
private val NUMERIC_SUFFIX_REGEX = Regex("""(\d+)|\((\d+)\)""")

/**
 * Where one assigned photo sits among its product's photos. [group] puts photos of the whole product (its style, then
 * its name) before photos of single options, in option order. [suffix] is the tokens after the identifier the photo
 * was matched by, empty when its whole stem was the identifier or the name. [significantDigits] and [suffixRank] are
 * read from [suffix] once, so sorting a product's photos does not parse a suffix on every comparison.
 */
internal data class PhotoPlacement(val key: String, val group: Int, val suffix: List<String>) {
    /** The suffix's number without leading zeros, or null when the suffix is not a single number. */
    val significantDigits: String? = significantDigitsOf(suffix)
    val suffixRank: Int = when {
        suffix.isEmpty() -> NO_SUFFIX_RANK
        significantDigits != null -> NUMERIC_SUFFIX_RANK
        else -> WORD_SUFFIX_RANK
    }

    private fun significantDigitsOf(suffix: List<String>): String? {
        val match = suffix.singleOrNull()?.let(NUMERIC_SUFFIX_REGEX::matchEntire) ?: return null
        return match.groupValues.drop(1).first { it.isNotEmpty() }.trimStart('0')
    }
}

/**
 * Brands number a product's photos in the order they want them shown, with the hero first and unnumbered, and the
 * first photo becomes the hero. So within a group an unnumbered photo comes first, then numbered ones by value (`9`
 * before `10`, `02` equal to `2`, `(2)` equal to `_2`), then named views such as `front` by file name.
 */
internal object PhotoOrder {
    /** Comparing the digits without leading zeros by length, then text, orders numbers of any size by value. */
    val comparator: Comparator<PhotoPlacement> = compareBy(
        { it.group },
        { it.suffixRank },
        { it.significantDigits?.length ?: 0 },
        { it.significantDigits },
        { it.key },
    )

    /**
     * [matcher] is null for the legacy name match. [stem] must be the one [matcher] matched, which a name match does
     * not need. A [BulkImageMatcher.SKU] stem is either an option SKU itself or one with text run on, as
     * [SkuRunOnPhotoMatchRule] reads it. A [BulkImageMatcher.STYLE_CODE] stem is either the style itself or the style
     * with text run on, as [StyleCodeRunOnPhotoMatchRule] reads it, or a first part. A first part sorts with the style,
     * because it is used like a style code. An identifier that is both an option SKU and the style sorts with its
     * option, as its exact match does. A product name followed by an option value, as [OptionValuePhotoMatchRule]
     * reads it, has no identifier split and sorts with the name.
     */
    fun placementOf(
        key: String,
        stem: String?,
        matcher: BulkImageMatcher?,
        identifiers: ProductIdentifiers,
    ): PhotoPlacement {
        val namePlacement = PhotoPlacement(key, PRODUCT_NAME_GROUP, listOf())
        if (stem == null || matcher == null) {
            return namePlacement
        }

        val splits = when (matcher) {
            BulkImageMatcher.SKU -> wholeAndRunOnSplits(stem, identifiers.optionSkus.map(PhotoIdentifier::value))
            BulkImageMatcher.STYLE_CODE -> wholeAndRunOnSplits(stem, stylesOf(identifiers))
            BulkImageMatcher.IDENTIFIER_SUFFIX -> identifierSuffixSplits(stem)
            BulkImageMatcher.NORMALISED_PRODUCT_NAME -> return namePlacement
        }
        return splits.firstNotNullOfOrNull { split ->
            groupOf(split.identifier, identifiers)?.let { PhotoPlacement(key, it, split.suffix) }
        } ?: namePlacement
    }

    /**
     * The whole stem, then each of [runOnIdentifiers] it runs on from, longer first, so a stem that runs on two of them
     * is split after the one it names more fully.
     */
    private fun wholeAndRunOnSplits(stem: String, runOnIdentifiers: List<String>): List<IdentifierSplit> {
        val runOnSplits = runOnIdentifiers.asSequence()
            .sortedByDescending { it.length }
            .mapNotNull { identifier ->
                RunOnPhotoMatchRule.suffixAfter(stem, identifier)?.let { IdentifierSplit(identifier, it) }
            }
        return listOf(IdentifierSplit(stem, listOf())) + runOnSplits
    }

    private fun identifierSuffixSplits(stem: String): List<IdentifierSplit> {
        val tokens = PhotoNameNormalizer.tokens(stem)
        return IdentifierSuffixPhotoMatchRule.prefixTokenCounts(tokens.size).map { count ->
            IdentifierSplit(PhotoNameNormalizer.joinTokens(tokens.take(count)), tokens.drop(count))
        }
    }

    private fun groupOf(identifier: String, identifiers: ProductIdentifiers): Int? {
        val option = identifiers.optionSkus.indexOfFirst { it.value == identifier }
        return when {
            option >= 0 -> FIRST_OPTION_GROUP + option
            identifier in stylesOf(identifiers) -> STYLE_GROUP
            PhotoIdentifier(identifier) in identifiers.firstParts -> STYLE_GROUP
            else -> null
        }
    }

    private fun stylesOf(identifiers: ProductIdentifiers): List<String> {
        return listOfNotNull(identifiers.style?.value, identifiers.exactStyle?.value)
    }

    private data class IdentifierSplit(val identifier: String, val suffix: List<String>)
}
