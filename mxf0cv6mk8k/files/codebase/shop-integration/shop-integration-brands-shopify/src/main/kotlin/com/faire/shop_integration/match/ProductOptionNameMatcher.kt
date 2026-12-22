package com.faire.shop_integration.match

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val EMPTY_DEFAULT_OPTION_NAME = ""
private val DEFAULT_OPTION_NAMES = setOf(EMPTY_DEFAULT_OPTION_NAME, "Default Title")
private const val WHITESPACE_DELIMITER = " "

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_LINKING)
internal class ProductOptionNameMatcher @Inject internal constructor() {
    /**
     * Find all the matches between the product option names of the two maps. Two option names match if they contain the
     * same set of unique words, taken from splitting the option name by whitespace and mapping all default option names
     * to the same value.
     *
     * Sets of unique words in an option name must be unique across the values of
     * identifierToOptionName, and unique across the values of otherIdentifierToOptionName. Otherwise, we would not know
     * which of the values to match with.
     *
     * Ex. "Default Title" and "" are considered the same option name
     *
     * @param identifierToOptionName - map of identifiers to option name
     * @param otherIdentifierToOptionName - map of other identifiers to option name
     *
     * @return a List of pairs of identifiers in identifierToOptionName and otherIdentifierToOptionName, where their
     * corresponding option names match.
     */
    fun <S, T> findAllMatches(
        identifierToOptionName: Map<S, String>,
        otherIdentifierToOptionName: Map<T, String>,
    ): List<Pair<S, T>> {
        val wordsInIdentifierToOptionNameToIdentifier = identifierToOptionName.toWordsToIdentifierMap()
        val wordsInOtherIdentifierToOptionNameToIdentifier = otherIdentifierToOptionName.toWordsToIdentifierMap()

        val matches = mutableListOf<Pair<S, T>>()

        for ((words, identifier) in wordsInIdentifierToOptionNameToIdentifier) {
            val otherIdentifier = wordsInOtherIdentifierToOptionNameToIdentifier[words]
            if (otherIdentifier != null) {
                matches.add(identifier to otherIdentifier)
            }
        }

        return matches
    }

    private fun String.toUniqueWords(): Set<String> {
        return if (this in DEFAULT_OPTION_NAMES) {
            setOf(EMPTY_DEFAULT_OPTION_NAME)
        } else {
            split(WHITESPACE_DELIMITER).toSet()
        }
    }

    private fun <I> Map<I, String>.toWordsToIdentifierMap(): Map<Set<String>, I> {
        return this.entries
            .asSequence()
            .groupBy({ it.value.toUniqueWords() }, { it.key })
            .filter {
                // this filter removes any product options with duplicate names, for example, if a product has two options
                // that allows the same values, it's possible to have the same option name for both options because we ignore
                // the order of the words in the option name.
                // To solve this issue, we need to start considering the product option variation sets instead of only the
                // option name that contains only the variation values.
                it.value.size == 1
            }
            .mapValues { it.value.single() }
    }
}
