package com.faire.catalogs.product_listing_quality

import com.faire.catalogs.events.ListingQualityMigratingEntityOwnershipChecker
import com.faire.catalogs.events.ListingQualityMigratingPublishableEntityPrePublishEventFilter
import com.faire.core.event.PrePublishEventFilter
import com.faire.core.misk.inject.KAbstractModule
import com.faire.multi_services.MigratingEntityOwnershipChecker

object CatalogsSharedListingQualityModule : KAbstractModule() {
    override fun configure() {
        install(CatalogsMigratingListingQualityModule)
        bind<ListingQualityRecommendationSourceOfTruthChecker>()
            .to<RealListingQualityRecommendationSourceOfTruthChecker>()

        bindSet<PrePublishEventFilter> {
            to<ListingQualityMigratingPublishableEntityPrePublishEventFilter>()
        }

        bindSet<MigratingEntityOwnershipChecker> {
            to<ListingQualityMigratingEntityOwnershipChecker>()
        }
    }
}
