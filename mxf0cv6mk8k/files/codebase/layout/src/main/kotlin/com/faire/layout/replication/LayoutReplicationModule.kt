package com.faire.layout.replication

import com.faire.address.AddressEvent
import com.faire.brand.reviews.BrandReviewRecommendationRequestEvent
import com.faire.catalogs.products.ProductCustomizationEvent
import com.faire.categories.CategoryNavigationCriteriaEvent
import com.faire.categories.CategoryTreeNodeEvent
import com.faire.categories.navigations.NavigationTreeNodeEvent
import com.faire.common.TokenType
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND_REVIEW_RECOMMENDATION_REQUEST
import com.faire.common.TokenType.BRAND_SHIPPING_ORIGIN
import com.faire.common.TokenType.BRAND_SPECIFIC_CREDIT
import com.faire.common.TokenType.CATEGORY_NAVIGATION_CRITERIA
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.common.TokenType.EXCLUSIVITY_AGREEMENT
import com.faire.common.TokenType.EXCLUSIVITY_AGREEMENT_REQUEST
import com.faire.common.TokenType.FLASH_SALE
import com.faire.common.TokenType.FLASH_SALE_ITEM
import com.faire.common.TokenType.GOOGLE_STORE_TYPE
import com.faire.common.TokenType.NAVIGATION_TREE_NODE
import com.faire.common.TokenType.OFFER
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.TokenType.RETAILER_BRAND_INSIGHT
import com.faire.common.TokenType.RETAILER_STORE
import com.faire.common.TokenType.SAMPLE_REQUEST
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.event.ExposedReplicatedEntityEventConsumer
import com.faire.core.event.MultiRegionStrategy
import com.faire.core.event.SingleEventConsumerModule
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.exclusivity.ExclusivityAgreementEvent
import com.faire.exclusivity.ExclusivityAgreementRequestEvent
import com.faire.layout.persistence.DbAddress
import com.faire.layout.persistence.DbBrandAccount
import com.faire.layout.persistence.DbBrandReviewRecommendationRequest
import com.faire.layout.persistence.DbBrandShippingOrigin
import com.faire.layout.persistence.DbBrandSpecificCredit
import com.faire.layout.persistence.DbCategoryNavigationCriteria
import com.faire.layout.persistence.DbCategoryTreeNode
import com.faire.layout.persistence.DbExclusivityAgreement
import com.faire.layout.persistence.DbExclusivityAgreementRequest
import com.faire.layout.persistence.DbFlashSale
import com.faire.layout.persistence.DbFlashSaleItem
import com.faire.layout.persistence.DbGoogleStoreType
import com.faire.layout.persistence.DbGrowWithFaireEnrolment
import com.faire.layout.persistence.DbNavigationTreeNode
import com.faire.layout.persistence.DbOffer
import com.faire.layout.persistence.DbProductCustomization
import com.faire.layout.persistence.DbRetailerAudience
import com.faire.layout.persistence.DbRetailerBrandInsight
import com.faire.layout.persistence.DbRetailerPersonalizationSignal
import com.faire.layout.persistence.DbRetailerStore
import com.faire.layout.persistence.DbRetailerVendorUploadMatch
import com.faire.layout.persistence.DbSampleRequest
import com.faire.layout.persistence.DbTaxonomyAttribute
import com.faire.layout.persistence.DbTaxonomyAttributeValue
import com.faire.layout.persistence.DbTaxonomyType
import com.faire.leads.BrandAccountEvent
import com.faire.orders.events.BrandSpecificCreditEvent
import com.faire.orders.events.GrowWithFaireEnrolmentEvent
import com.faire.orders.flash_sales.FlashSaleEvent
import com.faire.orders.flash_sales.FlashSaleItemEvent
import com.faire.pos.PosLinkInventorySyncEventConsumer
import com.faire.pos.ProductOptionMatchEventConsumer
import com.faire.pos.RetailerPosProductOptionInventoryEventConsumer
import com.faire.retailers.OfferEvent
import com.faire.retailers.RetailerAudienceEvent
import com.faire.retailers.RetailerBrandInsightEvent
import com.faire.retailers.RetailerPersonalizationSignalsEvent
import com.faire.retailers.RetailerStoreEvent
import com.faire.retailers.RetailerVendorUploadMatchEvent
import com.faire.retailers.events.LayoutOnlineGstClassificationProjectionConsumer
import com.faire.retailers.style_quiz.GoogleStoreTypeEvent
import com.faire.samples.SampleRequestEvent
import com.faire.shipments.BrandShippingOriginEvent
import com.faire.taxonomy.TaxonomyAttributeEvent
import com.faire.taxonomy.TaxonomyAttributeValueEvent
import com.faire.taxonomy.TaxonomyTypeEvent

