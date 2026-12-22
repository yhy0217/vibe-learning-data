package com.faire.carts

import com.faire.badges.BadgesModule
import com.faire.brand.BrandMinimums
import com.faire.brand.CoreBrandMinimumsModule
import com.faire.brand.InsiderExclusiveBrandFetcher
import com.faire.brand.NewArrivalsBrandFetcher
import com.faire.brand.minimums.PreorderMinimumGroupingProvider
import com.faire.brand.promos.AbandonedCartExpiryProvider
import com.faire.brand.promos.BrandPromoCollectionFetcher
import com.faire.brand.promos.BrandPromoCollectionFilteringService
import com.faire.brand.promos.BrandPromoDiscountMatcher
import com.faire.brand.promos.CartsAbandonedCartExpiryProvider
import com.faire.brand.promos.CartsBrandPromoCollectionFetcherDataLoader
import com.faire.brand.promos.CartsBrandPromoCollectionFilteringServiceDataLoader
import com.faire.brand.promos.CartsBrandPromoDiscountMatcherRetailerLoader
import com.faire.brand.promos.CartsFaireFundedPromoServiceDataLoader
import com.faire.brand.promos.CartsProductBrandPromoCollectionLookupTableDataLoader
import com.faire.brand.promos.CartsProductBrandPromoFetcherDataLoader
import com.faire.brand.promos.CartsPromotionalDiscountMatchingCapsCacheDataLoader
import com.faire.brand.promos.CoreBrandPromoCollectionsModule
import com.faire.brand.promos.CoreBrandPromoPriceCalculatorModule
import com.faire.brand.promos.CoreBrandPromoStringCalculatorModule
import com.faire.brand.promos.CoreBrandPromosModule
import com.faire.brand.promos.CoreFaireDirectDiscountBannerStringBuilderModule
import com.faire.brand.promos.CoreFaireFundedPromoModule
import com.faire.brand.promos.FaireFundedPromoService
import com.faire.brand.promos.ProductBrandPromoCollectionLookupTable
import com.faire.brand.promos.ProductBrandPromoFetcher
import com.faire.brand.promos.PromotionalEventFilterCriteriaProvider
import com.faire.brand.restrictions.BrandRestrictionRules
import com.faire.brand.restrictions.BrandRestrictions
import com.faire.brand.restrictions.CoreBrandRestrictionsModule
import com.faire.brands.CartsBrandMinimumsDataLoader
import com.faire.brands.CartsInsiderExclusiveBrandFetcherDataLoader
import com.faire.brands.CartsNewArrivalsBrandFetcherDataLoader
import com.faire.brands.CartsPreorderMinimumGroupingProvider
import com.faire.brands.CartsPromotionalEventFilterCriteriaProvider
import com.faire.brands.restrictions.CartsBrandRestrictionRulesDataLoader
import com.faire.brands.restrictions.CartsBrandRestrictions
import com.faire.carts.actions.PromoHighlighter
import com.faire.carts.availability.CartItemUnavailableStatusGraph
import com.faire.carts.availability.CartItemUnavailableStatusGraphImplementation
import com.faire.carts.brand_cart_details.BrandCartDetailsRecomputeModule
import com.faire.carts.braze.CartsBrazeModule
import com.faire.carts.cart_markdown.CartMarkdownModule
import com.faire.carts.client.BrandCartCollaboratorLoader
import com.faire.carts.ddp.CartsDdpBrandEligibilityChecker
import com.faire.carts.duties.RefreshProductCartsTaxDetailsJob
import com.faire.carts.duties.RefreshProductCartsTaxDetailsJobHandler
import com.faire.carts.exclusivity.CartsExclusivityModule
import com.faire.carts.faireFundedGuaranteedShipping.CartsFaireFundedGuaranteedShippingEligibilityCheckerDataLoader
import com.faire.carts.faireFundedGuaranteedShipping.CartsNoopFaireFundedGuaranteedShippingPostProcessor
import com.faire.carts.filter_sections.CartFiltersModule
import com.faire.carts.guaranteed_dtf.CartsGuaranteedDtfEligibilityChecker
import com.faire.carts.issues.CartsCartItemIssuesModule
import com.faire.carts.loaders.CartsBusinessDaysDataLoader
import com.faire.carts.loaders.CartsCoreVolumeBasedDiscountServiceDataLoader
import com.faire.carts.persistence.CartsEntitiesModule
import com.faire.carts.producers.BrandCartDetailsGraph
import com.faire.carts.producers.BrandCartDetailsGraphImplementation
import com.faire.carts.producers.CartDataFetcherGraph
import com.faire.carts.producers.CartDataFetcherGraphImplementation
import com.faire.carts.producers.CartFetcherProducerGraph
import com.faire.carts.producers.CartFetcherProducerGraphImplementation
import com.faire.carts.producers.CartSummaryProducerGraph
import com.faire.carts.producers.CartSummaryProducerGraphImplementation
import com.faire.carts.producers.CartUpdatePreloadGraph
import com.faire.carts.producers.CartUpdatePreloadGraphImplementation
import com.faire.carts.producers.CartUpdateResponseGraph
import com.faire.carts.producers.CartUpdateResponseGraphImplementation
import com.faire.carts.producers.CartUpdateWriteGraph
import com.faire.carts.producers.CartUpdateWriteGraphImplementation
import com.faire.carts.producers.CheckoutSummaryProducerGraph
import com.faire.carts.producers.CheckoutSummaryProducerGraphImplementation
import com.faire.carts.producers.FaireSourceCartFetcherProducerGraph
import com.faire.carts.producers.FaireSourceCartFetcherProducerGraphImplementation
import com.faire.carts.producers.GetBrandCartPreviewsListResponseProducerGraph
import com.faire.carts.producers.GetBrandCartPreviewsListResponseProducerGraphImplementation
import com.faire.carts.producers.GetCartListSummaryResponseProducerGraph
import com.faire.carts.producers.GetCartListSummaryResponseProducerGraphImplementation
import com.faire.carts.producers.GetFaireSourceCartPreviewResponseProducerGraph
import com.faire.carts.producers.GetFaireSourceCartPreviewResponseProducerGraphImplementation
import com.faire.carts.producers.GetReadyToCheckoutBrandTokensProducerGraph
import com.faire.carts.producers.GetReadyToCheckoutBrandTokensProducerGraphImplementation
import com.faire.carts.replication.CartsReplicationModule
import com.faire.carts.replication.CartsRetailerSettingAudienceCacheInvalidator
import com.faire.carts.restrictions.PlatformRestrictionChecker
import com.faire.carts.restrictions.PlatformRestrictionDataLoader
import com.faire.carts.restrictions.PreorderRestrictionChecker
import com.faire.carts.restrictions.PreorderRestrictionDataLoader
import com.faire.carts.retailer_engagement_signals.RetailerEngagementSignalsModule
import com.faire.carts.sessions.CartsSessionsModule
import com.faire.carts.taxes.CartsNoopTariffCodePersister
import com.faire.carts.v2.AbandonedBrandCartNudgeManager
import com.faire.carts.v2.ActionScopedCartRetailerProvider
import com.faire.carts.v2.AddCollaboratorToBrandCartsEventConsumer
import com.faire.carts.v2.BrandCartCollaboratorUtils
import com.faire.carts.v2.BrandCartReviewLoader
import com.faire.carts.v2.BrandInvoiceCartChecker
import com.faire.carts.v2.CartAuthChecker
import com.faire.carts.v2.CartBrandLoader
import com.faire.carts.v2.CartFetcher
import com.faire.carts.v2.CartItemInventoryFetcher
import com.faire.carts.v2.CartProductLeadTimeLoader
import com.faire.carts.v2.CartProductLoader
import com.faire.carts.v2.CartRetailer
import com.faire.carts.v2.CartRetailerLoader
import com.faire.carts.v2.CartsAbandonedBrandCartNudgeManagerDataLoader
import com.faire.carts.v2.CartsAbandonedBrandCartNudgeManagerProcessor
import com.faire.carts.v2.CartsBrandCartCollaboratorLoader
import com.faire.carts.v2.CartsBrandCartCollaboratorUtils
import com.faire.carts.v2.CartsBrandCartReviewLoader
import com.faire.carts.v2.CartsBrandInvoiceCartChecker
import com.faire.carts.v2.CartsCartAuthCheckerDataLoader
import com.faire.carts.v2.CartsCartBrandLoader
import com.faire.carts.v2.CartsCartItemInventoryFetcherDataLoader
import com.faire.carts.v2.CartsCartProductLoader
import com.faire.carts.v2.CartsCartRetailerLoader
import com.faire.carts.v2.CartsDraftOrderCartUpdateCheckerDataLoader
import com.faire.carts.v2.CartsProductLeadTimeLoader
import com.faire.carts.v2.DraftOrderCartUpdateChecker
import com.faire.carts.v2.ForCartsDataLoaders
import com.faire.carts.v2.ForComposedStyleCacheWarming
import com.faire.carts.v2.ForLocalizationCacheWarming
import com.faire.carts.v2.MarkBrandCartEligibleForInsiderJob
import com.faire.carts.v2.MarkBrandCartEligibleForInsiderJobHandler
import com.faire.carts.v2.ProducerCartFetcher
import com.faire.carts.v2.logging.AbandonedBrandCartNudgeCandidateRecord
import com.faire.carts.v2.logging.AbandonedBrandCartNudgeCandidateRecorder
import com.faire.carts.v2.logging.AbandonedBrandCartNudgeRequestRecord
import com.faire.carts.v2.logging.AbandonedBrandCartNudgeRequestRecorder
import com.faire.carts.v2.logging.ForAbandonedBrandCartNudgeLogging
import com.faire.carts.validators.OrderCartValidatorModule
import com.faire.common.RetailerToken
import com.faire.common.RetailerTokenProvider
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.EventPublisherModule
import com.faire.core.event.SingleEventConsumerModule
import com.faire.core.executors.FaireExecutors
import com.faire.core.firehose.FirehoseRecorderModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.localization.StringTranslatorModule
import com.faire.core.machine_learning.CoreMachineLearningModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.CurrentUserEntityProviderModule
import com.faire.core.session.employees.ReplicatedEmployeesModule
import com.faire.data.provider.RedisBackedDataProvider
import com.faire.data.provider.RedisBackedDataProviderLoaderModule
import com.faire.dates.BusinessDaysCalculator
import com.faire.direct.CartsFaireDirectRelationshipFetcherDataLoader
import com.faire.direct.CartsFaireDirectSignupDiscountFetcherDataLoader
import com.faire.direct.CoreFaireDirectAttributionWindowModule
import com.faire.direct.CoreFaireDirectBenefitsModule
import com.faire.direct.CoreFaireDirectRelationshipModule
import com.faire.direct.CoreFaireDirectSignupDiscountModule
import com.faire.direct.FaireDirectBenefitsFetcher
import com.faire.direct.FaireDirectDiscountFetcher
import com.faire.direct.FaireDirectRelationshipFetcher
import com.faire.entities.RealInternalEntityClientModule
import com.faire.events.EventRecorderModule
import com.faire.fbf.faire_source.FaireSourceDoubleDashWindowCalculator
import com.faire.images.RealInternalImageClientModule
import com.faire.inalytics.client.InalyticsServiceClientModule
import com.faire.inference.features.InferenceFeatureStoreClientModule
import com.faire.inference.features.store.InferenceFeatureStoreModule
import com.faire.layout.server_driven_ui_converters.ActionScopedSDUILayoutSettingConfigProvider
import com.faire.layout.server_driven_ui_converters.SDUILayoutSettingConfiguration
import com.faire.money.CartsCurrencyConversionRateEventConsumer
import com.faire.money.MoneyModule
import com.faire.orders.CartsRetailerOrderedBrandsCacheDataLoader
import com.faire.orders.CartsScheduledOrdersCriteriaCheckerDataLoader
import com.faire.orders.CoreBrandDiscountNameModule
import com.faire.orders.CoreOrdersModule
import com.faire.orders.InternalCustomProductBrandOrderClientModule
import com.faire.orders.InternalOrderCalculatorServiceModule
import com.faire.orders.RetailerOrderedBrandsCache
import com.faire.orders.brand_orders.CoreBrandOrderSetting
import com.faire.orders.scheduled_orders.ScheduledOrdersCriteriaChecker
import com.faire.persistence.JobPublisherEntityListenerModule
import com.faire.prepack.PrePacksModule
import com.faire.product.CartsListingQualityRecommendationsFetcher
import com.faire.product.CoreProductsPersistenceModule
import com.faire.product.FetchVariationMapLocalizedDataJob
import com.faire.product.FetchVariationMapLocalizedDataJobHandler
import com.faire.product.ProductDescriptionSettings
import com.faire.product.ProductVariationMapEventConsumer
import com.faire.product.restrictions.CartsProductGeoRestrictionRulesDataLoader
import com.faire.product_listing_quality.ListingQualityRecommendationFetcher
import com.faire.product_listing_quality.decision.ProductContentDecisionModule
import com.faire.product_listing_quality.suggestion.CartsListingQualitySuggestionFetcher
import com.faire.product_listing_quality.suggestion.ListingQualitySuggestionFetcher
import com.faire.product_restrictions.CoreProductGeoRestrictionsModule
import com.faire.product_restrictions.ProductGeoRestrictionRules
import com.faire.products.inventory.InventoryQuantityAdaptersModule
import com.faire.promocodes.CartsPromoCodeUsageChecker
import com.faire.promocodes.PromoCodeUsageChecker
import com.faire.promocodes.rules.CartsOrderHistoryChecker
import com.faire.promocodes.rules.OrderHistoryChecker
import com.faire.promotional_events.CartsPromoHighlighterDataLoader
import com.faire.promotional_events.CorePromotionalEventsModule
import com.faire.promotional_events.PromotionalDiscountMatchingCapsProvider
import com.faire.promotional_events.PromotionalEventsService
import com.faire.promotional_events.RealPromotionalEventsService
import com.faire.recommendations.activity.UserInteractionEventPublisherModule
import com.faire.relationship_statistics.CoreVolumeBasedDiscountModule
import com.faire.relationship_statistics.CoreVolumeBasedDiscountService
import com.faire.restricted_products.TaxonomyRestrictionV3DataProvider
import com.faire.retailers.ApparelRetailerChecker
import com.faire.retailers.AudienceBasedApparelRetailerChecker
import com.faire.retailers.CoreRetailersModule
import com.faire.retailers.client.RetailersServiceClientModule
import com.faire.retailers.free_shipping.CartsFaireDirectFreeShippingDataLoader
import com.faire.retailers.free_shipping.CartsFreeShippingCheckerDataLoader
import com.faire.retailers.free_shipping.ClientInsiderFreeShippingCheckerModule
import com.faire.retailers.free_shipping.CoreFreeShippingRulesModule
import com.faire.retailers.free_shipping.FaireDirectFreeShippingRule
import com.faire.retailers.free_shipping.FreeShippingChecker
import com.faire.retailers.free_shipping.InsiderDataLoaderErrorStrategy
import com.faire.retailers.free_shipping.InsiderInvalidateBenefitsCachesEventConsumer
import com.faire.retailers.free_shipping.InvalidateRetailersInsiderBenefitsCacheEventConsumer
import com.faire.retailers.insider.CartAvailableMembershipDataLoader
import com.faire.retailers.insider.CoreInsiderEligibilityService
import com.faire.retailers.insider.InsiderCoreContentModule
import com.faire.retailers.insider.InsiderCoreModule
import com.faire.retailers.insider.RealCoreInsiderEligibilityService
import com.faire.retailers.insider.free_shipping.InsiderFreeShippingDataService
import com.faire.retailers.insider.free_shipping.InsiderFreeShippingRoleService
import com.faire.retailers.insider.free_shipping.NoopInsiderFreeShippingDataService
import com.faire.retailers.insider.free_shipping.NoopInsiderFreeShippingRoleDataLoader
import com.faire.retailers.insider.free_shipping.RealInsiderFreeShippingRoleService
import com.faire.retailers.offers.CoreIncentiveCampaignMessageProviderModule
import com.faire.retailers.offers.CoreOffersModule
import com.faire.retailers.offers.first_order_incentive.FirstOrderIncentiveChecker
import com.faire.retailers.offers.first_order_incentive.FirstOrderIncentiveHistoryLoader
import com.faire.retailers.offers.first_order_incentive_discount.CartsFirstOrderIncentiveCheckerDataLoader
import com.faire.retailers.offers.first_order_incentive_discount.CartsOpeningOrderDiscountEligibilityProviderDataLoader
import com.faire.retailers.offers.opening_order_discount.OpeningOrderDiscountEligibilityProvider
import com.faire.retailers.signup_incentive_overlap.CoreFaireDirectRetailerWithFoiModule
import com.faire.risk.RuleResultKinesisRecorder
import com.faire.risk.RuleRunnerModule
import com.faire.settings.CoreTaxSetting
import com.faire.settings.definitions.registry.bindSettingsCollections
import com.faire.shipments.CartsBrandShippingZoneFetcher
import com.faire.shipments.CartsShippingEstimationModule
import com.faire.shipments.CoreShipmentsModule
import com.faire.shipments.boosting.BrandShippingPostalInformationDataProvider
import com.faire.shipments.boosting.BrandTopShipFromAddressDataProvider
import com.faire.shipments.boosting.PostalCodePairZoneProvider
import com.faire.shipments.boosting.ShippingCostBoostingDataProvider
import com.faire.shipments.client.ShipToAddressClientModule
import com.faire.shipments.cost.ShippingCostExplainerModule
import com.faire.shipments.cost_prediction.BrandLowestTierFreeShippingPromoFetcher
import com.faire.shipments.cost_prediction.BrandShippingZoneFetcher
import com.faire.shipments.cost_prediction.CoreShipmentsCostPredictionModule
import com.faire.shipments.cost_prediction.GuaranteedShippingEstimatesDataFetcher
import com.faire.shipments.cost_prediction.RealBrandLowestTierFreeShippingPromoFetcher
import com.faire.shipments.ddp.DdpBrandEligibilityChecker
import com.faire.shipments.faireFundedGuaranteedShipping.FaireFundedGuaranteedShippingEligibilityChecker
import com.faire.shipments.faireFundedGuaranteedShipping.FaireFundedGuaranteedShippingPostProcessor
import com.faire.shipments.guaranteed_dtf.RetailerUpfrontDtfEligibilityChecker
import com.faire.shipments.shipping_estimates.CartsGuaranteedShippingEstimatesDataFetcher
import com.faire.tariff_codes.TariffCodePersister
import com.faire.taxes.CartsEstimatedTaxDetailsGeneratorDataLoader
import com.faire.taxes.CartsNoOpReducedRatesDataLoader
import com.faire.taxes.CoreTaxNameProviderModule
import com.faire.taxes.CoreTaxesModule
import com.faire.taxes.EstimatedTaxDetailsGenerator
import com.faire.taxes.TaxServicesModule
import com.faire.taxes.countries.ReducedRatesDataLoader
import com.faire.unlisted_products.UnlistedProductsModule
import com.google.inject.Provides
import com.google.inject.TypeLiteral
import jakarta.inject.Singleton
import misk.scope.ActionScopedProviderModule
import java.util.Optional
import java.util.concurrent.ExecutorService

