package com.faire.catalogs.product_listing_quality.service

import com.faire.common.Token
import com.faire.common.TokenType.IMAGE

/** Pure decision logic for whether an image-ordering suggestion should tag the suggested images. */
internal object ImageOrderingSuggestionValidator {
    /** @param productImageTokens the product's direct images, option images excluded. */
    fun validate(
        productImageTokens: Set<Token<IMAGE>>,
        suggestedImageTokens: List<Token<IMAGE>>,
        heroImageToken: Token<IMAGE>?,
    ): Decision = when {
        suggestedImageTokens.distinct().size != suggestedImageTokens.size -> Decision.DUPLICATE_IMAGES
        !productImageTokens.containsAll(suggestedImageTokens) -> Decision.IMAGE_NOT_ON_PRODUCT
        // The hero keeps the first slot, so it cannot also fill a suggested one.
        heroImageToken in suggestedImageTokens -> Decision.HERO_IMAGE_SUGGESTED
        else -> Decision.APPLY
    }

    enum class Decision {
        DUPLICATE_IMAGES,
        IMAGE_NOT_ON_PRODUCT,
        HERO_IMAGE_SUGGESTED,
        APPLY,
    }
}
