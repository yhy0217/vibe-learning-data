package com.faire.carts.replication

import com.faire.address.AddressEvent
import com.faire.brands.BrandEvent
import com.faire.brands.CartsBrandFirstYearValueClassificationEventConsumer
import com.faire.brands.invoices.BrandInvoiceEvent
import com.faire.carts.CartsProductCertificationEventConsumer
import com.faire.carts.persistence.DbAddress
import com.faire.carts.persistence.DbBrand
import com.faire.carts.persistence.DbBrandAccount
import com.faire.carts.persistence.DbBrandInvoice
import com.faire.carts.persistence.DbBrandShippingPackage
import com.faire.carts.persistence.DbBrandSpecificCredit
import com.faire.carts.persistence.DbOrder
import com.faire.carts.persistence.DbProductBasedCollection
import com.faire.carts.persistence.DbPromoCode
import com.faire.carts.persistence.DbRetailerAccount
import com.faire.carts.persistence.DbRetailerBalance
import com.faire.carts.persistence.DbRetailerStore
import com.faire.carts.persistence.DbTaxonomyType
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ACCOUNT
import com.faire.common.TokenType.BRAND_SHIPPING_PACKAGE
import com.faire.common.TokenType.BRAND_SPECIFIC_CREDIT
import com.faire.common.TokenType.ORDER
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.TokenType.PROMO_CODE
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_ACCOUNT
import com.faire.common.TokenType.RETAILER_STORE
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.event.ExposedReplicatedEntityEventConsumer
import com.faire.core.event.SingleEventConsumerModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.leads.BrandAccountEvent
import com.faire.orders.RefreshOrderedBrandsJobHandler.Companion.RefreshOrderedBrandsJob
import com.faire.orders.RefreshOrderedBrandsJobHandler.RetailerLastOrderedDataLoader
import com.faire.orders.RetailerBalanceEvent
import com.faire.orders.events.BrandSpecificCreditEvent
import com.faire.orders.events.OrderSnapshotEvent
import com.faire.orders.events.PromoCodeEvent
import com.faire.product_based_collections.ProductBasedCollectionEvent
import com.faire.retailers.RetailerAccountEvent
import com.faire.retailers.RetailerStoreEvent
import com.faire.shipments.BrandShippingPackageEvent
import com.faire.taxonomy.TaxonomyTypeEvent
import com.google.inject.Provides
import jakarta.inject.Named
import jakarta.inject.Singleton

private const val DEFAULT_BRAND_CART_TOKENS_PER_PAGE = 1_000
private const val DEFAULT_BRAND_CART_TOKENS_PER_CHILD_JOB = 250

