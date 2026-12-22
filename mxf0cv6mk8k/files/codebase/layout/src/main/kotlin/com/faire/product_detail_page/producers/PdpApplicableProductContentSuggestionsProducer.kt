package com.faire.product_detail_page.producers

import com.faire.category.ProductCategoryPathIdentifierFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.selectPrimaryImage
import com.faire.layout.persistence.ListingQualityBrandFeatureExclusionQueries
import com.faire.localization.LocaleKey
import com.faire.pdp.producers.ClientRendersVerticalImagery
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_listing_quality.suggestion.ApplicableProductContentSuggestion
import com.faire.product_listing_quality.suggestion.CategoryPathC1Resolver
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion
import com.faire.product_listing_quality.suggestion.SuggestionApplicabilityContext
import com.faire.product_listing_quality.suggestion.filter
import com.faire.proto.data.Product
import com.faire.proto.data.ProductPageResponse.PdpProduct
import com.faire.proto.data.ProductTaxonomyAttributeValues
import com.faire.proto.product_listing_quality.BrandFeatureExclusionType.DESCRIPTION_FORMATTING
import com.faire.settings.CoreProductListingQualitySettings.ENABLE_FOCUS_ON_HIS_STACKING_261130
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCT_LISTING_QUALITY)

@Singleton
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class PdpApplicableProductContentSuggestionsProducer @Inject constructor(
    private val productCategoryPathIdentifierFetcher: ProductCategoryPathIdentifierFetcher,
    private val settings: Settings,
    private val transactor: Transactor,
) : Producer {
    @Produces
    fun produces(
        suggestion: ProductContentSuggestion?,
        localeKey: LocaleKey,
        onDemandTranslatedDescription: OnDemandTranslatedDescriptionProducer.OnDemandTranslatedDescription,
        visuals: PdpProduct.Visuals,
        product: Product,
        attributeValues: List<ProductTaxonomyAttributeValues>,
        @ClientRendersVerticalImagery clientRendersVerticalImagery: Boolean,
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
    ): ApplicableProductContentSuggestion? {
        val descriptionFormattingExcluded = suggestion?.markdownDescription != null &&
            isDescriptionFormattingExcluded(brandToken)
        return suggestion?.filter(
            SuggestionApplicabilityContext(
                localeKey = localeKey,
                currentPlaintextDescription = onDemandTranslatedDescription.description?.translated,
                currentImage = visuals.images.selectPrimaryImage(),
                toVertical = visuals.showVerticalImage == true && clientRendersVerticalImagery,
                isVerticalInCatNav = false,
                shownImages = visuals.images,
                shownOptionImages = product.options.flatMap { option -> option.images },
                product = product.copy(attributeValues = attributeValues),
                c1Category = c1Category(productToken),
                stackFocusOnHis = settings.get(ENABLE_FOCUS_ON_HIS_STACKING_261130),
                descriptionFormattingExcluded = descriptionFormattingExcluded,
            ),
        )
    }

    private fun isDescriptionFormattingExcluded(brandToken: Token<BRAND>): Boolean {
        return runCatching {
            transactor.callReplicaReadOnly { session ->
                ListingQualityBrandFeatureExclusionQueries.isExcluded(session, brandToken, DESCRIPTION_FORMATTING)
            }
        }.getOrElse { throwable ->
            logger.warn(
                "Brand exclusion lookup failed; dropping markdown description suggestion",
                mapOf("brandToken" to brandToken),
                throwable,
            )
            true
        }
    }

    private fun c1Category(productToken: Token<PRODUCT>): String? {
        val pathIdentifiers = productCategoryPathIdentifierFetcher
            .getAllProductCategoryPathIdentifiers(listOf(productToken))[productToken]
            .orEmpty()
        return CategoryPathC1Resolver.resolve(pathIdentifiers)
    }
}