internal object LayoutReplicationModule : KAbstractModule() {
    override fun configure() {
        configureCategoryAndNavigationConsumers()
        configureTaxonomyConsumers()
        configureProductConsumers()
        configureBrandConsumers()
        configureRetailerConsumers()
        configureOrderConsumers()
        configureSeoConsumers()
        configurePlatformConsumers()
    }

    private fun configureCategoryAndNavigationConsumers() {
        install(BatchEventConsumerModule.create<CategoryTreeNodeLocalizedDataEventConsumer>())
        install(
            BatchEventConsumerModule.create<
                BatchReplicatedExposedEntityEventConsumer<
                    DbCategoryTreeNode,
                    CategoryTreeNodeEvent,
                    CATEGORY_TREE_NODE,
                    >,
                >(
                productArea = ProductArea.LAYOUT_SERVICE,
            ),
        )
        install(BatchEventConsumerModule.create<CategoryTreeNodeTaxonomyTypeEventConsumer>())
        install(BatchEventConsumerModule.create<CategoryTreeNodeProductEventConsumer>())
        install(BatchEventConsumerModule.create<CategoryTreeNodeMetadataEventConsumer>())
        install(
            BatchEventConsumerModule.create<
                BatchReplicatedExposedEntityEventConsumer<
                    DbCategoryNavigationCriteria,
                    CategoryNavigationCriteriaEvent,
                    CATEGORY_NAVIGATION_CRITERIA,
                    >,
                >(
                productArea = ProductArea.LAYOUT_SERVICE,
            ),
        )
        install(
            BatchEventConsumerModule.create<
                BatchReplicatedExposedEntityEventConsumer<
                    DbNavigationTreeNode,
                    NavigationTreeNodeEvent,
                    NAVIGATION_TREE_NODE,
                    >,
                >(),
        )
        install(BatchEventConsumerModule.create<NavigationTreeNodeLocalizedDataEventConsumer>())
    }

    private fun configureTaxonomyConsumers() {
        install(
            SingleEventConsumerModule.create<ExposedReplicatedEntityEventConsumer<DbTaxonomyType, TaxonomyTypeEvent>>(
                productArea = ProductArea.LAYOUT_SERVICE,
            ),
        )
        install(SingleEventConsumerModule.create<TaxonomyTypeLocalizedDataEventConsumer>())
        install(
            BatchEventConsumerModule.create<
                BatchReplicatedExposedEntityEventConsumer<
                    DbTaxonomyAttribute,
                    TaxonomyAttributeEvent,
                    TAXONOMY_ATTRIBUTE,
                    >,
                >(
                productArea = ProductArea.LAYOUT_SERVICE,
            ),
        )
        install(SingleEventConsumerModule.create<TaxonomyAttributeLocalizedDataEventConsumer>())
        install(
            BatchEventConsumerModule.create<
                BatchReplicatedExposedEntityEventConsumer<
                    DbTaxonomyAttributeValue,
                    TaxonomyAttributeValueEvent,
                    TAXONOMY_ATTRIBUTE_VALUE,
                    >,
                >(
                productArea = ProductArea.LAYOUT_SERVICE,
            ),
        )
        install(SingleEventConsumerModule.create<TaxonomyAttributeValueLocalizedDataEventConsumer>())
        install(BatchEventConsumerModule.create<ProductTaxonomyAttributeValueEventConsumer>())
        install(BatchEventConsumerModule.create<ProductMetafieldEventConsumer>())
        install(SingleEventConsumerModule.create<TaxonomyTypeAttributeRelevanceEventConsumer>())
        install(BatchEventConsumerModule.create<TaxonomyAttributeFilterableCategoryEventConsumer>())
    }

