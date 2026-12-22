package com.faire.catalogs.product_listing_quality.service

import com.faire.common.Token
import com.faire.common.TokenType.IMAGE

/** Pure decision logic for whether a SIP second-image suggestion should tag the selected image. */
internal object SecondImageSuggestionEligibilityResolver {
    // Products with fewer than this many images cannot have a meaningful reorder of their displayed images.
    private const val MIN_IMAGE_COUNT = 3

    /**
     * @param orderedImageTokens the product's direct images in PDP display order, option images excluded (the hero
     *   is not necessarily first).
     * @param hasOptionsWithImages whether any non-deleted option has its own images.
     * @param selectedImageToken the image Data Science wants to tag.
     * @param heroImageToken the product's hero/best image, or null if it has none.
     */
    fun resolve(
        orderedImageTokens: List<Token<IMAGE>>,
        hasOptionsWithImages: Boolean,
        selectedImageToken: Token<IMAGE>,
        heroImageToken: Token<IMAGE>?,
    ): Decision = when {
        selectedImageToken !in orderedImageTokens -> Decision.IMAGE_NOT_ON_PRODUCT
        orderedImageTokens.size < MIN_IMAGE_COUNT -> Decision.TOO_FEW_IMAGES
        // With option images the PDP rotates images per option, so the order changes for at least some options.
        hasOptionsWithImages -> Decision.APPLY
        // Without option images, tagging the image already shown first or second would not change the order.
        selectedImageToken == heroImageToken ||
            selectedImageToken == orderedImageTokens.firstOrNull { it != heroImageToken } -> Decision.ORDER_UNCHANGED
        else -> Decision.APPLY
    }

    enum class Decision {
        IMAGE_NOT_ON_PRODUCT,
        TOO_FEW_IMAGES,
        ORDER_UNCHANGED,
        APPLY,
    }
}
