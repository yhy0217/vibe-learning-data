package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.images.selectPrimaryImage
import com.faire.pdp.producers.ClientRendersVerticalImagery
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_listing_quality.ListingQualityProductExperimentation
import com.faire.product_listing_quality.suggestion.ApplicableProductContentSuggestion
import com.faire.product_listing_quality.suggestion.ContentSuggestionType
import com.faire.product_listing_quality.suggestion.modelVersionsForAssignment
import com.faire.proto.data.Product
import com.faire.proto.data.ProductPageResponse.PdpProduct
import com.faire.settings.definitions.ExperimentSetting
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Resolves the listing-quality experiments the page should record assignment for.
 *
 * This reads a setting per configured hero, description, title, enriched-images, and PDP sections experiment, so it
 * stays off the request thread: an inlined node blocks submission of the rest of the PDP graph while that I/O runs.
 */
@Singleton
internal class ListingQualitySettingsToAssignProducer @Inject constructor(
    private val listingQualityProductExperimentation: ListingQualityProductExperimentation,
) : Producer {
    @Produces
    fun produces(
        productToken: Token<PRODUCT>,
        applicableSuggestion: ApplicableProductContentSuggestion?,
        visuals: PdpProduct.Visuals,
        product: Product,
        @ClientRendersVerticalImagery clientRendersVerticalImagery: Boolean,
    ): ListingQualitySettingsToAssign {
        val experiments = listingQualityProductExperimentation.getAllExperiments()
            ?: return ListingQualitySettingsToAssign(listOf())
        val suggestions = listOfNotNull(applicableSuggestion?.suggestion)
        val currentImagesByProductToken = mapOf(productToken to visuals.images.selectPrimaryImage())
        val shownImagesByProductToken = mapOf(productToken to visuals.images)
        val shownOptionImagesByProductToken = mapOf(productToken to product.options.flatMap { it.images })
        val modelVersions = suggestions.modelVersionsForAssignment(
            currentImagesByProductToken = currentImagesByProductToken,
            experiment = experiments,
            toVertical = visuals.showVerticalImage == true && clientRendersVerticalImagery,
            shownImagesByProductToken = shownImagesByProductToken,
            shownOptionImagesByProductToken = shownOptionImagesByProductToken,
        )
        return ListingQualitySettingsToAssign(
            listingQualityProductExperimentation.getCurrentExperiments(
                modelVersions = modelVersions,
                suggestionTypes = ContentSuggestionType.All,
            ).toList(),
        )
    }

    data class ListingQualitySettingsToAssign(
        val settings: List<ExperimentSetting<*, *>>,
    )
}
