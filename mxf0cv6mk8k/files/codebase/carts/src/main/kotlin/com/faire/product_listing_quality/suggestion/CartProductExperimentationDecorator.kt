package com.faire.product_listing_quality.suggestion

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product_listing_quality.ExperimentationStatus
import com.faire.product_listing_quality.ListingQualityProductExperimentation
import com.faire.product_listing_quality.suggestion.ListingQualityProductDecorationMetrics.Labels.ENTITY
import com.faire.proto.carts.CartItemV2
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Decorator that changes product contents for cart entities (e.g. CartItemV2) based on experimentation setups.
 */
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@Singleton
internal class CartProductExperimentationDecorator @Inject internal constructor(
    private val productExperimentation: ListingQualityProductExperimentation,
) : ProductExperimentationDecorator {
    /**
     * Decorates the given list of CartItemV2 with product content suggestions based on experimentation setups.
     *
     * This method does not assign the retailer to the experiments, it only decorates the cart items based on the
     * existing experimentation. This is used when the bucketing needs to be done in a different component other
     * than backend (e.g. frontend).
     */
    fun decorate(
        items: List<CartItemV2>,
        suggestions: Map<Token<TokenType.PRODUCT>, ProductContentSuggestion>,
        showVerticalImageryByBrand: Map<Token<BRAND>, Boolean> = mapOf(),
        optionImageIndices: Set<Int> = setOf(),
    ): List<CartItemV2> {
        val experiment = productExperimentation.getAllExperiments()
        if (experiment == null || experiment.hasNoEnabledExperiments()) {
            return items
        }
        return decorateWithExperiment(
            items = items,
            suggestions = suggestions,
            experiment = experiment,
            showVerticalImageryByBrand = showVerticalImageryByBrand,
            optionImageIndices = optionImageIndices,
        )
    }

    companion object {
        fun decorateWithExperiment(
            items: List<CartItemV2>,
            suggestions: Map<Token<TokenType.PRODUCT>, ProductContentSuggestion>,
            experiment: ExperimentationStatus,
            showVerticalImageryByBrand: Map<Token<BRAND>, Boolean> = mapOf(),
            optionImageIndices: Set<Int> = setOf(),
        ): List<CartItemV2> {
            ListingQualityProductDecorationMetrics.record(suggestions.size, ENTITY.withValue("CartItem"))
            return items.mapIndexed { index, item ->
                val productToken = item.productToken?.toToken<TokenType.PRODUCT>()
                val suggestion = productToken?.let { suggestions[it] }?.removeHisForMultipleOptions()
                if (suggestion == null || suggestion.hasNoSuggestion()) {
                    return@mapIndexed item
                }
                val toVertical = showVerticalImageryByBrand[item.brandToken?.toToken<BRAND>()] == true
                val imageToUse = if (index in optionImageIndices) {
                    item.image
                } else {
                    ProductExperimentationDecorator.applyHeroSuggestion(
                        currentImage = item.image,
                        suggestion = suggestion,
                        experiment = experiment,
                        toVertical = toVertical,
                    )
                }
                val nameToUse = ProductExperimentationDecorator.applyTitleSuggestion(
                    currentTitle = item.name,
                    suggestion = suggestion,
                    experiment = experiment,
                ) ?: item.name
                item.copy(image = imageToUse, name = nameToUse)
            }
        }
    }
}