internal class CartsAppCommonModule(
    private val config: CartsAppConfig,
) : KAbstractModule() {
    override fun configure() {
        install(CartsActionsModule)
        install(CartsCartItemIssuesModule)
        install(CartsEntitiesModule)
        install(CartsEntityChangeLogModule)
        install(CartsExclusivityModule())
        install(CartsReplicationModule)
        install(CartsLocalizationModule)
        install(CartsDateFormatterModule)
        install(CartsSessionsModule)
        install(CartsWireCacheModule)
        install(CartsWireFilterModule)
        install(CartsShippingEstimationModule)
        install(CoreBrandPromosModule)
        install(CoreBrandPromoCollectionsModule)
        install(CoreBrandPromoPriceCalculatorModule)
        install(CoreBrandPromoStringCalculatorModule)
        install(CoreBrandRestrictionsModule)
        install(CoreBrandDiscountNameModule)
        install(CoreProductGeoRestrictionsModule)
        install(ProductContentDecisionModule)
        install(CoreFaireDirectBenefitsModule)
        install(CoreFaireDirectRelationshipModule)
        install(CoreFaireDirectAttributionWindowModule)
        install(CoreFaireDirectDiscountBannerStringBuilderModule)
        install(CoreFaireDirectSignupDiscountModule)
        install(CoreFaireDirectRetailerWithFoiModule)
        install(CoreFaireFundedPromoModule)
        install(CoreFreeShippingRulesModule)
        install(CoreOffersModule)
        install(CoreIncentiveCampaignMessageProviderModule)
        install(CoreOrdersModule)
        install(CoreRetailersModule)
        install(CoreTaxesModule)
        install(CoreTaxNameProviderModule)
        install(CoreVolumeBasedDiscountModule)
        bind<DdpBrandEligibilityChecker>().to<CartsDdpBrandEligibilityChecker>()
        bind<RetailerUpfrontDtfEligibilityChecker>().to<CartsGuaranteedDtfEligibilityChecker>()
        install(EventRecorderModule)
        install(InsiderCoreModule)
        install(InsiderCoreContentModule)
        install(ClientInsiderFreeShippingCheckerModule(config.faire_api, InsiderDataLoaderErrorStrategy.RETURN_EMPTY))
        install(ShipToAddressClientModule(config.faire_api))
        install(PrePacksModule)
        install(ReplicatedEmployeesModule)
        install(MoneyModule)
        install(StringTranslatorModule)
        install(TaxServicesModule)
        install(CorePromotionalEventsModule)
        install(InalyticsServiceClientModule())
        install(InventoryQuantityAdaptersModule)
        install(BadgesModule(enableShowroomBadge = false, enableVolumePricingBadge = false, enableProductSalesInsightBadge = false))
        install(OrderCartValidatorModule)
        install(RealInternalEntityClientModule)
        install(RealInternalImageClientModule)
        install(ShippingCostExplainerModule)
        install(SqlDelightModule())
        install(RetailersServiceClientModule)
        install(CurrentUserEntityProviderModule)
        install(UnlistedProductsModule)
        install(InternalCustomProductBrandOrderClientModule(config.faire_api))
        install(InternalCartSummaryServiceModule)
        install(InternalOrderCalculatorServiceModule)
        install(ShipToAddressClientModule(config.faire_api))
        install(InferenceFeatureStoreModule)
        install(RuleRunnerModule)
        install(CoreShipmentsModule)
        install(CoreShipmentsCostPredictionModule)
        install(CoreMachineLearningModule)
        install(InferenceFeatureStoreClientModule)
        install(JobPublisherEntityListenerModule)
        install(CoreProductsPersistenceModule)
        install(BrandCartDetailsRecomputeModule)
        install(CartFiltersModule)
        install(CartsBrazeModule)
        install(RetailerEngagementSignalsModule)
        install(CartMarkdownModule)

        install(EventPublisherModule.create<UserAddedCartItemEvent>())
        install(UserInteractionEventPublisherModule)
        install(EventPublisherModule.create<CartBrandUpdatesEvent>())
        install(EventPublisherModule.create<AddCollaboratorToBrandCartsEvent>())
        install(EventPublisherModule.create<SendBrandCartReviewRequestEmailsEvent>())
        install(EventPublisherModule.create<FaireSourceCartReviewRequestEvent>())
        install(EventPublisherModule.create<RecalculateBrandCartReviewAlertBannersEvent>())
        install(EventPublisherModule.create<RefreshCartTaxDetailsEvent>())
        install(EventPublisherModule.create<CartItemEvent>())
        install(EventPublisherModule.create<ProductUpdateRefreshCartTaxDetailsEvent>())
        install(SingleEventConsumerModule.create<AddCollaboratorToBrandCartsEventConsumer>())
        install(SingleEventConsumerModule.create<CartsAccountUserDeactivatedEventConsumer>())
        install(SingleEventConsumerModule.create<CartsCurrencyConversionRateEventConsumer>(batchSize = 2000))
        install(SingleEventConsumerModule.create<InsiderInvalidateBenefitsCachesEventConsumer>())
        install(BatchEventConsumerModule.create<InvalidateRetailersInsiderBenefitsCacheEventConsumer>())
        install(BatchEventConsumerModule.create<ProductVariationMapEventConsumer>(batchSize = 100))
        install(BatchEventConsumerModule.create<CartsRetailerSettingAudienceCacheInvalidator>())

        binder().bindSettingsCollections(
            CoreBrandOrderSetting,
            CoreTaxSetting,
            ProductDescriptionSettings,
        )

        install(object : ActionScopedProviderModule() {
            override fun configureProviders() {
                bindProvider(
                    type = object : TypeLiteral<CartRetailer>() {},
                    providerType = ActionScopedCartRetailerProvider::class,
                )
                bindProvider(
                    type = object : TypeLiteral<Optional<RetailerToken>>() {},
                    providerType = RetailerTokenProvider::class,
                )
                bindProvider(
                    type = object : TypeLiteral<SDUILayoutSettingConfiguration>() {},
                    providerType = ActionScopedSDUILayoutSettingConfigProvider::class,
                )
            }
        })

        install(FirehoseRecorderModule<RuleResultKinesisRecorder.RuleResultRecord, RuleResultKinesisRecorder>())
        install(
            FirehoseRecorderModule<AbandonedBrandCartNudgeRequestRecord, AbandonedBrandCartNudgeRequestRecorder>(),
        )
        install(
            FirehoseRecorderModule<AbandonedBrandCartNudgeCandidateRecord, AbandonedBrandCartNudgeCandidateRecorder>(),
        )

        bindSet<RedisBackedDataProvider<*, *>> {
            to<TaxonomyRestrictionV3DataProvider>()
        }
        install(RedisBackedDataProviderLoaderModule())

        bindSet<RedisBackedDataProvider<*, *>> {
            to<PostalCodePairZoneProvider>()
            to<BrandShippingPostalInformationDataProvider>()
            to<ShippingCostBoostingDataProvider>()
            to<BrandTopShipFromAddressDataProvider>()
        }

        install(CoreBrandMinimumsModule)
        bind<PlatformRestrictionChecker.DataLoader>().to<PlatformRestrictionDataLoader>()
        bind<PreorderRestrictionChecker.DataLoader>().to<PreorderRestrictionDataLoader>()
        bind<BrandRestrictions>().to<CartsBrandRestrictions>()
        bind<CoreInsiderEligibilityService>().to<RealCoreInsiderEligibilityService>()
        bind<CoreInsiderEligibilityService.DataLoader>().to<CartAvailableMembershipDataLoader>()
        bind<InsiderFreeShippingDataService>().to<NoopInsiderFreeShippingDataService>()
        bind<FaireFundedGuaranteedShippingPostProcessor>().to<CartsNoopFaireFundedGuaranteedShippingPostProcessor>()
        bind<FaireFundedGuaranteedShippingEligibilityChecker.DataLoader>()
            .to<CartsFaireFundedGuaranteedShippingEligibilityCheckerDataLoader>()
        bind<InsiderFreeShippingRoleService>().to<RealInsiderFreeShippingRoleService>()
        bind<InsiderFreeShippingRoleService.DataLoader>().to<NoopInsiderFreeShippingRoleDataLoader>()
        bind<BrandMinimums.DataLoader>().to<CartsBrandMinimumsDataLoader>()
        bind<PreorderMinimumGroupingProvider>().to<CartsPreorderMinimumGroupingProvider>()
        bind<FaireDirectBenefitsFetcher.DataLoader>().to<CartsFaireDirectBenefitsFetcherDataLoader>()
        bind<BrandPromoDiscountMatcher.RetailerLoader>().to<CartsBrandPromoDiscountMatcherRetailerLoader>()
        bind<EstimatedTaxDetailsGenerator.DataLoader>().to<CartsEstimatedTaxDetailsGeneratorDataLoader>()
        bind<FaireDirectFreeShippingRule.DataLoader>().to<CartsFaireDirectFreeShippingDataLoader>()
        bind<OpeningOrderDiscountEligibilityProvider.DataLoader>()
            .to<CartsOpeningOrderDiscountEligibilityProviderDataLoader>()
        bind<FirstOrderIncentiveChecker.DataLoader>().to<CartsFirstOrderIncentiveCheckerDataLoader>()
        bind<FirstOrderIncentiveHistoryLoader>().to<CartsFirstOrderIncentiveCheckerDataLoader>()
        bind<OrderHistoryChecker>().to<CartsOrderHistoryChecker>()
        bind<ProductBrandPromoFetcher.DataLoader>().to<CartsProductBrandPromoFetcherDataLoader>()
        bind<ProductBrandPromoCollectionLookupTable.DataLoader>()
            .to<CartsProductBrandPromoCollectionLookupTableDataLoader>()
        bind<PromotionalDiscountMatchingCapsProvider.DataLoader>().to<CartsPromotionalDiscountMatchingCapsCacheDataLoader>()
        bind<PromotionalEventFilterCriteriaProvider>().to<CartsPromotionalEventFilterCriteriaProvider>()
        bind<RetailerOrderedBrandsCache.DataLoader>().to<CartsRetailerOrderedBrandsCacheDataLoader>()
        bind<ReducedRatesDataLoader>().to<CartsNoOpReducedRatesDataLoader>()
        bind<PromoCodeUsageChecker>().to<CartsPromoCodeUsageChecker>()
        bind<NewArrivalsBrandFetcher.DataLoader>().to<CartsNewArrivalsBrandFetcherDataLoader>()
        bind<InsiderExclusiveBrandFetcher.DataLoader>().to<CartsInsiderExclusiveBrandFetcherDataLoader>()
        bind<FaireDirectDiscountFetcher.DataLoader>().to<CartsFaireDirectSignupDiscountFetcherDataLoader>()
        bind<FaireFundedPromoService.DataLoader>().to<CartsFaireFundedPromoServiceDataLoader>()
        bind<BrandPromoCollectionFetcher.DataLoader>().to<CartsBrandPromoCollectionFetcherDataLoader>()
        bind<FaireDirectRelationshipFetcher.DataLoader>().to<CartsFaireDirectRelationshipFetcherDataLoader>()
        bind<BrandPromoCollectionFilteringService.DataLoader>()
            .to<CartsBrandPromoCollectionFilteringServiceDataLoader>()
        bind<FaireSourceDoubleDashWindowCalculator.DataLoader>()
            .to<CartsFaireSourceDoubleDashWindowCalculatorDataLoader>()
        bind<AbandonedCartExpiryProvider>().to<CartsAbandonedCartExpiryProvider>()
        bind<FreeShippingChecker.DataLoader>().to<CartsFreeShippingCheckerDataLoader>()
        bind<CartAuthChecker.DataLoader>().to<CartsCartAuthCheckerDataLoader>()
        bind<CartRetailerLoader>().to<CartsCartRetailerLoader>()
        bind<CartProductLoader>().to<CartsCartProductLoader>()
        bind<CartProductLeadTimeLoader>().to<CartsProductLeadTimeLoader>()
        bind<BrandCartReviewLoader>().to<CartsBrandCartReviewLoader>()
        bind<CartBrandLoader>().to<CartsCartBrandLoader>()
        bind<BrandRestrictionRules.DataLoader>().to<CartsBrandRestrictionRulesDataLoader>()
        bind<ProductGeoRestrictionRules.DataLoader>().to<CartsProductGeoRestrictionRulesDataLoader>()
        bind<PromoHighlighter.DataLoader>().to<CartsPromoHighlighterDataLoader>()
        bind<BrandCartCollaboratorLoader>().to<CartsBrandCartCollaboratorLoader>()
        bind<BrandCartCollaboratorUtils>().to<CartsBrandCartCollaboratorUtils>()
        bind<DraftOrderCartUpdateChecker.DataLoader>().to<CartsDraftOrderCartUpdateCheckerDataLoader>()
        bind<CartItemInventoryFetcher.DataLoader>().to<CartsCartItemInventoryFetcherDataLoader>()
        bind<ScheduledOrdersCriteriaChecker.DataLoader>().to<CartsScheduledOrdersCriteriaCheckerDataLoader>()
        bind<AbandonedBrandCartNudgeManager.DataLoader>().to<CartsAbandonedBrandCartNudgeManagerDataLoader>()
        bind<AbandonedBrandCartNudgeManager.Processor>().to<CartsAbandonedBrandCartNudgeManagerProcessor>()
        bind<ApparelRetailerChecker>().to<AudienceBasedApparelRetailerChecker>()
        bind<BrandInvoiceCartChecker>().to<CartsBrandInvoiceCartChecker>()
        bind<TariffCodePersister>().to<CartsNoopTariffCodePersister>()
        bind<BrandLowestTierFreeShippingPromoFetcher>().to<RealBrandLowestTierFreeShippingPromoFetcher>()
        bind<BrandShippingZoneFetcher>().to<CartsBrandShippingZoneFetcher>()
        bind<GuaranteedShippingEstimatesDataFetcher>().to<CartsGuaranteedShippingEstimatesDataFetcher>()
        bind<ListingQualityRecommendationFetcher>().to<CartsListingQualityRecommendationsFetcher>()
        bind<ListingQualitySuggestionFetcher>().to<CartsListingQualitySuggestionFetcher>()
        bind<BusinessDaysCalculator.BusinessDaysDataLoader>().to<CartsBusinessDaysDataLoader>()
        bind<CoreVolumeBasedDiscountService.DataLoader>().to<CartsCoreVolumeBasedDiscountServiceDataLoader>()
        bind<CartFetcherProducerGraph>().to<CartFetcherProducerGraphImplementation>()
        bind<FaireSourceCartFetcherProducerGraph>().to<FaireSourceCartFetcherProducerGraphImplementation>()
        bind<CartItemUnavailableStatusGraph>().to<CartItemUnavailableStatusGraphImplementation>()
        bind<CartDataFetcherGraph>().to<CartDataFetcherGraphImplementation>()
        bind<CartUpdatePreloadGraph>().to<CartUpdatePreloadGraphImplementation>()
        bind<CartUpdateResponseGraph>().to<CartUpdateResponseGraphImplementation>()
        bind<CartUpdateWriteGraph>().to<CartUpdateWriteGraphImplementation>()
        bind<BrandCartDetailsGraph>().to<BrandCartDetailsGraphImplementation>()
        bind<GetBrandCartPreviewsListResponseProducerGraph>()
            .to<GetBrandCartPreviewsListResponseProducerGraphImplementation>()
        bind<GetFaireSourceCartPreviewResponseProducerGraph>()
            .to<GetFaireSourceCartPreviewResponseProducerGraphImplementation>()
        bind<GetCartListSummaryResponseProducerGraph>().to<GetCartListSummaryResponseProducerGraphImplementation>()
        bind<GetReadyToCheckoutBrandTokensProducerGraph>().to<GetReadyToCheckoutBrandTokensProducerGraphImplementation>()
        bind<CartSummaryProducerGraph>().to<CartSummaryProducerGraphImplementation>()
        bind<CheckoutSummaryProducerGraph>().to<CheckoutSummaryProducerGraphImplementation>()
        bind<CartFetcher>().to<ProducerCartFetcher>()
        bind<PromotionalEventsService>().to<RealPromotionalEventsService>()

        install(
            AmazonSqsQueueConfig
                .builder<MarkBrandCartEligibleForInsiderJob>()
                .queueName("mark-brand-cart-eligible-for-insider-job")
                .handlerClass<MarkBrandCartEligibleForInsiderJobHandler>()
                .defaultConsumerCount(4)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<FetchVariationMapLocalizedDataJob>()
                .queueName("fetch-variation-map-localization-data-job")
                .handlerClass<FetchVariationMapLocalizedDataJobHandler>()
                .defaultConsumerCount(16)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<RefreshProductCartsTaxDetailsJob>()
                .queueName("refresh-product-carts-tax-details-job")
                .handlerClass<RefreshProductCartsTaxDetailsJobHandler>()
                .defaultConsumerCount(4)
                .buildModule(),
        )
    }

    @Provides
    @Singleton
    @ForCartsDataLoaders
    internal fun providesCartsDataLoadersExecutorService(
        faireExecutors: FaireExecutors,
    ): ExecutorService {
        return faireExecutors.newVirtualThreadPerTaskExecutor("carts-data-loaders")
    }

    /**
     * Warming is the first work to shed when carts is busy, so this pool is bounded and drops rather than
     * queueing without limit. CALLER_RUNS would be wrong here: it puts composition back on the request
     * thread, which is the cost warming exists to keep off it.
     */
    @Provides
    @Singleton
    @ForComposedStyleCacheWarming
    internal fun providesComposedStyleCacheWarmingExecutorService(
        faireExecutors: FaireExecutors,
    ): ExecutorService {
        return faireExecutors.newFixedThreadPool(
            executorServiceName = "carts-composed-style-cache-warming",
            threadPoolSize = COMPOSED_STYLE_CACHE_WARMING_THREADS,
            maxThreadPoolQueueSize = COMPOSED_STYLE_CACHE_WARMING_QUEUE_SIZE,
            workRejectionPolicy = FaireExecutors.WorkRejectionPolicy.SILENTLY_DISCARD,
        )
    }

    /**
     * Warming the translation map cache sheds before anything else, for the same reasons as the composed style
     * pool above: one task per product token, dropped rather than queued without limit.
     */
    @Provides
    @Singleton
    @ForLocalizationCacheWarming
    internal fun providesLocalizationCacheWarmingExecutorService(
        faireExecutors: FaireExecutors,
    ): ExecutorService {
        return faireExecutors.newFixedThreadPool(
            executorServiceName = "carts-localization-cache-warming",
            threadPoolSize = LOCALIZATION_CACHE_WARMING_THREADS,
            maxThreadPoolQueueSize = LOCALIZATION_CACHE_WARMING_QUEUE_SIZE,
            workRejectionPolicy = FaireExecutors.WorkRejectionPolicy.SILENTLY_DISCARD,
        )
    }

    @Provides
    @Singleton
    @ForAbandonedBrandCartNudgeLogging
    internal fun providesAbandonedBrandCartNudgeLoggingExecutorService(
        faireExecutors: FaireExecutors,
    ): ExecutorService {
        return faireExecutors.newFixedThreadPool(
            executorServiceName = "carts-abandoned-brand-cart-nudge-logging",
            threadPoolSize = ABANDONED_BRAND_CART_NUDGE_LOGGING_THREADS,
            maxThreadPoolQueueSize = ABANDONED_BRAND_CART_NUDGE_LOGGING_QUEUE_SIZE,
            workRejectionPolicy = FaireExecutors.WorkRejectionPolicy.SILENTLY_DISCARD,
        )
    }
}

private const val ABANDONED_BRAND_CART_NUDGE_LOGGING_THREADS = 4
private const val ABANDONED_BRAND_CART_NUDGE_LOGGING_QUEUE_SIZE = 1000
private const val COMPOSED_STYLE_CACHE_WARMING_THREADS = 5
private const val COMPOSED_STYLE_CACHE_WARMING_QUEUE_SIZE = 1000
private const val LOCALIZATION_CACHE_WARMING_THREADS = 5
private const val LOCALIZATION_CACHE_WARMING_QUEUE_SIZE = 1000
