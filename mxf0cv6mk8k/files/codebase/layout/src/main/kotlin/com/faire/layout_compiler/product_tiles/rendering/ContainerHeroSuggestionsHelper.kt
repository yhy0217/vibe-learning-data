package com.faire.layout_compiler.product_tiles.rendering

import com.faire.localization.LocaleKey
import com.faire.product_listing_quality.suggestion.ApplicableProductContentSuggestion
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion
import com.faire.product_listing_quality.suggestion.SuggestionApplicabilityContext
import com.faire.product_listing_quality.suggestion.filter
import com.faire.proto.data.Image

/** The suggestion that is applicable to the hero a container's tile shows. */
internal object ContainerHeroSuggestionsHelper {
    fun applicableSuggestion(
        suggestion: ProductContentSuggestion,
        currentImage: Image?,
        localeKey: LocaleKey,
        usePortrait: Boolean,
    ): ApplicableProductContentSuggestion? {
        return suggestion.filter(
            context = SuggestionApplicabilityContext(
                localeKey = localeKey,
                currentPlaintextDescription = null,
                currentImage = currentImage,
                toVertical = usePortrait,
                isVerticalInCatNav = false, // deprecated
            ),
            recordMetrics = false,
        )
    }
}
