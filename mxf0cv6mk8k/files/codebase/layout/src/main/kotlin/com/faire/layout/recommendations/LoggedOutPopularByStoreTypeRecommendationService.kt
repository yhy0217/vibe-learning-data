package com.faire.layout.recommendations

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.OnClickEventNames.LOGGED_OUT_STORE_TYPE_PAGE_POPULAR_PRODUCTS_CAROUSEL
import com.faire.localization.StringTranslator
import com.faire.product.OwningBrandCache
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.RetailerNuxGeo
import com.faire.retailers.nux.NuxCarouselAvailabilityFilter
import com.faire.retailers.nux.NuxSignalsProductRecommendationsService
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
class LoggedOutPopularByStoreTypeRecommendationService @Inject internal constructor(
    private val stringTranslator: StringTranslator,
    private val nuxSignalsProductRecommendationsService: NuxSignalsProductRecommendationsService,
    private val owningBrandCache: OwningBrandCache,
    private val nuxCarouselAvailabilityFilter: NuxCarouselAvailabilityFilter,
) {
    fun getCarousel(
        googleStoreType: String,
        geo: RetailerNuxGeo,
        baseLayoutElement: LayoutElement,
    ): LayoutElement? {
        val data = nuxSignalsProductRecommendationsService
            .getStoreTypeBasedRecommendedProductsForLoggedOut(
                googleStoreType = googleStoreType,
                geo = geo,
            ) ?: return null

        val availableProductTokens = nuxCarouselAvailabilityFilter.filterToAvailableProducts(data.productTokens)

        val diversifiedProductTokens = BrandDiversityReorderer.reorder(
            rankedProductTokens = availableProductTokens,
            brandByProductToken = owningBrandCache.getOwningBrands(availableProductTokens),
        )

        val mainText = stringTranslator.get(
            "layout.api.logged_out_store_type_page.popular_products_carousel.title",
        )
        val onClickEventName = LOGGED_OUT_STORE_TYPE_PAGE_POPULAR_PRODUCTS_CAROUSEL

        return baseLayoutElement.copy(
            mainText = mainText,
            onClickEventName = onClickEventName,
            tokens = diversifiedProductTokens.map { it.id },
            loggingData = ComponentLoggingData(
                componentContainerDefinition = ComponentContainerDefinitionConverter
                    .getComponentContainerDefinition(onClickEventName),
            ),
        )
    }
}
