package com.faire.catalogs.product_listing_quality.endpoint

import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

internal object ListingQualityCriteriaActionsModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<CalculateScoreForProductAction>())
        install(WebActionModule.create<GetAppliedRecommendationsForProductAction>())
        install(WebActionModule.create<GetBrandListingQualityScoreAction>())
        install(WebActionModule.create<GetDescriptionGenerationStatusAction>())
        install(WebActionModule.create<ListCriteriaForProductsAction>())
        install(WebActionModule.create<SeedProductContentSuggestionsAction>())
    }
}
