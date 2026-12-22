package com.faire.carts

import com.faire.common.nullIfEmpty
import com.faire.product.ProductOptionVariation
import com.faire.proto.data.ProductVariationType

/**
 * One product option's style key, and the unit the style key cache stores.
 *
 * A wrapper rather than the nullable string on its own because the cache cannot hold a null value, and null
 * is the right key for an option with no style attributes.
 */
internal data class StyleKeyCandidate(
    val styleKey: String?,
)

/**
 * Style identity for open-sizing grouping, derived from replicated product option variations.
 *
 * Cart groups items that are the same style in different sizes to enforce the product's
 * `perStyleMinOrderQuantity`. A product option token is per size, so the style has to come from the
 * variations: the non-SIZE `(name, value)` pairs are what distinguishes one style from another. Those pairs
 * are replicated source text rather than translations, so grouping does not depend on a localization store.
 */
internal object StyleKeyDerivation {
    // Unit separator, written as an escape on purpose: a literal control character is invisible and gets
    // silently dropped when this block is copied, leaving an empty separator and unreadable keys.
    private const val STYLE_KEY_PAIR_SEPARATOR = "\u001F"

    /**
     * This option's style key, or null when it has no non-SIZE variations to build one from.
     *
     * Sorted on variation name, matching `ProductOptionVariationComposer`, so a key orders its pairs the way
     * the composed style name orders its values. Each pair carries its name alongside its value, so two
     * options whose variations differ only in which attribute holds a value do not collide.
     *
     * A null key is a real answer, not a missing one: an option whose only variation is a size has no style
     * attributes, so every size of it shares the null key and groups together.
     */
    fun candidateKeyFor(variations: List<ProductOptionVariation>): String? {
        return variations
            .filterNot { it.type == ProductVariationType.SIZE }
            .sortedBy { it.name }
            .joinToString(STYLE_KEY_PAIR_SEPARATOR) { "${it.name}=${it.value}" }
            .nullIfEmpty()
    }
}
