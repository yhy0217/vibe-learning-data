package com.faire.product_based_collections

import com.faire.brand.analytics.TestBrandAnalyticsModule
import com.faire.brand.loyalty.top_shop.BrandTopShopModule
import com.faire.brand.onboarding.TestBrandOnboardingModule
import com.faire.brand.reviews.BrandReviewsModule
import com.faire.brand.sla.BrandSlaModule
import com.faire.product_listing_quality.ProductListingQualityModule
import com.faire.test.FaireBackendTestRule

/**
 * Union of every module used across `com.faire.product_based_collections` integration tests so
 * each class produces the same injector fingerprint;
 * [com.faire.test.ShareInjectorByFingerprint] can share one Guice injector per Bazel shard.
 *
 * Does not include [FaireBackendTestRule.Builder.allowLargeQueries] — that flag stays per-class.
 */
internal fun FaireBackendTestRule.Builder.withProductBasedCollectionsIntegrationTestModules():
    FaireBackendTestRule.Builder {
    return this
        .addOverrideModules(
            BrandReviewsModule,
            BrandSlaModule,
            BrandTopShopModule,
            TestBrandAnalyticsModule,
            ProductListingQualityModule,
        )
        .extraModules(
            TestBrandOnboardingModule,
        )
}
