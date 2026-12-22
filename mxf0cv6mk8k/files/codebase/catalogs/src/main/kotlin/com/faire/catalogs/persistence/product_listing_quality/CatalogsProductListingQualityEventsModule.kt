package com.faire.catalogs.persistence.product_listing_quality

import com.faire.catalogs.persistence.product_listing_quality.events.CatalogsListingQualityBrandFeatureExclusionEventConsumer
import com.faire.catalogs.persistence.product_listing_quality.events.CatalogsListingQualityHeroImageSuggestionEventConsumer
import com.faire.catalogs.persistence.product_listing_quality.events.CatalogsProductListingQualityRecommendationEventConsumer
import com.faire.catalogs.persistence.product_listing_quality.events.ProductListingQualityMetricsEventConsumer
import com.faire.catalogs.persistence.product_listing_quality.events.ProductListingQualityRecommendationBatchEventConsumer
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.SingleEventConsumerModule
import com.faire.core.misk.inject.KAbstractModule

object CatalogsProductListingQualityEventsModule : KAbstractModule() {
    override fun configure() {
        install(SingleEventConsumerModule.create<ProductListingQualityMetricsEventConsumer>())
        install(SingleEventConsumerModule.create<ProductListingQualityRecommendationBatchEventConsumer>())
        install(BatchEventConsumerModule.create<CatalogsListingQualityHeroImageSuggestionEventConsumer>())
        install(BatchEventConsumerModule.create<CatalogsListingQualityBrandFeatureExclusionEventConsumer>())
        install(BatchEventConsumerModule.create<CatalogsProductListingQualityRecommendationEventConsumer>())
    }
}