internal object CartsReplicationModule : KAbstractModule() {
    override fun configure() {
        install(BatchEventConsumerModule.create<AccountUserEventConsumer>())
        install(BatchEventConsumerModule.create<AvailableInventoryChangeEventConsumer>())
        install(BatchEventConsumerModule.create<BlacklistEventConsumer>())
        install(BatchEventConsumerModule.create<BrandOrderEventConsumer>())
        install(BatchEventConsumerModule.create<BrandPromoCollectionEventConsumer>())
        install(BatchEventConsumerModule.create<BrandPromoCollectionRetailerTargetEventConsumer>())
        install(BatchEventConsumerModule.create<BrandRelationshipEventConsumer>())
        install(BatchEventConsumerModule.create<BrandRestrictedProductExemptionEventConsumer>())
        install(BatchEventConsumerModule.create<BrandShippingPreferenceEventConsumer>())
        install(BatchEventConsumerModule.create<BrandMinimumPreferencesEventConsumer>())
        install(BatchEventConsumerModule.create<BrandShippingZoneEventConsumer>())
        install(BatchEventConsumerModule.create<BrandWalkthroughEventConsumer>())
        install(BatchEventConsumerModule.create<CategoryTreeNodeBrandEventConsumer>())
        install(BatchEventConsumerModule.create<CategoryTreeNodeProductEventConsumer>())
        install(BatchEventConsumerModule.create<ElevateSignupDiscountEventConsumer>())
        install(BatchEventConsumerModule.create<ExclusivityAgreementEventConsumer>())
        install(BatchEventConsumerModule.create<ProtectedZipCodeEventConsumer>())
        install(BatchEventConsumerModule.create<OfferEventConsumer>())
        install(BatchEventConsumerModule.create<ShopPreferencesEventConsumer>())
        install(
            BatchEventConsumerModule.create<BatchReplicatedExposedEntityEventConsumer<DbBrand, BrandEvent, BRAND>>(
                productArea = ProductArea.BRAND_ONBOARDING,
            ),
        )
        install(
            BatchEventConsumerModule
                .create<BatchReplicatedExposedEntityEventConsumer<DbBrandAccount, BrandAccountEvent, BRAND_ACCOUNT>>(
                    productArea = ProductArea.BRAND_ONBOARDING,
                ),
        )
        install(BatchEventConsumerModule.create<BrandCustomerEventConsumer>())
        install(BatchEventConsumerModule.create<ListingQualityHeroImageSuggestionEventConsumer>())
        install(BatchEventConsumerModule.create<ListingQualityRecommendationEventConsumer>())
        install(
            SingleEventConsumerModule.create<ExposedReplicatedEntityEventConsumer<DbBrandInvoice, BrandInvoiceEvent>>(
                productArea = ProductArea.BRAND_INVOICES,
            ),
        )
        install(BatchEventConsumerModule.create<CartsBrandFirstYearValueClassificationEventConsumer>())
        install(
            BatchEventConsumerModule.create<
                BatchReplicatedExposedEntityEventConsumer<
                    DbOrder,
                    OrderSnapshotEvent,
                    ORDER,
                    >,
                >(
                productArea = ProductArea.ORDERS,
            ),
        )
        install(
            BatchEventConsumerModule
                .create<BatchReplicatedExposedEntityEventConsumer<DbRetailerBalance, RetailerBalanceEvent, RETAILER>>(
                    productArea = ProductArea.ORDERS,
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
                productArea = ProductArea.ORDERS,
            ),
        )
        install(
            BatchEventConsumerModule.create<
                BatchReplicatedExposedEntityEventConsumer<
                    DbRetailerAccount,
                    RetailerAccountEvent,
                    RETAILER_ACCOUNT,
                    >,
                >(
                productArea = ProductArea.UPMARKET_PLUS,
            ),
        )
        install(BatchEventConsumerModule.create<UserEventConsumer>())
        install(
            BatchEventConsumerModule.create<
                BatchReplicatedExposedEntityEventConsumer<DbTaxonomyType, TaxonomyTypeEvent, TAXONOMY_TYPE>,
                >(
                productArea = ProductArea.TAXONOMY,
            ),
        )
        install(
            BatchEventConsumerModule
                .create<BatchReplicatedExposedEntityEventConsumer<DbRetailerStore, RetailerStoreEvent, RETAILER_STORE>>(
                    productArea = ProductArea.SHIPPING,
                ),
        )
        install(
            BatchEventConsumerModule
                .create<BatchReplicatedExposedEntityEventConsumer<DbAddress, AddressEvent, TokenType.ADDRESS>>(
                    productArea = ProductArea.SHIPPING,
                ),
        )
        install(
            BatchEventConsumerModule
                .create<
                    BatchReplicatedExposedEntityEventConsumer<
                        DbBrandShippingPackage,
                        BrandShippingPackageEvent,
                        BRAND_SHIPPING_PACKAGE,
                        >,
                    >(productArea = ProductArea.SHIPPING),
        )
        install(BatchEventConsumerModule.create<MembershipEventConsumer>())
        install(SingleEventConsumerModule.create<OrderPromoCodeEventConsumer>())
        install(SingleEventConsumerModule.create<GlobalHolidayEventConsumer>())
        install(BatchEventConsumerModule.create<ProductEventConsumer>())
        install(BatchEventConsumerModule.create<ProductGeoRestrictionEventConsumer>())
        install(BatchEventConsumerModule.create<ProductLeadTimeEventConsumer>())
        install(
            BatchEventConsumerModule.create<
                BatchReplicatedExposedEntityEventConsumer<
                    DbProductBasedCollection,
                    ProductBasedCollectionEvent,
                    PRODUCT_BASED_COLLECTION,
                    >,
                >(
                productArea = ProductArea.PREPACKS,
            ),
        )
        install(BatchEventConsumerModule.create<ProductCollectionEventConsumer>())
        install(BatchEventConsumerModule.create<ProductPrepackSettingsEventConsumer>())
        install(BatchEventConsumerModule.create<ProductLocalizedDataEventConsumer>())
        install(BatchEventConsumerModule.create<ProductTranslationCompletedEventConsumer>())
        install(BatchEventConsumerModule.create<CartsVariationTranslationCompletedEventConsumer>())
        install(BatchEventConsumerModule.create<ProductOptionEventConsumer>())
        install(BatchEventConsumerModule.create<ProductOptionPurchasabilityTrackingEventConsumer>())
        install(
            BatchEventConsumerModule
                .create<BatchReplicatedExposedEntityEventConsumer<DbPromoCode, PromoCodeEvent, PROMO_CODE>>(
                    productArea = ProductArea.PROMO_CODES,
                ),
        )
        install(BatchEventConsumerModule.create<PromotionalDiscountMatchingCapEventConsumer>())
        install(BatchEventConsumerModule.create<RetailerEventConsumer>(batchSize = RetailerEventConsumer.MAX_BATCH_SIZE))
        install(BatchEventConsumerModule.create<RetailerKnowledgeGraphBrandsEventConsumer>())
        install(BatchEventConsumerModule.create<ShippingRegionEventConsumer>())
        install(SingleEventConsumerModule.create<RetailerBrandVolumeBasedDiscountStatusConsumer>())
        install(SingleEventConsumerModule.create<RetailerBrandYearlyStatsConsumer>())
        install(SingleEventConsumerModule.create<RetailerOrderTimestampEventConsumer>())
        install(BatchEventConsumerModule.create<RetailerStoreDefaultsEventConsumer>())
        install(SingleEventConsumerModule.create<CartsProductCertificationEventConsumer>())
        install(SingleEventConsumerModule.create<BackInStockSubscriptionEventConsumer>())

        bind<RetailerLastOrderedDataLoader>().to<CartsRetailerLastOrderedDataLoader>()

        install(
            AmazonSqsQueueConfig
                .builder<BatchUpsertDbRetailerFlattenedJob>()
                .queueName("batch-upsert-db-retailer-flattened")
                .handlerClass<BatchUpsertDbRetailerFlattenedJobHandler>()
                .defaultConsumerCount(4)
                .jobsPendingPublishPreprocessor<BatchUpsertDbRetailerFlattenedJobHandler.RebalancingPreprocessor>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<MaybeCreateImageJob>()
                .queueName("maybe-create-images")
                .handlerClass<MaybeCreateImageJobHandler>()
                .defaultConsumerCount(4)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<UpdateImageDetailsJob>()
                .queueName("carts-update-image-details")
                .handlerClass<UpdateImageDetailsJobHandler>()
                .defaultConsumerCount(4)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<UpdateHasAvailableProductJob>()
                .queueName("update-has-available-product")
                .handlerClass<UpdateHasAvailableProductJobHandler>()
                .defaultConsumerCount(4)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<RefreshOrderedBrandsJob>()
                .queueName("refresh-carts-ordered-brands")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<RefreshCartsOrderedBrandsJobHandler>()
                .defaultConsumerCount(4)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<PublishEntityChangedEventsJob>()
                .queueName("publish-entity-changed-events")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<PublishEntityChangedEventsJobHandler>()
                .defaultConsumerCount(4)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<SyncBrandCartFbfBenefitsForBrandJob>()
                .queueName("sync-fbf-benefits-for-brands")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<SyncBrandCartFbfBenefitsForBrandJobHandler>()
                .defaultConsumerCount(4)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<SyncBrandCartFbfBenefitsForBrandCartsJob>()
                .queueName("update-fbf-benefits-for-brand-carts")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<SyncBrandCartFbfBenefitsForBrandCartsJobHandler>()
                .defaultConsumerCount(4)
                .buildModule(),
        )
    }

    @Provides
    @Singleton
    @Named("sync-fbf-benefits-brand-cart-tokens-per-page")
    internal fun provideBrandCartTokensPerPage(): Int = DEFAULT_BRAND_CART_TOKENS_PER_PAGE

    @Provides
    @Singleton
    @Named("sync-fbf-benefits-brand-cart-tokens-per-child-job")
    internal fun provideBrandCartTokensPerChildJob(): Int = DEFAULT_BRAND_CART_TOKENS_PER_CHILD_JOB
}
