package com.faire.catalogs.events

import com.faire.backfila.client.BackfillModule
import com.faire.catalogs.CatalogsProductsPersistenceEventsModule
import com.faire.catalogs.events.backfill.ProductRealTimeFeatureStoreBackfill
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.MigratingEventModule
import com.faire.core.event.PublishableEntityBackfillModule
import com.faire.core.event.SingleEventConsumerModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionEvent
import com.faire.product_listing_quality.ProductListingQualityRecommendationEvent

object CatalogsEventsModule : KAbstractModule() {
    override fun configure() {
        install(CatalogsProductsPersistenceEventsModule)

        install(BatchEventConsumerModule.create<ProductOptionPriceViolationEventConsumer>())
        install(BatchEventConsumerModule.create<ProductRelativePositionEventConsumer>())
        install(BatchEventConsumerModule.create<PreorderSyncClassifiedProductOptionEventConsumer>())
        install(SingleEventConsumerModule.create<AdminDelistedProductEventConsumer>())
        install(SingleEventConsumerModule.create<KnownTariffCodeEventConsumer>())

        install(object : MigratingEventModule() {
            override fun configure() {
                bindListingQualityRecommendationEvents(
                    ProductListingQualityRecommendationEvent::class,
                    ListingQualityHeroImageSuggestionEvent::class,
                )
            }
        })

        install(PublishableEntityBackfillModule)
        install(BackfillModule.create<ProductRealTimeFeatureStoreBackfill>())
    }
}