    private fun configureProductConsumers() {
        install(BatchEventConsumerModule.create<ProductEventConsumer>(batchSize = 100))
        install(SingleEventConsumerModule.create<AdminDelistedProductEventConsumer>())
        install(BatchEventConsumerModule.create<ListingQualityRecommendationEventConsumer>())
        install(BatchEventConsumerModule.create<ListingQualityHeroImageSuggestionEventConsumer>())
        install(BatchEventConsumerModule.create<ListingQualityBrandFeatureExclusionEventConsumer>())
        install(SingleEventConsumerModule.create<ProductLocalizedDataEventConsumer>())
        install(BatchEventConsumerModule.create<ProductTranslationCompletedEventConsumer>())
        install(BatchEventConsumerModule.create<AvailableInventoryChangeEventConsumer>())
        install(BatchEventConsumerModule.create<ProductOptionEventConsumer>())
        install(BatchEventConsumerModule.create<ProductVideoEventConsumer>())
        install(productCustomizationConsumerModule())
        install(BatchEventConsumerModule.create<ProductGeoRestrictionEventConsumer>())
        install(SingleEventConsumerModule.create<ProductCertificationEventConsumer>())
        install(BatchEventConsumerModule.create<ProductCollectionEventConsumer>())
        install(SingleEventConsumerModule.create<ProductCollectionLocalizedDataEventConsumer>())
        install(BatchEventConsumerModule.create<ProductPrepackSettingsEventConsumer>())
        install(BatchEventConsumerModule.create<ProductLeadTimeEventConsumer>())
        install(BatchEventConsumerModule.create<ProductBasedCollectionEventConsumer>())
        install(SingleEventConsumerModule.create<ProductBasedCollectionLocalizedDataEventConsumer>())
        install(BatchEventConsumerModule.create<ProductVariationMapEventConsumer>(batchSize = 100))
        install(BatchEventConsumerModule.create<ProductOrderabilityCountsEventConsumer>())
        install(BatchEventConsumerModule.create<ProductOptionMatchEventConsumer>(batchSize = 100))
    }

    private fun configureBrandConsumers() {
        install(BatchEventConsumerModule.create<BrandPromoCollectionEventConsumer>())
        install(BatchEventConsumerModule.create<BrandPromoCollectionRetailerTargetEventConsumer>())
        install(BatchEventConsumerModule.create<BrandEventConsumer>(batchSize = 3000))
        install(SingleEventConsumerModule.create<BrandLocalizedDataEventConsumer>())
        install(BatchEventConsumerModule.create<BrandWalkthroughEventsConsumer>())
        install(BatchEventConsumerModule.create<BrandRelationshipEventConsumer>())
        install(BatchEventConsumerModule.create<BrandReviewEventConsumer>())
        install(BatchEventConsumerModule.create<BrandReviewRecommendationEventConsumer>())
        install(BatchEventConsumerModule.create<BrandSizeChartEventConsumer>())
        install(
            BatchEventConsumerModule.create<
                BatchReplicatedExposedEntityEventConsumer<
                    DbBrandReviewRecommendationRequest,
                    BrandReviewRecommendationRequestEvent,
                    BRAND_REVIEW_RECOMMENDATION_REQUEST,
                    >,
                >(
                productArea = ProductArea.LAYOUT_SERVICE,
            ),
        )
        install(
            BatchEventConsumerModule.create<
                BatchReplicatedExposedEntityEventConsumer<
                    DbBrandShippingOrigin,
                    BrandShippingOriginEvent,
                    BRAND_SHIPPING_ORIGIN,
                    >,
                >(
                productArea = ProductArea.LAYOUT_SERVICE,
            ),
        )
        install(BatchEventConsumerModule.create<BrandReviewSummaryEventConsumer>())
        install(BatchEventConsumerModule.create<BrandCustomerEventConsumer>())
        install(BatchEventConsumerModule.create<BrandFirstYearValueClassificationEventConsumer>())
        install(BatchEventConsumerModule.create<BrandAudienceEventConsumer>())
        install(BatchEventConsumerModule.create<BrandStyleEventConsumer>())
        install(
            BatchEventConsumerModule.create<
                BatchReplicatedExposedEntityEventConsumer<
                    DbBrandAccount,
                    BrandAccountEvent,
                    TokenType.BRAND_ACCOUNT,
                    >,
                >(
                productArea = ProductArea.LAYOUT_SERVICE,
            ),
        )
        install(BatchEventConsumerModule.create<BrandRestrictionProductExemptionEventConsumer>())
        install(BatchEventConsumerModule.create<BrandSubdomainEventConsumer>())
        install(BatchEventConsumerModule.create<BrandProductCountEventConsumer>())
        install(BatchEventConsumerModule.create<BrandExclusivityMinimumEventConsumer>())
        install(BatchEventConsumerModule.create<BrandMinimumPreferencesEventConsumer>())
    }

