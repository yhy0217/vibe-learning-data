package com.faire.layout

import com.faire.address.GlobalPostalCodes
import com.faire.brand.ActiveApparelBrandTokensCache
import com.faire.brand.BrandProductCountService
import com.faire.brand.BrandRecommendationHelper
import com.faire.brand.CoreBrandMinimumsModule
import com.faire.brand.InsiderExclusiveBrandFetcher
import com.faire.brand.LayoutActiveApparelBrandTokensCache
import com.faire.brand.LayoutBrandProductCountService
import com.faire.brand.LayoutFollowedBrandsFetcher
import com.faire.brand.LayoutInsiderExclusiveBrandFetcherDataLoader
import com.faire.brand.LayoutNewArrivalsBrandFetcherDataLoader
import com.faire.brand.LayoutRecentlyViewedBrandFetcher
import com.faire.brand.LayoutShopPreferencesFetcher
import com.faire.brand.NewArrivalsBrandFetcher
import com.faire.brand.RecentlyViewedBrandFetcher
import com.faire.brand.loyalty.top_shop.TopShopCachedActiveEnrollmentLookup
import com.faire.brand.promos.CoreBrandPromoCollectionsModule
import com.faire.brand.promos.CoreBrandPromoPriceCalculatorModule
import com.faire.brand.promos.CoreBrandPromoStringCalculatorModule
import com.faire.brand.promos.CoreBrandPromosCollectionFilterModule
import com.faire.brand.promos.CoreBrandPromosModule
import com.faire.brand.promos.CoreFaireDirectDiscountBannerStringBuilderModule
import com.faire.brand.promos.CoreFaireFundedPromoModule
import com.faire.brand.promos.CorePromotionalEventCacheModule
import com.faire.brand.promos.LayoutBrandRestrictions
import com.faire.brand.promos.PromotionalEventCatalogBrandPromoCollectionCache
import com.faire.brand.restrictions.BrandCategoryRestrictionsValidator
import com.faire.brand.restrictions.BrandRestrictions
import com.faire.brand.restrictions.LayoutBrandCategoryRestrictionsValidator
import com.faire.brand.reviews.BrandReviewSuggester
import com.faire.brand.reviews.LayoutRecordBrandReviewRecommendationRequestEvent
import com.faire.brand.reviews.recommendations.ReviewRecommendationRequestRateLimiter
import com.faire.brand.shop_preferences.ShopPreferencesFetcher
import com.faire.brand_page.LayoutBrandPageModule
import com.faire.brand_page_search_suggestions.producers.BrandPageSearchSuggestionsProducerModule
import com.faire.brands.referrals.client.ReferralCandidateServingClientModule
import com.faire.catalogs.products.ApparelCategoryProductCache
import com.faire.category.CategoryMatcherModule
import com.faire.category.ProductCategoryPathIdentifierFetcher
import com.faire.category.TaxonomyTypeCategoryNameFetcher
import com.faire.conductor.RealInternalConductorClientModule
import com.faire.core.cache.MustFinishCacheWarmer
import com.faire.core.cache.backfill.WireCacheBackfillModule
import com.faire.core.env.AwsRegion
import com.faire.core.env.Env
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.EventPublisherModule
import com.faire.core.event.MultiRegionStrategy
import com.faire.core.event.SingleEventConsumerModule
import com.faire.core.grow_with_faire.CoreGrowWithFaireModule
import com.faire.core.logging.proto.ProductArea
import com.faire.core.machine_learning.CoreMachineLearningModule
import com.faire.core.pos.CorePointOfSaleModule
import com.faire.core.session.employees.ReplicatedEmployeesModule
import com.faire.crm.client.CrmServiceClientModule
import com.faire.data.provider.RedisBackedDataProvider
import com.faire.data.provider.RedisBackedDataProviderLoaderModule
import com.faire.dates.BusinessDaysCalculator
import com.faire.direct.CoreFaireDirectAccessManagerModule
import com.faire.direct.CoreFaireDirectAttributionWindowModule
import com.faire.direct.CoreFaireDirectBenefitsModule
import com.faire.direct.CoreFaireDirectRelationshipModule
import com.faire.direct.CoreFaireDirectSignupDiscountModule
import com.faire.direct.FaireDirectAccessManager
import com.faire.direct.FaireDirectBenefitsFetcher
import com.faire.direct.FaireDirectDiscountFetcher
import com.faire.direct.FaireDirectLinkBrandLoader
import com.faire.direct.LayoutFaireDirectAccessManagerDataLoader
import com.faire.direct.LayoutFaireDirectLinkBrandLoader
import com.faire.direct.LayoutFaireDirectSignupDiscountFetcherDataLoader
import com.faire.entity_version.child_entity.OutOfBandParentEntityBumpModule
import com.faire.events.EventRecorderModule
import com.faire.events.ImpressionsRecorderModule
import com.faire.exclusivity.InvalidateRetailerExclusivityEventConsumer
import com.faire.exclusivity.LayoutZipCodeRetailersProvider
import com.faire.images.CoreImagesModule
import com.faire.inference.features.store.InferenceFeatureStoreModule
import com.faire.inference.pipeline.InferencePipelineClientModule
import com.faire.insider.RealInternalRetailerInsiderMembershipStateClientModule
import com.faire.layout.apparel.LayoutApparelCategoryProductCache
import com.faire.layout.apparel.LayoutApparelPreorderSeasonRecommenderDataLoader
import com.faire.layout.apparel.LayoutPreorderableProductUtils
import com.faire.layout.apparel.LayoutProductPreorderabilityChecker
import com.faire.layout.apparel.LayoutShowroomProductChecker
import com.faire.layout.apparel.preorders.ApparelPreorderSeasonRecommender
import com.faire.layout.apparel.preorders.RealApparelPreorderSeasonRecommender
import com.faire.layout.badges.LayoutBadgesModule
import com.faire.layout.brand_consolidation.LayoutRetailerConsolidationBrandCountDataLoader
import com.faire.layout.brand_page.BrandPageRecommendersModule
import com.faire.layout.brand_page.LayoutBrandRecommendationHelper
import com.faire.layout.brand_page.producers.BrandPageGridFilteredComponentsProducerModule
import com.faire.layout.brand_page.referral_tile.ReferralTileCandidateClient
import com.faire.layout.brand_page.referral_tile.RpcReferralTileCandidateClient
import com.faire.layout.brands.loyalty.top_brand.LayoutTopShopCachedActiveEnrollmentLookup
import com.faire.layout.braze.LayoutBrazeModule
import com.faire.layout.browse_landing_page.BrowseTabRecommendersModule
import com.faire.layout.cart.CartDetailsLayoutCompiler
import com.faire.layout.cart.CartDetailsRecommenderSource
import com.faire.layout.category.LayoutProductCategoryPathIdentifierDataLoader
import com.faire.layout.category_page.CategoryPageFallbackRecommenderSource
import com.faire.layout.category_page.CategoryPageLayoutCompiler
import com.faire.layout.category_page.CategoryPageLayoutGenerator
import com.faire.layout.category_page.CategoryPageTitleComponentProducerRecommender
import com.faire.layout.category_page.RealCategoryPageLayoutGenerator
import com.faire.layout.category_page.SharedLayoutExecutorServiceModule
import com.faire.layout.category_page.TrendingLocalHubAssignmentSduiProducerRecommender
import com.faire.layout.category_page.grid.CategoryPageGridRecommendersModule
import com.faire.layout.dates.LayoutBusinessDaysDataLoader
import com.faire.layout.discover_page.DiscoverPageLayoutCompiler
import com.faire.layout.discover_page.DiscoverPageRecommenderSource
import com.faire.layout.events.LayoutMigratingEntityModule
import com.faire.layout.exclusivity.LayoutExclusivityModule
import com.faire.layout.faire_pay.FairePaySetupCompleteLayoutCompiler
import com.faire.layout.faire_pay.FairePaySetupCompleteRecommenderSource
import com.faire.layout.faire_source_atc_mini_shop.FaireSourceAtcMiniShopLayoutCompiler
import com.faire.layout.faire_source_atc_mini_shop.FaireSourceAtcMiniShopRecommenderSource
import com.faire.layout.faire_source_checkout_interstitial.FaireSourceCheckoutInterstitialLayoutCompiler
import com.faire.layout.faire_source_checkout_interstitial.FaireSourceCheckoutInterstitialRecommenderSource
import com.faire.layout.home_feed.HomeFeedLayoutCompiler
import com.faire.layout.home_feed.HomeFeedRecommenderSource
import com.faire.layout.homepage.HomepageLayoutCompiler
import com.faire.layout.homepage.HomepageLayoutFetcher
import com.faire.layout.homepage.HomepageRecommenderSource
import com.faire.layout.homepage.LayoutBrandReviewSuggester
import com.faire.layout.homepage.LayoutReviewRecommendationRequestRateLimiter
import com.faire.layout.homepage.MarketsHomepageLayoutCompiler
import com.faire.layout.homepage.MarketsHomepageRecommenderSource
import com.faire.layout.homepage.RealHomepageLayoutFetcher
import com.faire.layout.homepage.RealHomepageLayoutGenerator
import com.faire.layout.homepage.logged_out.LoggedOutHomepageLayoutCompiler
import com.faire.layout.homepage.logged_out.LoggedOutHomepageRecommenderSource
import com.faire.layout.homepage.market_specials_based_recommenders.MarketHeroBannerHomepageRecommender
import com.faire.layout.homepage.mobile_specific_recommenders.BrandReviewMobileHomepageBannerRecommender
import com.faire.layout.homepage.page_generation.LayoutGenerationJobsRequestedEventConsumer
import com.faire.layout.homepage.page_generation.RetailerHomepageRefreshRequestedEventConsumer
import com.faire.layout.inventory.LayoutProductOptionAvailableInventoryFetcher
import com.faire.layout.logged_out.category_page.LoggedOutCategoryPageLayoutCompiler
import com.faire.layout.logged_out.category_page.LoggedOutCategoryPageRecommenderSource
import com.faire.layout.logged_out_store_type_page.LoggedOutStoreTypePageLayoutCompiler
import com.faire.layout.logged_out_store_type_page.LoggedOutStoreTypePageRecommenderSource
import com.faire.layout.migrating.ProductCarouselFetcher
import com.faire.layout.orders.OrdersPageLayoutCompiler
import com.faire.layout.orders.OrdersPageRecommenderSource
import com.faire.layout.pages.cart.CartPageLayoutCompiler
import com.faire.layout.pages.cart.CartPageRecommenderSource
import com.faire.layout.post_atc_toast.PostAtcToastLayoutCompiler
import com.faire.layout.post_atc_toast.PostAtcToastRecommenderSource
import com.faire.layout.product.LayoutListingQualityRecommendationsFetcher
import com.faire.layout.product.LayoutMoreFromBrandRecommendationService
import com.faire.layout.product.LayoutPersonalizedProductsFromSameBrandFetcher
import com.faire.layout.product.LayoutProductCertificationMapFetcher
import com.faire.layout.product.LayoutProductExistsWithTokenFetcher
import com.faire.layout.product.LayoutProductTreeNodesFetcher
import com.faire.layout.product.LayoutProductsCache
import com.faire.layout.product.LayoutRetailerPreSignupProductFetcher
import com.faire.layout.product.LayoutWireCacheProductsCacheDelegateCacheLoader
import com.faire.layout.product.ProductExistsWithTokenFetcher
import com.faire.layout.product.ProductTreeNodesFetcher
import com.faire.layout.product.filter_applier.LayoutBrandProductCountFilterApplier
import com.faire.layout.product_based_collections.LayoutRetailerProductBasedCollectionReadService
import com.faire.layout.product_listing_quality.suggestion.LayoutListingQualitySuggestionFetcher
import com.faire.layout.product_page.ConsolidatedProductPageLayoutFetcher
import com.faire.layout.product_page.FaireDirectNonExpiredByUserSessionAndBrandFetcher
import com.faire.layout.product_page.LayoutFaireDirectNonExpiredByUserSessionAndBrandFetcher
import com.faire.layout.product_page.LayoutProductPageMiniShopLayoutHelper
import com.faire.layout.product_page.LayoutProductPageMoreFromBrandHeaderElementProvider
import com.faire.layout.product_page.LayoutProductRecommendationHelper
import com.faire.layout.product_page.LoggedOutProductPageLayoutCompiler
import com.faire.layout.product_page.LoggedOutProductPageRecommenderSource
import com.faire.layout.product_page.MoreFromBrandRecommendationService
import com.faire.layout.product_page.ProductPageFaireSourceMiniShopHeaderRecommender
import com.faire.layout.product_page.ProductPageLayoutCompiler
import com.faire.layout.product_page.ProductPageLayoutFetcher
import com.faire.layout.product_page.ProductPageMiniShopBrandHeaderRecommender
import com.faire.layout.product_page.ProductPageMiniShopLayoutHelper
import com.faire.layout.product_page.ProductPageMoreFromBrandHeaderElementProvider
import com.faire.layout.product_page.ProductPageRecommenderSource
import com.faire.layout.proximity_insight.LayoutProximityInsightBrandStatusLoader
import com.faire.layout.proximity_insight.LayoutProximityInsightExclusivityAvailabilityResolver
import com.faire.layout.proximity_insight.LayoutProximityInsightExclusivityDataLoader
import com.faire.layout.proximity_insight.LayoutProximityInsightViewerProvider
import com.faire.layout.proximity_insight.LayoutStorefrontLocationDataLoader
import com.faire.layout.ranking.systems.brandbased.brandpagebrandcarousel.BrandPageBrandCarouselRankingModule
import com.faire.layout.replication.LayoutReplicationModule
import com.faire.layout.retailer_assistant.RetailerAssistantModule
import com.faire.layout.retailer_homepage.HomepageLayoutGenerator
import com.faire.layout.retailers.ActionScopedLayoutRetailerModule
import com.faire.layout.retailers.LayoutRetailerPreSignupActivitiesService
import com.faire.layout.retailers.offers.LayoutFirstOrderIncentiveCheckerDataLoader
import com.faire.layout.retailers.offers.LayoutOpeningOrderDiscountEligibilityProviderDataLoader
import com.faire.layout.searcher.productcatnav.RealProductCarouselFetcher
import com.faire.layout.see_more.MigratedSeeMoreLayoutCompiler
import com.faire.layout.see_more.MigratedSeeMoreLayoutFetcher
import com.faire.layout.see_more.MigratedSeeMoreRecommenderSource
import com.faire.layout.see_more.SeeMoreLayoutFetcher
import com.faire.layout.server_driven_ui_converters.SDUICustomConvertibleRecommender
import com.faire.layout.server_driven_ui_page_composers.BrandGridComponentFromBrands
import com.faire.layout.server_driven_ui_page_composers.GridLayoutElementFromProducts
import com.faire.layout.server_driven_ui_page_composers.LayoutBrandGridComponentFromBrands
import com.faire.layout.server_driven_ui_page_composers.LayoutGridLayoutElementFromProducts
import com.faire.layout.sessions.LayoutSessionsModule
import com.faire.layout.shipments.LayoutBrandShippingZoneFetcher
import com.faire.layout.shipments.LayoutDdpBrandEligibilityChecker
import com.faire.layout.shipments.LayoutFaireDirectBenefitsFetcherDataLoader
import com.faire.layout.shipments.LayoutFreeShippingServiceDataLoader
import com.faire.layout.shipments.LayoutShippingAddressResolver
import com.faire.layout.stores_like_yours.StoresLikeYoursModule
import com.faire.layout.stores_like_yours.StoresLikeYoursPageLayoutCompiler
import com.faire.layout.stores_like_yours.StoresLikeYoursPageRecommenderSource
import com.faire.layout.taxonomy.LayoutTaxonomyAttributeAndValuesLoader
import com.faire.layout.taxonomy.LayoutTaxonomyAttributeValueSortingOverridesProvider
import com.faire.layout.taxonomy.LayoutTaxonomyTypeCategoryNameFetcher
import com.faire.layout.thematic_idea_page.ThematicIdeaPageLayoutCompiler
import com.faire.layout.thematic_idea_page.ThematicIdeaPageRecommenderSource
import com.faire.layout.thematic_ideas.ThematicIdeasFlareModule
import com.faire.layout.translation.LayoutMadeInUserTranslationFetcher
import com.faire.layout.translation.NoopOnDemandTranslationResultPublisher
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.layout_compiler.LayoutCompiler
import com.faire.layout_compiler.LayoutCompilerModule
import com.faire.layout_compiler.LayoutElementRefreshEvent
import com.faire.layout_compiler.LayoutElementRefreshEventConsumer
import com.faire.layout_compiler.LayoutEnrichmentModule
import com.faire.layout_compiler.LayoutRecommendersModule
import com.faire.layout_compiler.layout_translator.RealLayoutElementTranslator
import com.faire.layout_compiler.producers.CartDetailsViewLayoutProducerGraphImplementation
import com.faire.layout_compiler.producers.CartPageViewLayoutProducerGraphImplementation
import com.faire.layout_compiler.producers.CategoryPageViewLayoutProducerGraphImplementation
import com.faire.layout_compiler.producers.DiscoverPageViewLayoutProducerGraphImplementation
import com.faire.layout_compiler.producers.FairePaySetupCompleteViewLayoutProducerGraphImplementation
import com.faire.layout_compiler.producers.FaireSourceAtcMiniShopViewLayoutProducerGraphImplementation
import com.faire.layout_compiler.producers.FaireSourceCheckoutInterstitialViewLayoutProducerGraphImplementation
import com.faire.layout_compiler.producers.HomeFeedViewLayoutProducerGraphImplementation
import com.faire.layout_compiler.producers.HomepageViewLayoutProducerGraphImplementation
import com.faire.layout_compiler.producers.LoggedOutProductPageViewLayoutProducerGraphImplementation
import com.faire.layout_compiler.producers.MarketsHomepageViewLayoutProducerGraphImplementation
import com.faire.layout_compiler.producers.OrdersPageViewLayoutProducerGraphImplementation
import com.faire.layout_compiler.producers.PostAtcToastViewLayoutProducerGraphImplementation
import com.faire.layout_compiler.producers.ProductPageViewLayoutProducerGraphImplementation
import com.faire.layout_compiler.producers.SeeMoreViewLayoutProducerGraphImplementation
import com.faire.layout_compiler.producers.StoresLikeYoursPageViewLayoutProducerGraphImplementation
import com.faire.layout_compiler.producers.ThematicIdeaPageViewLayoutProducerGraphImplementation
import com.faire.layout_compiler.producers.ViewLayoutProducerGraph
import com.faire.layout_compiler.rendering.LayoutRenderingModule
import com.faire.messenger.client.MessengerServiceClientModule
import com.faire.money.MoneyModule
import com.faire.orders.CoreShippingTimeEstimatorModule
import com.faire.orders.RealInternalRecentShipmentUpdatesClientModule
import com.faire.persistence.HibernateModule
import com.faire.persistence.SlugAdaptersModule
import com.faire.product.DelegateCacheProductsCache
import com.faire.product.OwningBrandCache
import com.faire.product.ProductPreorderabilityChecker
import com.faire.product.ProductRecommendationHelper
import com.faire.product.ProductsCache
import com.faire.product.translation.MadeInUserTranslationFetcher
import com.faire.product_based_collections.RetailerProductBasedCollectionReadService
import com.faire.product_detail_page.producers.LayoutProductPageResponseProducerModule
import com.faire.product_listing_quality.ListingQualityRecommendationFetcher
import com.faire.product_listing_quality.suggestion.ListingQualitySuggestionFetcher
import com.faire.product_restrictions.CoreProductGeoRestrictionsModule
import com.faire.product_restrictions.ProductRestrictionRulesModule
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher
import com.faire.promotional_events.CorePromotionalEventsModule
import com.faire.promotional_events.LayoutPromotionalEventCatalogBrandPromoCollectionCache
import com.faire.promotional_events.PromotionalEventsService
import com.faire.promotional_events.RealPromotionalEventsService
import com.faire.proto.data.SeeMoreRecommenderType
import com.faire.proximity_insight.CoreProximityInsightModule
import com.faire.proximity_insight.ProximityInsightBrandStatusLoader
import com.faire.proximity_insight.ProximityInsightDecisionModule
import com.faire.proximity_insight.ProximityInsightDecisionRecorderModule
import com.faire.proximity_insight.ProximityInsightExclusivityAvailabilityResolver
import com.faire.proximity_insight.ProximityInsightExclusivityDataLoader
import com.faire.proximity_insight.ProximityInsightViewerProvider
import com.faire.proximity_insight.RetailerNeighbourRegionModule
import com.faire.proximity_insight.StorefrontH3CellResolver
import com.faire.ranking.InefficientGmvBrandKeyedBrandExclusionProviderV2
import com.faire.ranking.origination.ActionScopedRequestOriginationDetailsModule
import com.faire.recommendations.ApparelPreorderableProductUtils
import com.faire.recommendations.CoreEcoFriendlyRecommendationsModule
import com.faire.recommendations.CoreRecommendationsModule
import com.faire.recommendations.LayoutApparelPreorderableProductUtils
import com.faire.recommendations.data_providers.BrandTopPQSProvider
import com.faire.recommendations.data_providers.CategoryGmvByStoreTypeProvider
import com.faire.recommendations.data_providers.ProductPointwiseMutualInformationRecommendationsProvider
import com.faire.recommendations.data_providers.RetailerRecommendedCategoriesDataProvider
import com.faire.recommendations.data_providers.SwingSameBrandRecommendationsProvider
import com.faire.recommendations.recommenders.LayoutLightFMInternalRecommender
import com.faire.recommendations.recommenders.LightFMInternalRecommendationsProvider
import com.faire.recommendations.recommenders.LightFMInternalRecommender
import com.faire.recommendations.recommenders.product.fetcher.PersonalizedProductsFromSameBrandFetcher
import com.faire.recommendations.recommenders.product.filter_applier.BrandProductCountFilterApplier
import com.faire.recommendations.recommenders.product.filter_applier.RetailerPreSignupProductFetcher
import com.faire.recommendations.recommenders.product.mapper_applier.ComplementaryProductsFromSameBrandMapperApplier
import com.faire.recommendations.recommenders.product.mapper_applier.RealComplementaryProductsFromSameBrandMapperApplier
import com.faire.recommendations.search_terms.ImageQueriesProvider
import com.faire.recommendations.search_terms.LayoutImageQueriesProvider
import com.faire.recommendations.top_brand_category_path_identifiers.TopBrandCategoryPathIdentifiersProviderModule
import com.faire.relationship_statistics.CoreVolumeBasedDiscountModule
import com.faire.reorder_hub.producers.ReorderHubLayoutProducerGraphModule
import com.faire.restricted_products.RestrictedProductsModule
import com.faire.retailers.ApparelRetailerChecker
import com.faire.retailers.BestSellersProductsDataProvider
import com.faire.retailers.CoreRetailersModule
import com.faire.retailers.ExclusivityZipCodeCacheInvalidatorModule
import com.faire.retailers.LayoutApparelRetailerChecker
import com.faire.retailers.LayoutApparelRetailerDefinition
import com.faire.retailers.LayoutRetailerGooglePlaceGoogleStoreTypeCacheHibernateListener
import com.faire.retailers.LayoutRetailerPersonalizationSignalGoogleStoreTypeCacheHibernateListener
import com.faire.retailers.MarkRetailerInsightsSeenRequestEvent
import com.faire.retailers.ProductSellThroughRatesProvider
import com.faire.retailers.ReplicatedRetailerZipCodeProtectionModule
import com.faire.retailers.RetailerKnowledgeGraphStoreTypesProvider
import com.faire.retailers.SaleC1FlashSalesCarouselEligibilityDataProvider
import com.faire.retailers.ZipCodeRetailersProvider
import com.faire.retailers.apparel.ApparelRetailerDefinition
import com.faire.retailers.brand_consolidation.CoreRetailerConsolidationModule
import com.faire.retailers.brand_consolidation.RetailerConsolidationBrandCountCoreService
import com.faire.retailers.client.RetailersServiceClientModule
import com.faire.retailers.offers.CoreOffersModule
import com.faire.retailers.offers.first_order_incentive.FirstOrderIncentiveChecker
import com.faire.retailers.offers.opening_order_discount.OpeningOrderDiscountEligibilityProvider
import com.faire.retailers.pre_signup_activities.RetailerPreSignupActivitiesService
import com.faire.retailers.restrictions.RealRetailerRestrictionService
import com.faire.retailers.restrictions.RetailerRestrictionService
import com.faire.search.ProductsInCategorySearcher
import com.faire.search.RetailerCatnavEngagementEvent
import com.faire.search.apparel.ShowroomProductChecker
import com.faire.search.brands.BrandExclusionRulesModule
import com.faire.search.brands.BrandsInActiveCartFetcher
import com.faire.search.brands.FollowedBrandsFetcher
import com.faire.search.brands.RecentlyOrderedBrandTokensFetcher
import com.faire.search.events.SearchMissionsDynamoChangeEvent
import com.faire.search.events.SearchMissionsDynamoChangeEventConsumer
import com.faire.search.filters.brands.LayoutBrandsInActiveCartFetcher
import com.faire.search.filters.brands.LayoutRecentlyOrderedBrandTokensFetcher
import com.faire.search.filters.products.PreorderableProductUtils
import com.faire.search.producers.LayoutSearchPageProducerModule
import com.faire.search.ranking.job.FeaturesComputeJobPublisher
import com.faire.search.ranking.job.NoOpFeaturesComputeJobPublisher
import com.faire.search.retailers.LayoutSearchRetailerFetcher
import com.faire.search.retailers.SearchRetailerFetcher
import com.faire.search.searchers.LayoutProductsInCategorySearcher
import com.faire.search.value_prop_banner.SearchValuePropBannerModule
import com.faire.search_suggestions.producers.SearchSuggestionsEmptyPageProducerModule
import com.faire.search_suggestions.producers.typeahead.TypeaheadSearchSuggestionsProducerModule
import com.faire.seo.CoreSeoModule
import com.faire.seo.LayoutFaireDirectOgMetaDataFetcher
import com.faire.seo.SeoModule
import com.faire.seo.faire_direct.FaireDirectOgMetaDataFetcher
import com.faire.seo.producers.LayoutSEOProducersModule
import com.faire.settings.MultiServiceSettingRegistryCacheWarmer
import com.faire.shipments.FreeShippingInputsLoader
import com.faire.shipments.FreeShippingService
import com.faire.shipments.RealFreeShippingInputsLoader
import com.faire.shipments.RealFreeShippingService
import com.faire.shipments.ShippingAddressResolver
import com.faire.shipments.boosting.BrandShippingPostalInformationDataProvider
import com.faire.shipments.cost_prediction.BrandLowestTierFreeShippingPromoFetcher
import com.faire.shipments.cost_prediction.BrandShippingZoneFetcher
import com.faire.shipments.cost_prediction.RealBrandLowestTierFreeShippingPromoFetcher
import com.faire.shipments.ddp.DdpBrandEligibilityChecker
import com.faire.taxes.CoreTaxesModule
import com.faire.taxes.ProductCertificationMapFetcher
import com.faire.taxonomy.CoreTaxonomyModule
import com.faire.taxonomy.ProductAttributeFetcher
import com.faire.taxonomy.TaxonomyAttributeAndValuesLoader
import com.faire.taxonomy.TaxonomyAttributeValueSortingOverridesProvider
import com.faire.translations.OnDemandTranslationResultPublisher
import com.faire.trends.producers.LayoutTrendsProducerModule
import com.faire.universal_terms.RealInternalUniversalTermsFirstOrderEligibilityClientModule
import com.faire.users.UserMilestoneActionEvent
import com.faire.users.UserMilestoneEvent
import com.faire.vendor.dnslookup.DNSLookupModule
import com.faire.webserver.CoreSubdomains
import com.faire.webserver.subdomains.Subdomains
import com.google.inject.Provider
import com.google.inject.Provides
import jakarta.inject.Named
import org.hibernate.event.spi.EventType
import kotlin.reflect.KClass

