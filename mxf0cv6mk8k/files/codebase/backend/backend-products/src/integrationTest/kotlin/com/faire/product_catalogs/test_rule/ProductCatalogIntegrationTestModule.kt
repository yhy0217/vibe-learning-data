package com.faire.product_catalogs.test_rule

import com.faire.badges.BackendBadgesModule
import com.faire.brand.loyalty.top_shop.CurrentTopShopBrandsFilterModule
import com.faire.brand.loyalty.top_shop.TopShopCachedActiveEnrollmentLookupModule
import com.faire.brand.reviews.summaries.BrandReviewSummaryFetcherModule
import com.faire.core.event.ServiceEventFixtureModule
import com.faire.crm.BrandRelationshipSourceOfTruthCheckerModule
import com.faire.events.DefaultImpressionsRecorderModule
import com.faire.events.TestImpressionTesterModule
import com.faire.events.response_filters.TestImpressionsRecorderWireFiltersModule
import com.faire.layout.TestBackendLayoutEnrichmentModule
import com.faire.orders.RetailerPreviouslyOrderedProductsCacheModule
import com.faire.producers.migrations.TestProducerMigrationModule
import com.faire.product.ProductLifecycleStateChangeConsumerModule
import com.faire.product.ProductLifecycleStateChangeHibernateModule
import com.faire.product.feature.ProductReadFeatureTestModule
import com.faire.product_catalogs.ProductCatalogsModule
import com.faire.product_catalogs.persistence.DbProductCatalog
import com.faire.product_listing_quality.suggestion.BackendListingQualitySuggestionFetcherModule
import com.faire.relationship_statistics.BackendCoreVolumeBasedDiscountServiceDataLoaderModule
import com.faire.relationship_statistics.CoreVolumeBasedDiscountModule
import com.faire.relationship_statistics.VolumePricingServiceModule
import com.faire.retailers.AddressSignupSupportFeatureTestModule
import com.faire.retailers.free_shipping.FreeShippingCheckerDataLoaderModule
import com.faire.retailers.insider.InsiderCoreContentModule
import com.faire.search.apparel.BackendShowroomProductCheckerModule
import com.faire.search.filters.brands.ActionScopedBackendInsiderFreeShippingRetailerModule
import com.faire.shipments.FreeShippingServiceModule
import com.faire.shipments.cost_prediction.FreeShippingServiceDataLoaderModule
import com.faire.test.feature.FeatureTestModule
import com.faire.vendor.amazon.TestAmazonKinesisModule
import com.faire.video.brand.BrandVideoEventPublishersModule
import com.faire.video.brand.DbBrandVideo

internal object ProductCatalogIntegrationTestModule : FeatureTestModule(
    entityRoots = setOf(DbBrandVideo::class, DbProductCatalog::class),
    includes = listOf(
        ActionScopedBackendInsiderFreeShippingRetailerModule,
        AddressSignupSupportFeatureTestModule,
        BackendBadgesModule,
        BackendCoreVolumeBasedDiscountServiceDataLoaderModule,
        BackendListingQualitySuggestionFetcherModule,
        BackendShowroomProductCheckerModule,
        BrandRelationshipSourceOfTruthCheckerModule,
        BrandVideoEventPublishersModule,
        BrandReviewSummaryFetcherModule,
        CoreVolumeBasedDiscountModule,
        CurrentTopShopBrandsFilterModule,
        DefaultImpressionsRecorderModule,
        FreeShippingCheckerDataLoaderModule,
        FreeShippingServiceDataLoaderModule,
        FreeShippingServiceModule,
        InsiderCoreContentModule,
        ProductCatalogRecordingTestModule,
        ProductCatalogsModule,
        ProductLifecycleStateChangeConsumerModule,
        ProductLifecycleStateChangeHibernateModule,
        ProductReadFeatureTestModule,
        RetailerPreviouslyOrderedProductsCacheModule,
        ServiceEventFixtureModule,
        TestBackendLayoutEnrichmentModule,
        TestImpressionTesterModule,
        TestImpressionsRecorderWireFiltersModule,
        TestProducerMigrationModule,
        TopShopCachedActiveEnrollmentLookupModule,
        VolumePricingServiceModule,
    ),
    overrides = listOf(TestAmazonKinesisModule),
)