    private fun configureRetailerConsumers() {
        install(BatchEventConsumerModule.create<LayoutOnlineGstClassificationProjectionConsumer>())
        install(SingleEventConsumerModule.create<RetailerMilestoneEventConsumer>())
        install(BatchEventConsumerModule.create<BackInStockSubscriptionEventConsumer>())
        install(
            SingleEventConsumerModule.create<RetailerBoardEventConsumer>(
                multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_PRIMARY_REGION,
            ),
        )
        install(
            SingleEventConsumerModule.create<RetailerSavedItemEventConsumer>(
                multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_PRIMARY_REGION,
            ),
        )
        install(
            SingleEventConsumerModule.create<MarketListRetailerBrandEventConsumer>(
                multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_PRIMARY_REGION,
                productArea = ProductArea.LAYOUT_SERVICE,
            ),
        )
        install(BatchEventConsumerModule.create<RetailerEventConsumer>())
        configureShipToAddressChainConsumers()
        install(
            BatchEventConsumerModule.create<
                BatchReplicatedExposedEntityEventConsumer<
                    DbOffer,
                    OfferEvent,
                    OFFER,
                    >,
                >(
                productArea = ProductArea.LAYOUT_SERVICE,
            ),
        )
        install(BatchEventConsumerModule.create<ShopPreferencesEventConsumer>())
        install(
            BatchEventConsumerModule.create<LayoutRetailerPurchasedProductEventConsumer>(
                multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_PRIMARY_REGION,
            ),
        )
        install(
            BatchEventConsumerModule.create<
                BatchReplicatedExposedEntityEventConsumer<
                    DbRetailerAudience,
                    RetailerAudienceEvent,
                    TokenType.RETAILER,
                    >,
                >(
                productArea = ProductArea.LAYOUT_SERVICE,
            ),
        )
        install(BatchEventConsumerModule.create<RetailerBrandYearlyStatsConsumer>())
        install(BatchEventConsumerModule.create<RetailerBrandFollowEventConsumer>())
        install(BatchEventConsumerModule.create<RetailerBrandInsightPreferenceEventConsumer>())
        install(BatchEventConsumerModule.create<RetailerInsightViewEventConsumer>())
        install(BatchEventConsumerModule.create<StyleQuizEventConsumer>())
        install(
            BatchEventConsumerModule.create<RetailerBrandVisitEventConsumer>(
                multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_PRIMARY_REGION,
            ),
        )
        install(BatchEventConsumerModule.create<RetailerBrandVolumeBasedDiscountStatusConsumer>())
        install(
            BatchEventConsumerModule.create<
                BatchReplicatedExposedEntityEventConsumer<
                    DbRetailerBrandInsight,
                    RetailerBrandInsightEvent,
                    RETAILER_BRAND_INSIGHT,
                    >,
                >(
                productArea = ProductArea.LAYOUT_SERVICE,
            ),
        )
        install(SingleEventConsumerModule.create<RetailerGooglePlaceEventConsumer>())
        install(SingleEventConsumerModule.create<RetailerGoogleSearchKnowledgeGraphMetadataEventConsumer>())
        install(BatchEventConsumerModule.create<RetailerPosLinkEventConsumer>())
        install(BatchEventConsumerModule.create<RetailerPosProductOptionInventoryEventConsumer>(batchSize = 100))
        install(BatchEventConsumerModule.create<PosLinkInventorySyncEventConsumer>())
        install(SingleEventConsumerModule.create<RetailerProductVisitEventConsumer>())
        install(
            SingleEventConsumerModule.create<
                ExposedReplicatedEntityEventConsumer<
                    DbRetailerPersonalizationSignal,
                    RetailerPersonalizationSignalsEvent,
                    >,
                >(
                productArea = ProductArea.RETAILER_PROFILE_INFO,
            ),
        )
        install(
            BatchEventConsumerModule.create<
                BatchReplicatedExposedEntityEventConsumer<
                    DbRetailerVendorUploadMatch,
                    RetailerVendorUploadMatchEvent,
                    TokenType.RETAILER_VENDOR_UPLOAD_MATCH,
                    >,
                >(
                productArea = ProductArea.RETAILER_BRAND_CONSOLIDATION,
            ),
        )
    }