class LayoutAppCommonModule(
    private val config: LayoutAppConfig,
) : LayoutRecommendersModule() {
    override fun configure() {
        configureFoundation()
        configureEngagementAndBadges()
        configureCoreRecommendationDependencies()
        configureDataProvidersAndProducers()
        configureCategoryPageRecommendersAndGraph()
        configureProductPageRecommendersAndGraph()
        configureHomepageAndDiscoverRecommenders()
        configureFinalBindings()
    }

    private fun configureFoundation() {
        install(LayoutEntitiesModule)
        install(LayoutBrandPageModule)
        install(LayoutActionsModule)
        install(SlugAdaptersModule)
        install(LayoutMigratingEntityModule)
        install(LayoutReplicationModule)
        install(LayoutEnrichmentModule)
        install(LayoutRenderingModule)
        install(RetailerAssistantModule)
        install(LayoutLocalizationModule)
        install(LayoutWireCacheModule)
        install(WireCacheBackfillModule)
        install(LayoutCompilerModule)
        install(LayoutRecommendationsModule)
        install(StoresLikeYoursModule)

        bind<LayoutElementTranslator>().to<RealLayoutElementTranslator>()
        bind<LayoutService>().to<MigratingRealLayoutService>()
        install(ReferralCandidateServingClientModule)
        bind<ReferralTileCandidateClient>().to<RpcReferralTileCandidateClient>()
        bind<HomepageLayoutGenerator>().to<RealHomepageLayoutGenerator>()
        bind<DdpBrandEligibilityChecker>().to<LayoutDdpBrandEligibilityChecker>()
        bind<BrandReviewSuggester>().to<LayoutBrandReviewSuggester>()
        bind<ReviewRecommendationRequestRateLimiter>().to<LayoutReviewRecommendationRequestRateLimiter>()
        install(CoreGrowWithFaireModule)
        install(CategoryMatcherModule)
        bind<OnDemandTranslationResultPublisher>().to<NoopOnDemandTranslationResultPublisher>()
        bind<TaxonomyAttributeAndValuesLoader>().to<LayoutTaxonomyAttributeAndValuesLoader>()
        bind<TaxonomyAttributeValueSortingOverridesProvider>()
            .to<LayoutTaxonomyAttributeValueSortingOverridesProvider>()
        bind<MadeInUserTranslationFetcher>().to<LayoutMadeInUserTranslationFetcher>()
        bind<ProductCategoryPathIdentifierFetcher.DataLoader>()
            .to<LayoutProductCategoryPathIdentifierDataLoader>()
        install(CoreShippingTimeEstimatorModule)
        bind<BusinessDaysCalculator.BusinessDaysDataLoader>().to<LayoutBusinessDaysDataLoader>()
        install(CoreTaxesModule)
        install(CoreLayoutModule)
        install(EventRecorderModule)
        install(SharedLayoutExecutorServiceModule)
        install(LayoutCategoriesModule)
        install(ReplicatedEmployeesModule)
        install(ImpressionsRecorderModule(bindDefaultImpressionFilters = true))
        install(BrandExclusionRulesModule)
        install(CoreVolumeBasedDiscountModule)

        install(LayoutDataLoaderModule)
        install(LayoutInsiderModule(config))
        install(LayoutProductPromoMessagesModule)
        install(ActionScopedLayoutRetailerModule)
        install(LayoutSessionsModule)
        install(RealInternalConductorClientModule)
        install(RealInternalRetailerInsiderMembershipStateClientModule)
        install(RealInternalRecentShipmentUpdatesClientModule)
        install(RealInternalUniversalTermsFirstOrderEligibilityClientModule)

        bind<ActiveApparelBrandTokensCache>().to<LayoutActiveApparelBrandTokensCache>()
        bind<ApparelPreorderableProductUtils>().to<LayoutApparelPreorderableProductUtils>()

        bind<ApparelPreorderSeasonRecommender>().to<RealApparelPreorderSeasonRecommender>()
        bind<ApparelPreorderSeasonRecommender.DataLoader>().to<LayoutApparelPreorderSeasonRecommenderDataLoader>()
    }

    private fun configureEngagementAndBadges() {
        bind<BrandProductCountService>().to<LayoutBrandProductCountService>()
        bind<ApparelRetailerChecker>().to<LayoutApparelRetailerChecker>()
        bind<ApparelRetailerDefinition>().to<LayoutApparelRetailerDefinition>()
        install(EventPublisherModule.create<LayoutRecordBrandReviewRecommendationRequestEvent>())
        install(EventPublisherModule.create<MarkRetailerInsightsSeenRequestEvent>())
        install(EventPublisherModule.create<RetailerCatnavEngagementEvent>())
        install(EventPublisherModule.create<SearchMissionsDynamoChangeEvent>())
        install(
            SingleEventConsumerModule.create<SearchMissionsDynamoChangeEventConsumer>(
                batchSize = 5000,
                multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_PRIMARY_REGION,
            ),
        )
        install(EventPublisherModule.create<LayoutElementRefreshEvent>())
        install(EventPublisherModule.create<UserMilestoneActionEvent>())
        install(EventPublisherModule.create<UserMilestoneEvent>())
        install(
            BatchEventConsumerModule.create<LayoutElementRefreshEventConsumer>(
                multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_PRIMARY_REGION,
                productArea = ProductArea.RETAILER_LAYOUT_ELEMENTS,
            ),
        )
        install(
            SingleEventConsumerModule.create<RetailerHomepageRefreshRequestedEventConsumer>(
                multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_PRIMARY_REGION,
            ),
        )
        install(
            SingleEventConsumerModule.create<LayoutGenerationJobsRequestedEventConsumer>(
                multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_ALL_REGIONS,
            ),
        )

        bind<TopShopCachedActiveEnrollmentLookup>().to<LayoutTopShopCachedActiveEnrollmentLookup>()
        bind<ShowroomProductChecker>().to<LayoutShowroomProductChecker>()
        install(LayoutBadgesModule)
        bind<PreorderableProductUtils>().to<LayoutPreorderableProductUtils>()

        bind<OpeningOrderDiscountEligibilityProvider.DataLoader>()
            .to<LayoutOpeningOrderDiscountEligibilityProviderDataLoader>()
        bind<FirstOrderIncentiveChecker.DataLoader>().to<LayoutFirstOrderIncentiveCheckerDataLoader>()
        install(RedisBackedDataProviderLoaderModule())
    }

    private fun configureCoreRecommendationDependencies() {
        install(CoreBrandMinimumsModule)
        install(MoneyModule)
        install(CoreRetailersModule)
        install(CoreRetailerConsolidationModule)
        bind<RetailerConsolidationBrandCountCoreService.DataLoader>().to<LayoutRetailerConsolidationBrandCountDataLoader>()
        install(CoreRecommendationsModule)
        install(CoreEcoFriendlyRecommendationsModule)
        install(CoreTaxonomyModule)
        install(CorePromotionalEventsModule)
        bind<PromotionalEventsService>().to<RealPromotionalEventsService>()
        install(CorePromotionalEventCacheModule)
        install(CoreBrandPromosModule)
        bind<InsiderExclusiveBrandFetcher.DataLoader>().to<LayoutInsiderExclusiveBrandFetcherDataLoader>()
        bind<PromotionalEventCatalogBrandPromoCollectionCache>()
            .to<LayoutPromotionalEventCatalogBrandPromoCollectionCache>()
        install(CoreFaireDirectAttributionWindowModule)
        install(CoreBrandPromosCollectionFilterModule)
        install(CrmServiceClientModule)
        bind<Subdomains>().to<CoreSubdomains>()
        install(CoreFaireDirectAccessManagerModule)
        bind<FaireDirectAccessManager.DataLoader>().to<LayoutFaireDirectAccessManagerDataLoader>()
        bind<FaireDirectLinkBrandLoader>().to<LayoutFaireDirectLinkBrandLoader>()
        bind<FaireDirectOgMetaDataFetcher>().to<LayoutFaireDirectOgMetaDataFetcher>()
        install(CoreFaireDirectBenefitsModule)
        install(CoreFaireDirectRelationshipModule)
        install(CoreBrandPromoPriceCalculatorModule)
        install(CoreBrandPromoCollectionsModule)
        install(CoreBrandPromoStringCalculatorModule)
        install(CoreFaireDirectDiscountBannerStringBuilderModule)
        bind<FaireDirectDiscountFetcher.DataLoader>().to<LayoutFaireDirectSignupDiscountFetcherDataLoader>()
        install(CoreFaireDirectSignupDiscountModule)
        bind<NewArrivalsBrandFetcher.DataLoader>().to<LayoutNewArrivalsBrandFetcherDataLoader>()
        bind<ListingQualityRecommendationFetcher>().to<LayoutListingQualityRecommendationsFetcher>()
        bind<ListingQualitySuggestionFetcher>().to<LayoutListingQualitySuggestionFetcher>()
        bind<BrandsInActiveCartFetcher>().to<LayoutBrandsInActiveCartFetcher>()
        bind<FollowedBrandsFetcher>().to<LayoutFollowedBrandsFetcher>()
        bind<RecentlyOrderedBrandTokensFetcher>().to<LayoutRecentlyOrderedBrandTokensFetcher>()
        bind<RecentlyViewedBrandFetcher>().to<LayoutRecentlyViewedBrandFetcher>()
        bind<ProductOptionAvailableInventoryFetcher>().to<LayoutProductOptionAvailableInventoryFetcher>()
        bind<SearchRetailerFetcher>().to<LayoutSearchRetailerFetcher>()
        bind<BrandRestrictions>().to<LayoutBrandRestrictions>()
        bind<LightFMInternalRecommender>().to<LayoutLightFMInternalRecommender>()
        install(CoreFaireFundedPromoModule)
        install(CoreOffersModule)
        install(MessengerServiceClientModule)
        bind<BrandLowestTierFreeShippingPromoFetcher>().to<RealBrandLowestTierFreeShippingPromoFetcher>()

        bind<BrandShippingZoneFetcher>().to<LayoutBrandShippingZoneFetcher>()
        bind<FreeShippingInputsLoader>().to<RealFreeShippingInputsLoader>()
        bind<FreeShippingService>().to<RealFreeShippingService>()
        bind<FreeShippingService.DataLoader>().to<LayoutFreeShippingServiceDataLoader>()
        bind<FaireDirectBenefitsFetcher.DataLoader>().to<LayoutFaireDirectBenefitsFetcherDataLoader>()
        bind<ShippingAddressResolver>().to<LayoutShippingAddressResolver>()

        install(CoreProximityInsightModule)
        install(RetailerNeighbourRegionModule)
        install(ProximityInsightDecisionModule)
        bind<StorefrontH3CellResolver.DataLoader>().to<LayoutStorefrontLocationDataLoader>()
        bind<ProximityInsightViewerProvider>().to<LayoutProximityInsightViewerProvider>()
        bind<ProximityInsightBrandStatusLoader>().to<LayoutProximityInsightBrandStatusLoader>()
        bind<ProximityInsightExclusivityDataLoader>().to<LayoutProximityInsightExclusivityDataLoader>()
        bind<ProximityInsightExclusivityAvailabilityResolver>()
            .to<LayoutProximityInsightExclusivityAvailabilityResolver>()
        install(ProximityInsightDecisionRecorderModule)
    }

    private fun configureDataProvidersAndProducers() {
        install(TopBrandCategoryPathIdentifiersProviderModule)
        bindSet<RedisBackedDataProvider<*, *>> {
            to<BestSellersProductsDataProvider>()
            to<CategoryGmvByStoreTypeProvider>()
            to<ProductSellThroughRatesProvider>()
            to<InefficientGmvBrandKeyedBrandExclusionProviderV2>()
            to<BrandShippingPostalInformationDataProvider>()
            to<GlobalPostalCodes>()
            to<BrandTopPQSProvider>()
            to<LightFMInternalRecommendationsProvider>()
            to<RetailerKnowledgeGraphStoreTypesProvider>()
            to<RetailerRecommendedCategoriesDataProvider>()
            to<SaleC1FlashSalesCarouselEligibilityDataProvider>()
            to<SwingSameBrandRecommendationsProvider>()
            to<ProductPointwiseMutualInformationRecommendationsProvider>()
        }
        bindSet<MustFinishCacheWarmer> {
            to<BestSellersProductsDataProvider>()
            to<RetailerKnowledgeGraphStoreTypesProvider>()
            to<MultiServiceSettingRegistryCacheWarmer>()
        }
        install(ProductRestrictionRulesModule())
        install(RestrictedProductsModule)
        bind<RetailerRestrictionService>().to<RealRetailerRestrictionService>()
        bind<BrandCategoryRestrictionsValidator>().to<LayoutBrandCategoryRestrictionsValidator>()
        install(OutOfBandParentEntityBumpModule)
        install(RetailersServiceClientModule)
        install(ReplicatedRetailerZipCodeProtectionModule())
        install(ExclusivityZipCodeCacheInvalidatorModule)

        install(object : HibernateModule() {
            override fun configureHibernate() {
                bindListener<LayoutRetailerPersonalizationSignalGoogleStoreTypeCacheHibernateListener>(
                    EventType.POST_INSERT,
                    EventType.POST_UPDATE,
                    EventType.POST_DELETE,
                )
                bindListener<LayoutRetailerGooglePlaceGoogleStoreTypeCacheHibernateListener>(
                    EventType.POST_INSERT,
                    EventType.POST_UPDATE,
                    EventType.POST_DELETE,
                )
            }
        })
        install(LayoutExclusivityModule())
        install(BatchEventConsumerModule.create<InvalidateRetailerExclusivityEventConsumer>())
        bind<GridLayoutElementFromProducts>().to<LayoutGridLayoutElementFromProducts>()
        bind<BrandGridComponentFromBrands>().to<LayoutBrandGridComponentFromBrands>()
        install(BrandPageSearchSuggestionsProducerModule)
        install(LayoutProductPageResponseProducerModule)
        install(LayoutSearchPageProducerModule)
        install(SearchValuePropBannerModule)
        install(SearchSuggestionsEmptyPageProducerModule)
        install(TypeaheadSearchSuggestionsProducerModule)
        install(LayoutSEOProducersModule)
        install(CorePointOfSaleModule)
        bind<LayoutComposerHelper>().to<LayoutAppComposerHelper>()
        bind<ZipCodeRetailersProvider>().to<LayoutZipCodeRetailersProvider>()

        install(LayoutTasksModule)
        install(LayoutBrazeModule)
        install(ThematicIdeasFlareModule)
        install(CoreSeoModule(useCategoryTree = true))
        bind<ImageQueriesProvider>().to<LayoutImageQueriesProvider>()
        bind<BrandRecommendationHelper>().to<LayoutBrandRecommendationHelper>()
        install(InferenceFeatureStoreModule)
        install(CoreMachineLearningModule)
        install(InferencePipelineClientModule)
        install(LayoutRankingModule)

        install(BrandPageBrandCarouselRankingModule)
        install(BrandPageRecommendersModule)
        install(BrowseTabRecommendersModule)
        install(CategoryPageGridRecommendersModule)

        bindSeeMoreRecommendersAndGraph()
        bindThematicIdeaPageRecommendersAndGraph()
        bindCartDetailsRecommendersAndGraph()
        bindCartListRecommendersAndGraph()
        bindOrdersPageRecommendersAndGraph()
        bindFairePaySetupCompleteRecommendersAndGraph()
        bindStoresLikeYoursPageRecommendersAndGraph()

        install(LayoutRecommendationsExecutorServiceModule)

        install(LayoutTrendsProducerModule)

        install(ReorderHubLayoutProducerGraphModule)

        install(BrandPageGridFilteredComponentsProducerModule)

        bind<FeaturesComputeJobPublisher>().to<NoOpFeaturesComputeJobPublisher>()

        bind<CategoryPageLayoutGenerator>().to<RealCategoryPageLayoutGenerator>()
    }

    // CategoryPageRecommenderSource (the per-request source) can't be bound via
    // bindRecommendersFromSource: its constructor resolves names against already-bound recommender
    // instances, which don't exist yet at Guice configure() time. CategoryPageFallbackRecommenderSource
    // is the static catalog every dynamic path (fallback template, ranking-key settings, algotorial
    // overrides) can reference into — see its KDoc — plus CategoryPageTitleComponentProducerRecommender
    // (always prepended, not part of the fallback template).
    private fun configureCategoryPageRecommendersAndGraph() {
        bindRecommendersFromSource<CategoryPageLayoutCompiler>(
            CategoryPageFallbackRecommenderSource.allRecommenders + listOf(
                CategoryPageTitleComponentProducerRecommender::class,
                TrendingLocalHubAssignmentSduiProducerRecommender::class,
            ),
        )

        newMapBinder<KClass<out LayoutCompiler<*>>, ViewLayoutProducerGraph>().apply {
            addBinding(CategoryPageLayoutCompiler::class).to<CategoryPageViewLayoutProducerGraphImplementation>()
        }
    }

    private fun configureProductPageRecommendersAndGraph() {
        bind<ShopPreferencesFetcher>().to<LayoutShopPreferencesFetcher>()
        bind<ProductPageLayoutFetcher>().to<ConsolidatedProductPageLayoutFetcher>()
        bind<SeeMoreLayoutFetcher>().to<MigratedSeeMoreLayoutFetcher>()
        bind<ProductAttributeFetcher>().to<LayoutProductAttributeFetcher>()
        bind<ProductCarouselFetcher>().to<RealProductCarouselFetcher>()
        bind<ProductExistsWithTokenFetcher>().to<LayoutProductExistsWithTokenFetcher>()
        bind<ProductCertificationMapFetcher>().to<LayoutProductCertificationMapFetcher>()
        bind<ProductTreeNodesFetcher>().to<LayoutProductTreeNodesFetcher>()
        bind<FaireDirectNonExpiredByUserSessionAndBrandFetcher>().to<LayoutFaireDirectNonExpiredByUserSessionAndBrandFetcher>()

        bind<ProductPageMoreFromBrandHeaderElementProvider>().to<LayoutProductPageMoreFromBrandHeaderElementProvider>()

        // Both `pdpFeedAsGrid` values only differ in the `explore` group; unioning both
        // constructions covers everything the compiler's shared page-template code can select,
        // without adding a new parameter to ProductPageRecommenderSource itself.
        bindRecommendersFromSource<ProductPageLayoutCompiler>(
            unionOf(
                ProductPageRecommenderSource(pdpFeedAsGrid = true),
                ProductPageRecommenderSource(pdpFeedAsGrid = false),
            ),
        )

        newMapBinder<KClass<out LayoutCompiler<*>>, ViewLayoutProducerGraph>().apply {
            addBinding(ProductPageLayoutCompiler::class).to<ProductPageViewLayoutProducerGraphImplementation>()
        }

        bindRecommendersFromSource<LoggedOutProductPageLayoutCompiler>(LoggedOutProductPageRecommenderSource)

        newMapBinder<KClass<out LayoutCompiler<*>>, ViewLayoutProducerGraph>().apply {
            addBinding(LoggedOutProductPageLayoutCompiler::class)
                .to<LoggedOutProductPageViewLayoutProducerGraphImplementation>()
        }
    }

    private fun configureHomepageAndDiscoverRecommenders() {
        configureHomepageRecommendersAndGraphs()
        bindHomeFeedRecommendersAndGraph()
        bindDiscoverPageRecommendersAndGraph()
        bindLoggedOutStoreTypePageRecommenders()
        bindLoggedOutHomepageRecommenders()
        bindLoggedOutCategoryPageRecommenders()
        bindFaireSourceAtcMiniShopRecommendersAndGraph()
        bindFaireSourceCheckoutInterstitialRecommendersAndGraph()
        bindPostAtcToastRecommendersAndGraph()
        configureHomepageConvertibleRecommenders()
    }

    private fun bindHomeFeedRecommendersAndGraph() {
        bindRecommendersFromSource<HomeFeedLayoutCompiler>(HomeFeedRecommenderSource)

        newMapBinder<KClass<out LayoutCompiler<*>>, ViewLayoutProducerGraph>().apply {
            addBinding(HomeFeedLayoutCompiler::class).to<HomeFeedViewLayoutProducerGraphImplementation>()
        }
    }

    private fun bindDiscoverPageRecommendersAndGraph() {
        bindRecommendersFromSource<DiscoverPageLayoutCompiler>(DiscoverPageRecommenderSource)

        newMapBinder<KClass<out LayoutCompiler<*>>, ViewLayoutProducerGraph>().apply {
            addBinding(DiscoverPageLayoutCompiler::class).to<DiscoverPageViewLayoutProducerGraphImplementation>()
        }
    }

    private fun bindLoggedOutStoreTypePageRecommenders() {
        bindRecommendersFromSource<LoggedOutStoreTypePageLayoutCompiler>(LoggedOutStoreTypePageRecommenderSource)
    }

    private fun bindLoggedOutHomepageRecommenders() {
        bindRecommendersFromSource<LoggedOutHomepageLayoutCompiler>(LoggedOutHomepageRecommenderSource)
    }

    private fun bindLoggedOutCategoryPageRecommenders() {
        bindRecommendersFromSource<LoggedOutCategoryPageLayoutCompiler>(LoggedOutCategoryPageRecommenderSource)
    }

    private fun bindFaireSourceAtcMiniShopRecommendersAndGraph() {
        bindRecommendersFromSource<FaireSourceAtcMiniShopLayoutCompiler>(FaireSourceAtcMiniShopRecommenderSource)

        newMapBinder<KClass<out LayoutCompiler<*>>, ViewLayoutProducerGraph>().apply {
            addBinding(FaireSourceAtcMiniShopLayoutCompiler::class)
                .to<FaireSourceAtcMiniShopViewLayoutProducerGraphImplementation>()
        }
    }

    private fun bindFaireSourceCheckoutInterstitialRecommendersAndGraph() {
        bindRecommendersFromSource<FaireSourceCheckoutInterstitialLayoutCompiler>(
            FaireSourceCheckoutInterstitialRecommenderSource,
        )

        newMapBinder<KClass<out LayoutCompiler<*>>, ViewLayoutProducerGraph>().apply {
            addBinding(FaireSourceCheckoutInterstitialLayoutCompiler::class)
                .to<FaireSourceCheckoutInterstitialViewLayoutProducerGraphImplementation>()
        }
    }

    private fun bindPostAtcToastRecommendersAndGraph() {
        bindRecommendersFromSource<PostAtcToastLayoutCompiler>(PostAtcToastRecommenderSource)

        newMapBinder<KClass<out LayoutCompiler<*>>, ViewLayoutProducerGraph>().apply {
            addBinding(PostAtcToastLayoutCompiler::class).to<PostAtcToastViewLayoutProducerGraphImplementation>()
        }
    }

    private fun bindSeeMoreRecommendersAndGraph() {
        bindRecommendersFromSource<MigratedSeeMoreLayoutCompiler>(
            unionOf(
                MigratedSeeMoreRecommenderSource(SeeMoreRecommenderType.RECENTLY_VIEWED),
                MigratedSeeMoreRecommenderSource(SeeMoreRecommenderType.POPULAR_WITH_STORES_LIKE_YOURS),
                MigratedSeeMoreRecommenderSource(SeeMoreRecommenderType.STORES_LIKE_YOURS_TOP_REORDERED),
                MigratedSeeMoreRecommenderSource(SeeMoreRecommenderType.STORES_LIKE_YOURS_POPULAR_NEAR_YOU),
                MigratedSeeMoreRecommenderSource(SeeMoreRecommenderType.PRODUCTS_YOU_MIGHT_KNOW),
            ),
        )

        newMapBinder<KClass<out LayoutCompiler<*>>, ViewLayoutProducerGraph>().apply {
            addBinding(MigratedSeeMoreLayoutCompiler::class).to<SeeMoreViewLayoutProducerGraphImplementation>()
        }
    }

    private fun bindThematicIdeaPageRecommendersAndGraph() {
        bindRecommendersFromSource<ThematicIdeaPageLayoutCompiler>(
            ThematicIdeaPageRecommenderSource(ideaToken = null).allRecommenders,
        )

        newMapBinder<KClass<out LayoutCompiler<*>>, ViewLayoutProducerGraph>().apply {
            addBinding(ThematicIdeaPageLayoutCompiler::class).to<ThematicIdeaPageViewLayoutProducerGraphImplementation>()
        }
    }

    private fun bindCartDetailsRecommendersAndGraph() {
        bindRecommendersFromSource<CartDetailsLayoutCompiler>(CartDetailsRecommenderSource)

        newMapBinder<KClass<out LayoutCompiler<*>>, ViewLayoutProducerGraph>().apply {
            addBinding(CartDetailsLayoutCompiler::class).to<CartDetailsViewLayoutProducerGraphImplementation>()
        }
    }

    private fun bindCartListRecommendersAndGraph() {
        bindRecommendersFromSource<CartPageLayoutCompiler>(CartPageRecommenderSource)

        newMapBinder<KClass<out LayoutCompiler<*>>, ViewLayoutProducerGraph>().apply {
            addBinding(CartPageLayoutCompiler::class).to<CartPageViewLayoutProducerGraphImplementation>()
        }
    }

    private fun bindFairePaySetupCompleteRecommendersAndGraph() {
        bindRecommendersFromSource<FairePaySetupCompleteLayoutCompiler>(FairePaySetupCompleteRecommenderSource)

        newMapBinder<KClass<out LayoutCompiler<*>>, ViewLayoutProducerGraph>().apply {
            addBinding(FairePaySetupCompleteLayoutCompiler::class)
                .to<FairePaySetupCompleteViewLayoutProducerGraphImplementation>()
        }
    }

    private fun bindStoresLikeYoursPageRecommendersAndGraph() {
        bindRecommendersFromSource<StoresLikeYoursPageLayoutCompiler>(StoresLikeYoursPageRecommenderSource)

        newMapBinder<KClass<out LayoutCompiler<*>>, ViewLayoutProducerGraph>().apply {
            addBinding(StoresLikeYoursPageLayoutCompiler::class)
                .to<StoresLikeYoursPageViewLayoutProducerGraphImplementation>()
        }
    }

    private fun bindOrdersPageRecommendersAndGraph() {
        bindRecommendersFromSource<OrdersPageLayoutCompiler>(OrdersPageRecommenderSource)

        newMapBinder<KClass<out LayoutCompiler<*>>, ViewLayoutProducerGraph>().apply {
            addBinding(OrdersPageLayoutCompiler::class).to<OrdersPageViewLayoutProducerGraphImplementation>()
        }
    }

    private fun configureFinalBindings() {
        install(ActionScopedRequestOriginationDetailsModule)

        bind<ProductRecommendationHelper>().to<LayoutProductRecommendationHelper>()
        bind<TaxonomyTypeCategoryNameFetcher>().to<LayoutTaxonomyTypeCategoryNameFetcher>()
        bind<RetailerProductBasedCollectionReadService>().to<LayoutRetailerProductBasedCollectionReadService>()
        bind<ProductsInCategorySearcher>().to<LayoutProductsInCategorySearcher>()
        bind<ProductPreorderabilityChecker>().to<LayoutProductPreorderabilityChecker>()
        bind<RetailerLayoutCalculatorService>().to<RealRetailerLayoutCalculatorService>()

        bind<BrandProductCountFilterApplier.Factory>().to<LayoutBrandProductCountFilterApplier.Factory>()
        bind<RetailerPreSignupActivitiesService>().to<LayoutRetailerPreSignupActivitiesService>()
        bind<RetailerPreSignupProductFetcher.Factory>().to<LayoutRetailerPreSignupProductFetcher.Factory>()
        bind<PersonalizedProductsFromSameBrandFetcher.Factory>()
            .to<LayoutPersonalizedProductsFromSameBrandFetcher.LayoutPersonalizedProductsFromSameBrandFetcherFactory>()
        bind<ProductPageMiniShopLayoutHelper>().to<LayoutProductPageMiniShopLayoutHelper>()
        bind<ComplementaryProductsFromSameBrandMapperApplier.Factory>()
            .to<RealComplementaryProductsFromSameBrandMapperApplier.RealComplementaryProductsFromSameBrandMapperApplierFactory>()
        bind<OwningBrandCache>().to<DelegateCacheProductsCache>()
        bind<ProductsCache>().to<LayoutProductsCache>()
        bind<DelegateCacheProductsCache.DelegateCacheLoader>().to<LayoutWireCacheProductsCacheDelegateCacheLoader>()
        bind<ApparelCategoryProductCache>().to<LayoutApparelCategoryProductCache>()
        bind<MoreFromBrandRecommendationService>().to<LayoutMoreFromBrandRecommendationService>()
        install(SeoModule)
        install(CoreImagesModule())
        install(DNSLookupModule)
        install(CoreProductGeoRestrictionsModule)
    }

    private fun configureHomepageRecommendersAndGraphs() {
        bind<HomepageLayoutFetcher>().to<RealHomepageLayoutFetcher>()

        bindRecommendersFromSource<HomepageLayoutCompiler>(HomepageRecommenderSource)
        bindRecommendersFromSource<MarketsHomepageLayoutCompiler>(MarketsHomepageRecommenderSource)

        newMapBinder<KClass<out LayoutCompiler<*>>, ViewLayoutProducerGraph>().apply {
            addBinding(HomepageLayoutCompiler::class).to<HomepageViewLayoutProducerGraphImplementation>()
            addBinding(MarketsHomepageLayoutCompiler::class).to<MarketsHomepageViewLayoutProducerGraphImplementation>()
        }
    }

    private fun configureHomepageConvertibleRecommenders() {
        newMapBinder<String, SDUICustomConvertibleRecommender>().apply {
            addBinding(ProductPageMiniShopBrandHeaderRecommender::class.simpleName)
                .to<ProductPageMiniShopBrandHeaderRecommender>()
            addBinding(ProductPageFaireSourceMiniShopHeaderRecommender::class.simpleName)
                .to<ProductPageFaireSourceMiniShopHeaderRecommender>()
            addBinding(MarketHeroBannerHomepageRecommender::class.simpleName)
                .to<MarketHeroBannerHomepageRecommender>()
            addBinding(BrandReviewMobileHomepageBannerRecommender::class.simpleName)
                .to<BrandReviewMobileHomepageBannerRecommender>()
        }
    }

    @Provides
    @Named("find-similar-images-bucket-name")
    internal fun provideFindSimilarImagesBucketName(
        env: Env,
        awsRegionProvider: Provider<AwsRegion>,
    ): String {
        val region = awsRegionProvider.get().region.ifEmpty { "us-east-1" }
        return "faire-$region-${env.name}-find-similar-images"
    }
}
