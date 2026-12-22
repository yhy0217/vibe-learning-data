package com.faire.catalogs.bulk_products.images

private const val MIN_LETTERS_AND_DIGITS_TO_CLAIM_BY_SUFFIX = 5

/**
 * An identifier in [PhotoNameNormalizer] form. A short one, under five letters and digits, is too common to claim a
 * photo whose name only starts with it, though it still competes for that photo.
 */
data class PhotoIdentifier(val value: String) {
    val isShort: Boolean = value.count { it.isLetterOrDigit() } < MIN_LETTERS_AND_DIGITS_TO_CLAIM_BY_SUFFIX
}

/**
 * The names a brand's photo files can carry for one product: each option SKU, the style identifier, the code brands
 * such as N41 users name photos by when one photo shows every colour of a style, and the first parts of its
 * multi-token option SKUs, which brands name photos by when every option shares one colour. A first part is used like
 * a style code only when no other product of the sheet has it, which [PhotoMatchIndex] decides.
 *
 * [exactStyle] is the style the sheet gave for the product, next to the [style] guessed from its option SKUs. Brands
 * can name photos by either, so both identify the product, and they are kept apart so a rule can tell a style the
 * brand's system named from a guessed one.
 */
data class ProductIdentifiers(
    val optionSkus: Set<PhotoIdentifier>,
    val style: PhotoIdentifier?,
    val firstParts: Set<PhotoIdentifier> = setOf(),
    val exactStyle: PhotoIdentifier? = null,
)

object ProductIdentifierDeriver {
    /**
     * Blank SKUs and SKUs that fold to nothing identify no option, and repeats of one SKU count once, so a product
     * needs two distinct SKUs to have a style identifier. The style identifier is the longest run of whole tokens all
     * SKUs start with, so `X-DARK-RED` and `X-DARK-BLUE` give `x dark`, and `ABC` and `ABD` give none. It may equal one
     * of the product's own SKUs, which names the same product and changes no decision. A first part is the first token
     * of a SKU of two or more tokens, so `AD2477-VR-BLACK` gives `ad2477` and the single-token `AD2477` gives none.
     *
     * The derived style is a guess: a one-SKU product has none, and colours sharing a token, as in `AD2477-VR-BLACK`
     * and `AD2477-VR-RED`, make it too long. So an [exactStyle] from the sheet that folds to some text is kept as well,
     * even for a product with one SKU, while the derived style still matches the photos brands name after it.
     */
    fun derive(skus: List<String?>, exactStyle: String? = null): ProductIdentifiers {
        val optionSkus = skus.mapNotNullTo(linkedSetOf()) { sku -> sku?.let(PhotoNameNormalizer::normalize) }
        return ProductIdentifiers(
            optionSkus = optionSkus.mapTo(linkedSetOf(), ::PhotoIdentifier),
            style = styleIdentifier(optionSkus)?.let(::PhotoIdentifier),
            firstParts = firstParts(optionSkus).mapTo(linkedSetOf(), ::PhotoIdentifier),
            exactStyle = exactStyle?.let(PhotoNameNormalizer::normalize)?.let(::PhotoIdentifier),
        )
    }

    private fun firstParts(optionSkus: Set<String>): List<String> {
        return optionSkus.mapNotNull { sku -> PhotoNameNormalizer.tokens(sku).takeIf { it.size >= 2 }?.first() }
    }

    private fun styleIdentifier(optionSkus: Set<String>): String? {
        if (optionSkus.size < 2) {
            return null
        }

        val sharedTokens = optionSkus.map(PhotoNameNormalizer::tokens).reduce { shared, tokens ->
            shared.asSequence().zip(tokens.asSequence())
                .takeWhile { (left, right) -> left == right }
                .map { it.first }
                .toList()
        }
        return sharedTokens.takeIf { it.isNotEmpty() }?.let(PhotoNameNormalizer::joinTokens)
    }
}