    private fun configureShipToAddressChainConsumers() {
        install(
            BatchEventConsumerModule.create<
                BatchReplicatedExposedEntityEventConsumer<
                    DbAddress,
                    AddressEvent,
                    ADDRESS,
                    >,
                >(
                productArea = ProductArea.SHIPPING,
            ),
        )
        install(
            BatchEventConsumerModule.create<
                BatchReplicatedExposedEntityEventConsumer<
                    DbRetailerStore,
                    RetailerStoreEvent,
                    RETAILER_STORE,
                    >,
                >(
                productArea = ProductArea.SHIPPING,
            ),
        )
        install(BatchEventConsumerModule.create<RetailerStoreDefaultsEventConsumer>())
    }

    private fun configureOrderConsumers() {
        install(
            SingleEventConsumerModule.create<OrderMinimumOverrideEventConsumer>(
                multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_PRIMARY_REGION,
            ),
        )
        install(BatchEventConsumerModule.create<BrandOrderEventConsumer>())
        install(BatchEventConsumerModule.create<PaymentEventConsumer>())
        install(SingleEventConsumerModule.create<NextOrderReturnEligibilityEventConsumer>())
        install(BatchEventConsumerModule.create<OrderSnapshotEventConsumer>())
        install(BatchEventConsumerModule.create<OrderItemEventConsumer>())
        install(BatchEventConsumerModule.create<CartItemEventConsumer>())
        install(
            BatchEventConsumerModule.create<
                BatchReplicatedExposedEntityEventConsumer<
                    DbSampleRequest,
                    SampleRequestEvent,
                    SAMPLE_REQUEST,
                    >,
                >(
                productArea = ProductArea.LAYOUT_SERVICE,
            ),
        )
        install(BatchEventConsumerModule.create<SampleRequestProductEventConsumer>())
        install(
            BatchEventConsumerModule.create<
                BatchReplicatedExposedEntityEventConsumer<
                    DbFlashSale,
                    FlashSaleEvent,
                    FLASH_SALE,
                    >,
                >(
                productArea = ProductArea.LAYOUT_SERVICE,
            ),
        )
        install(
            BatchEventConsumerModule.create<
                BatchReplicatedExposedEntityEventConsumer<
                    DbFlashSaleItem,
                    FlashSaleItemEvent,
                    FLASH_SALE_ITEM,
                    >,
                >(),
        )
    }

