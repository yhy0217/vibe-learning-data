package com.faire.catalogs.product_listing_quality

import com.faire.catalogs.product_listing_quality.service.criteria_config.ListingQualityCriteriaConfigModule
import com.faire.core.event.EventPublisherModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionEvent
import com.faire.product_listing_quality.ProductListingQualityRecommendationEvent

object CatalogsListingQualityModule : KAbstractModule() {
    override fun configure() {
        install(ListingQualityCriteriaConfigModule)
        install(EventPublisherModule.create<ProductListingQualityRecommendationEvent>())
        install(EventPublisherModule.create<ListingQualityHeroImageSuggestionEvent>())
    }
}