    private fun configureSeoConsumers() {
        install(BatchEventConsumerModule.create<SeoCategoryOverrideEventConsumer>())
        install(BatchEventConsumerModule.create<SeoCategoryOverrideLocalizedDataEventConsumer>())
        install(BatchEventConsumerModule.create<SeoSuppliersCategoryOverrideEventConsumer>())
        install(BatchEventConsumerModule.create<SeoSuppliersCategoryOverrideLocalizedDataEventConsumer>())
    }

    private fun configurePlatformConsumers() {
        install(BatchEventConsumerModule.create<UserMilestoneEventConsumer>())
        install(SingleEventConsumerModule.create<CurrencyConversionRateEventConsumer>(batchSize = 5000))
        install(SingleEventConsumerModule.create<GlobalHolidayEventConsumer>())
        install(BatchEventConsumerModule.create<ElevateSignupDiscountEventConsumer>())
        install(BatchEventConsumerModule.create<BrandShippingZoneEventConsumer>())
        install(BatchEventConsumerModule.create<ShippingRegionEventConsumer>())
        install(BatchEventConsumerModule.create<BrandShippingPreferenceEventConsumer>())
        install(
            BatchEventConsumerModule.create<
                BatchReplicatedExposedEntityEventConsumer<
                    DbExclusivityAgreement,
                    ExclusivityAgreementEvent,
                    EXCLUSIVITY_AGREEMENT,
                    >,
                >(
                productArea = ProductArea.LAYOUT_SERVICE,
            ),
        )
        install(
            BatchEventConsumerModule.create<
                BatchReplicatedExposedEntityEventConsumer<
                    DbExclusivityAgreementRequest,
                    ExclusivityAgreementRequestEvent,
                    EXCLUSIVITY_AGREEMENT_REQUEST,
                    >,
                >(
                productArea = ProductArea.LAYOUT_SERVICE,
            ),
        )
        install(
            BatchEventConsumerModule.create<
                BatchReplicatedExposedEntityEventConsumer<
                    DbBrandSpecificCredit,
                    BrandSpecificCreditEvent,
                    BRAND_SPECIFIC_CREDIT,
                    >,
                >(
                productArea = ProductArea.LAYOUT_SERVICE,
            ),
        )
        install(BatchEventConsumerModule.create<ProtectedZipCodeEventConsumer>())
        install(SingleEventConsumerModule.create<ExclusivityZoneInformationEventConsumer>())
        install(BatchEventConsumerModule.create<RetailerExclusivityZoneEventConsumer>())
        install(
            BatchEventConsumerModule.create<
                BatchReplicatedExposedEntityEventConsumer<
                    DbGoogleStoreType,
                    GoogleStoreTypeEvent,
                    GOOGLE_STORE_TYPE,
                    >,
                >(
                productArea = ProductArea.RETAILER_STYLE_QUIZ,
            ),
        )
        install(SingleEventConsumerModule.create<GoogleStoreTypeLocalizedDataEventConsumer>())
        install(BatchEventConsumerModule.create<AccountUserEventConsumer>())
        install(BatchEventConsumerModule.create<UserEventConsumer>())
        install(
            BatchEventConsumerModule.create<
                BatchReplicatedExposedEntityEventConsumer<
                    DbGrowWithFaireEnrolment,
                    GrowWithFaireEnrolmentEvent,
                    TokenType.GROW_WITH_FAIRE_ENROLMENT,
                    >,
                >(
                productArea = ProductArea.GROW_WITH_FAIRE,
            ),
        )
    }

    private fun productCustomizationConsumerModule(): BatchEventConsumerModule<
        BatchReplicatedExposedEntityEventConsumer<
            DbProductCustomization,
            ProductCustomizationEvent,
            PRODUCT_CUSTOMIZATION,
            >,
        > =
        BatchEventConsumerModule.create<
            BatchReplicatedExposedEntityEventConsumer<
                DbProductCustomization,
                ProductCustomizationEvent,
                PRODUCT_CUSTOMIZATION,
                >,
            >(
            productArea = ProductArea.LAYOUT_SERVICE,
            batchSize = 100,
        )
}
