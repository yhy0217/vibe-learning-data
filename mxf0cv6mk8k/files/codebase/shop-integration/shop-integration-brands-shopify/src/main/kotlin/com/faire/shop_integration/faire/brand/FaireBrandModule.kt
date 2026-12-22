package com.faire.shop_integration.faire.brand

import com.faire.common.DateTimes
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.PublishableEntityModule
import com.faire.core.event.SingleEventConsumerModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.HibernateModule
import com.faire.shop_integration.faire.brand.catalog.BrandCatalogImportJob
import com.faire.shop_integration.faire.brand.catalog.BrandCatalogImportJobHandler
import com.faire.shop_integration.faire.brand.catalog.ExpireBrandCatalogImportJob
import com.faire.shop_integration.faire.brand.catalog.ExpireBrandCatalogImportJobHandler
import com.faire.shop_integration.faire.brand.catalog.ExpireBrandCatalogImportTask
import com.faire.shop_integration.faire.brand.catalog.sync.BrandProductAutoCreationSyncEventListener
import com.faire.shop_integration.faire.brand.catalog.sync.CreateFaireBrandProductJob
import com.faire.shop_integration.faire.brand.catalog.sync.CreateFaireBrandProductJobHandler
import com.faire.shop_integration.faire.brand.order_match.BrandShopifyOrderPullCompletedListener
import com.faire.shop_integration.faire.brand.order_match.ConvertMatchedBrandOrdersJob
import com.faire.shop_integration.faire.brand.order_match.ConvertMatchedBrandOrdersJobHandler
import com.faire.shop_integration.faire.brand.order_match.ShopifyDbPosDraftOrderMatchChecker
import com.faire.shop_integration.faire.brand.order_match.ShopifyDbPosOrderMatchChecker
import com.faire.shop_integration.faire.brand.product_match.BrandShopifyPosProductPersistedListener
import com.faire.shop_integration.faire.brand.product_match.FaireProductLifecycleStateChangedJob
import com.faire.shop_integration.faire.brand.product_match.FaireProductLifecycleStateChangedJobHandler
import com.faire.shop_integration.faire.brand.product_match.PushFaireBrandInventoryForPosOptionsByProductJob
import com.faire.shop_integration.faire.brand.product_match.PushFaireBrandInventoryForPosOptionsByProductJobHandler
import com.faire.shop_integration.faire.brand.product_match.PushFaireBrandInventoryForPosOptionsJob
import com.faire.shop_integration.faire.brand.product_match.PushFaireBrandInventoryForPosOptionsJobHandler
import com.faire.shop_integration.faire.brand.product_match.RunBrandProductMatchingJob
import com.faire.shop_integration.faire.brand.product_match.RunBrandProductMatchingJobHandler
import com.faire.shop_integration.faire.brand.product_match.TriggerBrandProductMatchingJob
import com.faire.shop_integration.faire.brand.product_match.TriggerBrandProductMatchingJobHandler
import com.faire.shop_integration.faire.brand.product_match.UnlistFaireProductOptionsJob
import com.faire.shop_integration.faire.brand.product_match.UnlistFaireProductOptionsJobHandler
import com.faire.shop_integration.faire.brand.sync.brandorder.CancelSingleFaireBrandOrderJob
import com.faire.shop_integration.faire.brand.sync.brandorder.CancelSingleFaireBrandOrderJobHandler
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandFulfillmentPusherJob
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandFulfillmentPusherJobHandler
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandOrderCancellerConfig
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandOrderCancellerJob
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandOrderCancellerJobHandler
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandOrderCancellerTask
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandOrderMatchChangedEventJob
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandOrderPullerConfig
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandOrderPullerJob
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandOrderPullerJobHandler
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandOrderPullerTask
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandOrderUpdateListener
import com.faire.shop_integration.faire.brand.sync.brandorder.PullSingleFaireBrandOrderJob
import com.faire.shop_integration.faire.brand.sync.brandorder.PullSingleFaireBrandOrderJobHandler
import com.faire.shop_integration.faire.brand.sync.brandorder.PushSingleFaireBrandOrderFulfillmentJob
import com.faire.shop_integration.faire.brand.sync.brandorder.PushSingleFaireBrandOrderFulfillmentJobHandler
import com.faire.shop_integration.faire.brand.sync.brandorder.RecalculateBrandFulfillmentSyncTagJob
import com.faire.shop_integration.faire.brand.sync.brandorder.RecalculateBrandFulfillmentSyncTagJobHandler
import com.faire.shop_integration.faire.brand.sync.brandorder.ReconcileBrandOrderShippingCostJob
import com.faire.shop_integration.faire.brand.sync.brandorder.ReconcileBrandOrderShippingCostJobHandler
import com.faire.shop_integration.faire.brand.sync.brandorder.ResyncBrandOrderFulfillmentTagJob
import com.faire.shop_integration.faire.brand.sync.brandorder.ResyncBrandOrderFulfillmentTagJobHandler
import com.faire.shop_integration.faire.brand.sync.brandorder.ResyncFaireBrandInventoryOnOrderCancellationJob
import com.faire.shop_integration.faire.brand.sync.brandorder.ResyncFaireBrandInventoryOnOrderCancellationJobHandler
import com.faire.shop_integration.faire.brand.sync.content_sync.BrandPosProductContentSyncModule
import com.faire.shop_integration.faire.brand.sync.content_sync.BrandProductContentSyncEventListener
import com.faire.shop_integration.faire.brand.sync.content_sync.BrandProductImageSyncEventListener
import com.faire.shop_integration.faire.brand.sync.content_sync.FaireProductContentChangedJob
import com.faire.shop_integration.faire.brand.sync.content_sync.FaireProductContentChangedJobHandler
import com.faire.shop_integration.faire.brand.sync.content_sync.FaireProductImagesChangedJob
import com.faire.shop_integration.faire.brand.sync.content_sync.FaireProductImagesChangedJobHandler
import com.faire.shop_integration.faire.brand.sync.content_sync.FaireProductPushAllContentJob
import com.faire.shop_integration.faire.brand.sync.content_sync.FaireProductPushAllContentJobHandler
import com.faire.shop_integration.faire.brand.sync.content_sync.FaireProductPushScopedContentJob
import com.faire.shop_integration.faire.brand.sync.content_sync.FaireProductPushScopedContentJobHandler
import com.faire.shop_integration.faire.brand.sync.content_sync.FaireProductScopedContentChangedJob
import com.faire.shop_integration.faire.brand.sync.content_sync.FaireProductScopedContentChangedJobHandler
import com.faire.shop_integration.faire.brand.sync.content_sync.FaireProductScopedImagesChangedJob
import com.faire.shop_integration.faire.brand.sync.content_sync.FaireProductScopedImagesChangedJobHandler
import com.faire.shop_integration.faire.brand.sync.inventory.FaireBrandInventoryPusherConfig
import com.faire.shop_integration.faire.brand.sync.inventory.FaireBrandInventoryPusherJob
import com.faire.shop_integration.faire.brand.sync.inventory.FaireBrandInventoryPusherJobHandler
import com.faire.shop_integration.faire.brand.sync.inventory.FaireBrandInventoryPusherTask
import com.faire.shop_integration.faire.brand.sync.out_of_stock_policy.BrandOutOfStockPolicyChangedPosSyncEventListener
import com.faire.shop_integration.faire.brand.sync.out_of_stock_policy.FaireProductOutOfStockPolicyChangedJob
import com.faire.shop_integration.faire.brand.sync.out_of_stock_policy.FaireProductOutOfStockPolicyChangedJobHandler
import com.faire.shop_integration.faire.brand.sync.out_of_stock_policy.FaireProductPushAllOutOfStockPoliciesJob
import com.faire.shop_integration.faire.brand.sync.out_of_stock_policy.FaireProductPushAllOutOfStockPoliciesJobHandler
import com.faire.shop_integration.faire.brand.sync.price.FaireBrandPricePusherJob
import com.faire.shop_integration.faire.brand.sync.price.FaireBrandPricePusherJobHandler
import com.faire.shop_integration.faire.brand.sync.price.FaireBrandPushAllPricesJob
import com.faire.shop_integration.faire.brand.sync.price.FaireBrandPushAllPricesJobHandler
import com.faire.shop_integration.faire.brand.sync.variant_import.BrandPosProductOptionImportModule
import com.faire.shop_integration.faire.brand.sync.variant_import.BrandPosProductOptionsImportSyncEventListener
import com.faire.shop_integration.faire.order.FaireOrderEventConsumer
import com.faire.shop_integration.faire.order.addFaireOrderEventListener
import com.faire.shop_integration.faire.shipments.BrandShippingZoneEventConsumer
import com.faire.shop_integration.link.brand.BrandActiveShopifyIntegrationCacheHibernateListener
import com.faire.shop_integration.link.brand.UnlinkBrandShopifySalesChannelJob
import com.faire.shop_integration.link.brand.UnlinkBrandShopifySalesChannelJobHandler
import com.faire.shop_integration.link.brand.preorder_sync.BrandPreorderClassificationSyncEventListener
import com.faire.shop_integration.link.brand.preorder_sync.DbPreorderSyncClassifiedProductOption
import com.faire.shop_integration.link.brand.preorder_sync.PushPreorderFieldsToFaireJob
import com.faire.shop_integration.link.brand.preorder_sync.PushPreorderFieldsToFaireJobHandler
import com.faire.shop_integration.link.brand.preorder_sync.RefreshBrandPreorderStatusesJob
import com.faire.shop_integration.link.brand.preorder_sync.RefreshBrandPreorderStatusesJobHandler
import com.faire.shop_integration.link.brand.preorder_sync.RefreshPosProductPreorderStatusJob
import com.faire.shop_integration.link.brand.preorder_sync.RefreshPosProductPreorderStatusJobHandler
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.CancelSingleBrandOrderOnShopifyJob
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.CancelSingleBrandOrderOnShopifyJobHandler
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.PushSingleShopifyBrandOrderFulfillmentJob
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.PushSingleShopifyBrandOrderFulfillmentJobHandler
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.PushSingleShopifyBrandOrderJob
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.PushSingleShopifyBrandOrderJobHandler
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.ShopifyBrandOrderPusherConfig
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.ShopifyBrandOrderPusherJob
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.ShopifyBrandOrderPusherJobHandler
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.ShopifyBrandOrderPusherTask
import com.faire.shop_integration.match.RunAutomaticSkuMatcherJob
import com.faire.shop_integration.match.RunAutomaticSkuMatcherJobHandler
import com.faire.shop_integration.shopify_sales_channel.ShopifyProductResourceFeedbackFaireBrandProductHibernateListener
import com.faire.shop_integration.shopify_sales_channel.ShopifyProductResourceFeedbackMatchHibernateListener
import com.faire.shop_integration.shopify_sales_channel.ShopifySalesChannelPosSyncEventListener
import com.faire.shop_integration.syncpos.common.PosCredentialsRefreshedListener
import com.faire.shop_integration.syncpos.common.persistence.DbPosDraftOrder
import com.faire.shop_integration.syncpos.common.persistence.DbPosOrder
import com.faire.shop_integration.syncpos.events.FaireBrandOrderMatchChangedEventJobHandler
import com.faire.shop_integration.syncpos.events.PosProductOptionPriceChangedEventJob
import com.faire.shop_integration.syncpos.events.PosProductOptionPriceChangedEventJobHandler
import com.faire.shop_integration.syncpos.events.PosProductOptionPriceChangedEventJobPreprocessor
import com.faire.shop_integration.syncpos.listener.PosLinkListener
import com.faire.shop_integration.syncpos.listener.PosSyncEventModule
import com.faire.shop_integration.syncpos.shopify.ShopifyBrandOrderTokenReader
import com.faire.shop_integration.syncpos.shopify.ShopifyPosProductPersistedListener
import com.faire.shop_integration.syncpos.shopify.brand.ShopifyBrandOrderMatchChecker
import com.faire.shop_integration.syncpos.shopify.brand.ShopifyBrandOrderMatchNoteService
import com.faire.shop_integration.syncpos.shopify.order.ShopifyOrderPullCompletedListener
import com.faire.syncjobs.context.TokenScopingContext
import com.faire.tasks.RecoveryMethod
import com.faire.tasks.TaskConfiguration
import com.faire.tasks.TaskExecutionStrategy
import com.google.inject.Provides
import com.google.inject.TypeLiteral
import jakarta.inject.Named
import jakarta.inject.Singleton
import org.hibernate.event.spi.EventType
import java.time.Duration

@Suppress("LongMethod")
internal class FaireBrandModule : KAbstractModule() {
    override fun configure() {
        install(BrandPosProductContentSyncModule)
        install(BrandPosProductOptionImportModule)

        bind(object : TypeLiteral<TokenScopingContext<BRAND>>() {}).to<BrandScoping>()
        bind(object : TypeLiteral<TokenScopingContext<RETAILER_POS_BRAND_LINK>>() {}).to<BrandLinkScoping>()

        bind(object : TypeLiteral<ShopifyBrandOrderMatchChecker<DbPosOrder>>() {}).to<ShopifyDbPosOrderMatchChecker>()
        bind(object : TypeLiteral<ShopifyBrandOrderMatchChecker<DbPosDraftOrder>>() {})
            .to<ShopifyDbPosDraftOrderMatchChecker>()
        bind<ShopifyBrandOrderTokenReader>().toInstance(ShopifyBrandOrderMatchNoteService)

        install(
            object : PosSyncEventModule() {
                override fun configureListeners() {
                    bindSynchronousEventListener().to<ShopifySalesChannelPosSyncEventListener>()
                    bindSynchronousEventListener().to<BrandAutomaticSKUMatchingPosSyncEventListener>()

                    bindAsynchronousEventListener().to<BrandPosSyncEventListener>()
                    bindAsynchronousEventListener().to<BrandProductStatusSyncEventListener>()
                    bindAsynchronousEventListener().to<BrandProductAutoCreationSyncEventListener>()
                    bindAsynchronousEventListener().to<BrandProductContentSyncEventListener>()
                    bindAsynchronousEventListener().to<BrandProductImageSyncEventListener>()
                    bindAsynchronousEventListener().to<BrandPosProductOptionsImportSyncEventListener>()
                    bindAsynchronousEventListener().to<BrandTrackInventoryChangedPosSyncEventListener>()
                    bindAsynchronousEventListener().to<BrandOutOfStockPolicyChangedPosSyncEventListener>()
                    bindAsynchronousEventListener().to<BrandPreorderClassificationSyncEventListener>()
                }
            },
        )
        multibind<PosLinkListener>().to<BrandPosLinkListener>()
        multibind<PosCredentialsRefreshedListener>().to<BrandLinkScoping>()
        multibind<ShopifyOrderPullCompletedListener>().to<BrandShopifyOrderPullCompletedListener>()
        multibind<ShopifyPosProductPersistedListener>().to<BrandShopifyPosProductPersistedListener>()

        install(BatchEventConsumerModule.create<BrandEventConsumer>())
        install(SingleEventConsumerModule.create<FaireOrderEventConsumer>())
        install(BatchEventConsumerModule.create<BrandBlacklistEventConsumer>())
        install(BatchEventConsumerModule.create<ProductEventConsumer>(batchSize = 100))
        install(BatchEventConsumerModule.create<BrandShippingZoneEventConsumer>())
        install(PublishableEntityModule<DbPreorderSyncClassifiedProductOption>())
        // The default batch size for BatchEventConsumers is 100,000, configured by
        // KAFKA_CLIENT_CONFIGURATION. Explicitly set the batch size to match the size used by
        // backend, so that if a single event fails and causes the whole batch to retry, the blast
        // radius stays small.
        install(BatchEventConsumerModule.create<ProductOptionEventConsumer>(batchSize = 50))
        install(BatchEventConsumerModule.create<FaireBrandProductOptionEventConsumer>(batchSize = 50))

        install(
            AmazonSqsQueueConfig
                .builder<PosProductOptionPriceChangedEventJob>()
                .queueName("pos-product-option-price-changed-job")
                .handlerClass<PosProductOptionPriceChangedEventJobHandler>()
                .jobsPendingPublishPreprocessor<PosProductOptionPriceChangedEventJobPreprocessor>()
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(45)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<UnlinkBrandShopifySalesChannelJob>()
                .queueName("unlink-brand-shopify-sales-channel")
                .handlerClass<UnlinkBrandShopifySalesChannelJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(1)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<FaireBrandOrderMatchChangedEventJob>()
                .queueName("faire-brand-order-match-changed-job")
                .handlerClass<FaireBrandOrderMatchChangedEventJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(5)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<BrandCatalogImportJob>()
                .queueName("brand-catalog-import-job")
                .handlerClass<BrandCatalogImportJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(30)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<PushFaireBrandInventoryForPosOptionsJob>()
                .queueName("push-faire-brand-inventory-for-pos-options-job")
                .handlerClass<PushFaireBrandInventoryForPosOptionsJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(15)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<UnlistFaireProductOptionsJob>()
                .queueName("unlist-faire-product-options-job")
                .handlerClass<UnlistFaireProductOptionsJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(15)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<PushFaireBrandInventoryForPosOptionsByProductJob>()
                .queueName("push-faire-brand-inv-pos-options-by-product-job")
                .handlerClass<PushFaireBrandInventoryForPosOptionsByProductJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(15)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<ConvertMatchedBrandOrdersJob>()
                .queueName("convert-matched-brand-orders-job")
                .handlerClass<ConvertMatchedBrandOrdersJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(15)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<FaireBrandOrderPullerJob>()
                .queueName("faire-brand-order-puller-job")
                .handlerClass<FaireBrandOrderPullerJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(30) // be careful about scaling the Faire side to avoid overwhelming backend
                .maxAttempts(3)
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig
                .builder<FaireBrandInventoryPusherJob>()
                .queueName("faire-brand-inventory-pusher-job")
                .handlerClass<FaireBrandInventoryPusherJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(30) // be careful about scaling the Faire side to avoid overwhelming backend
                .maxAttempts(3)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<FaireBrandPricePusherJob>()
                .queueName("faire-brand-price-pusher-job")
                .handlerClass<FaireBrandPricePusherJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(30) // be careful about scaling the Faire side to avoid overwhelming backend
                .maxAttempts(5)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<FaireBrandPushAllPricesJob>()
                .queueName("faire-brand-push-all-prices-job")
                .handlerClass<FaireBrandPushAllPricesJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(45)
                .maxAttempts(3)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<FaireBrandOrderCancellerJob>()
                .queueName("faire-brand-order-canceller-job")
                .handlerClass<FaireBrandOrderCancellerJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .maxAttempts(3)
                .defaultConsumerCount(5)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<CancelSingleFaireBrandOrderJob>()
                .queueName("cancel-single-faire-brand-order-job")
                .handlerClass<CancelSingleFaireBrandOrderJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .maxAttempts(3)
                .defaultConsumerCount(5)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<PushSingleFaireBrandOrderFulfillmentJob>()
                .queueName("push-single-faire-brand-order-fulfillment-job")
                .handlerClass<PushSingleFaireBrandOrderFulfillmentJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .maxAttempts(3)
                .defaultConsumerCount(5)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<FaireBrandFulfillmentPusherJob>()
                .queueName("faire-brand-fulfillment-pusher-job")
                .handlerClass<FaireBrandFulfillmentPusherJobHandler>()
                .jobPriority(JobPriority.LOW)
                .maxAttempts(3)
                .defaultConsumerCount(5)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<ShopifyBrandOrderPusherJob>()
                .queueName("shopify-brand-order-pusher-job")
                .handlerClass<ShopifyBrandOrderPusherJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .maxAttempts(3)
                .defaultConsumerCount(20)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<PushSingleShopifyBrandOrderJob>()
                .queueName("push-single-shopify-brand-order-job")
                .handlerClass<PushSingleShopifyBrandOrderJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(5)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<ExpireBrandCatalogImportJob>()
                .queueName("expire-brand-catalog-import-job")
                .handlerClass<ExpireBrandCatalogImportJobHandler>()
                .jobPriority(JobPriority.LOW)
                .defaultConsumerCount(5)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<RunAutomaticSkuMatcherJob>()
                .queueName("run-automatic-sku-matcher-job")
                .handlerClass<RunAutomaticSkuMatcherJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(15)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<PullSingleFaireBrandOrderJob>()
                .queueName("pull-single-faire-brand-order-job")
                .handlerClass<PullSingleFaireBrandOrderJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(5)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<ResyncFaireBrandInventoryOnOrderCancellationJob>()
                .queueName("resync-brand-inventory-on-order-cancellation-job")
                .handlerClass<ResyncFaireBrandInventoryOnOrderCancellationJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(5)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<PushSingleShopifyBrandOrderFulfillmentJob>()
                .queueName("push-single-shopify-brand-order-fulfillment-job")
                .handlerClass<PushSingleShopifyBrandOrderFulfillmentJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(5)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<CancelSingleBrandOrderOnShopifyJob>()
                .queueName("cancel-single-brand-order-on-shopify-job")
                .handlerClass<CancelSingleBrandOrderOnShopifyJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(5)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<ValidateShopifyProductsForBrandJob>()
                .queueName("validate-shopify-products-for-brand-job")
                .handlerClass<ValidateShopifyProductsForBrandJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(5)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<FaireProductLifecycleStateChangedJob>()
                .queueName("faire-product-lifecycle-state-changed-job")
                .handlerClass<FaireProductLifecycleStateChangedJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .maximumAgeOfOldestJob(Duration.ofMinutes(10))
                .defaultConsumerCount(20) // be careful about scaling the Faire side to avoid overwhelming backend
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<FaireProductContentChangedJob>()
                .queueName("faire-product-content-changed-job")
                .handlerClass<FaireProductContentChangedJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .maximumAgeOfOldestJob(Duration.ofMinutes(10))
                .defaultConsumerCount(8)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<FaireProductOutOfStockPolicyChangedJob>()
                .queueName("faire-product-out-of-stock-policy-changed-job")
                .handlerClass<FaireProductOutOfStockPolicyChangedJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .maximumAgeOfOldestJob(Duration.ofMinutes(10))
                .defaultConsumerCount(15)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<RefreshPosProductPreorderStatusJob>()
                .queueName("refresh-pos-product-preorder-status-job")
                .handlerClass<RefreshPosProductPreorderStatusJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .maximumAgeOfOldestJob(Duration.ofMinutes(10))
                .defaultConsumerCount(4)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<PushPreorderFieldsToFaireJob>()
                .queueName("push-preorder-fields-to-faire-job")
                .handlerClass<PushPreorderFieldsToFaireJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .maximumAgeOfOldestJob(Duration.ofMinutes(10))
                .defaultConsumerCount(4)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<RefreshBrandPreorderStatusesJob>()
                .queueName("refresh-brand-preorder-statuses-job")
                .handlerClass<RefreshBrandPreorderStatusesJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(2)
                .maxAttempts(3)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<FaireProductPushAllOutOfStockPoliciesJob>()
                .queueName("faire-product-push-all-out-of-stock-policies-job")
                .handlerClass<FaireProductPushAllOutOfStockPoliciesJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(2)
                .maxAttempts(3)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<FaireProductScopedContentChangedJob>()
                .queueName("faire-product-scoped-content-changed-job")
                .handlerClass<FaireProductScopedContentChangedJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .maximumAgeOfOldestJob(Duration.ofMinutes(10))
                .defaultConsumerCount(5)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<FaireProductPushAllContentJob>()
                .queueName("faire-product-push-all-content-job")
                .handlerClass<FaireProductPushAllContentJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(45)
                .maxAttempts(3)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<FaireProductPushScopedContentJob>()
                .queueName("faire-product-push-scoped-content-job")
                .handlerClass<FaireProductPushScopedContentJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(45)
                .maxAttempts(3)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<FaireProductImagesChangedJob>()
                .queueName("faire-product-images-changed-job")
                .handlerClass<FaireProductImagesChangedJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .maximumAgeOfOldestJob(Duration.ofMinutes(10))
                .defaultConsumerCount(5)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<FaireProductScopedImagesChangedJob>()
                .queueName("faire-product-scoped-images-changed-job")
                .handlerClass<FaireProductScopedImagesChangedJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .maximumAgeOfOldestJob(Duration.ofMinutes(10))
                .defaultConsumerCount(5)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<CreateFaireBrandProductJob>()
                .queueName("create-faire-brand-product-job")
                .handlerClass<CreateFaireBrandProductJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .maximumAgeOfOldestJob(Duration.ofMinutes(10))
                .defaultConsumerCount(5)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<ReconcileBrandOrderShippingCostJob>()
                .queueName("reconcile-brand-order-shipping-costs")
                .handlerClass<ReconcileBrandOrderShippingCostJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .maxAttempts(3)
                .defaultConsumerCount(3)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<RecalculateBrandFulfillmentSyncTagJob>()
                .queueName("recalculate-brand-fulfillment-sync-tag-job")
                .handlerClass<RecalculateBrandFulfillmentSyncTagJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .maxAttempts(3)
                .defaultConsumerCount(3)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<ResyncBrandOrderFulfillmentTagJob>()
                .queueName("resync-brand-order-fulfillment-tags")
                .handlerClass<ResyncBrandOrderFulfillmentTagJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .maxAttempts(10)
                .defaultConsumerCount(3)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<TriggerBrandProductMatchingJob>()
                .queueName("trigger-brand-product-matching-job")
                .handlerClass<TriggerBrandProductMatchingJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(3)
                .maxAttempts(5)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<RunBrandProductMatchingJob>()
                .queueName("run-brand-product-matching-job")
                .handlerClass<RunBrandProductMatchingJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(8)
                .maxAttempts(5)
                .buildModule(),
        )

        binder().addFaireOrderEventListener().to<FaireBrandOrderUpdateListener>()

        install(
            TaskConfiguration.builder<FaireBrandOrderPullerTask>()
                .at(TaskExecutionStrategy.WORKER_LEADER)
                .maxTimeSinceLastSuccessfulRun(Duration.ofMinutes(2))
                .recoveryMethod(RecoveryMethod.NEXT_SCHEDULED_RUN)
                .withDelay(FaireBrandOrderPullerConfig.taskRunDelay).buildModule(),
        )
        install(
            TaskConfiguration.builder<FaireBrandInventoryPusherTask>()
                .at(TaskExecutionStrategy.WORKER_LEADER)
                .maxTimeSinceLastSuccessfulRun(Duration.ofMinutes(2))
                .recoveryMethod(RecoveryMethod.NEXT_SCHEDULED_RUN)
                .withDelay(FaireBrandInventoryPusherConfig.taskRunDelay).buildModule(),
        )
        install(
            TaskConfiguration.builder<FaireBrandOrderCancellerTask>()
                .at(TaskExecutionStrategy.WORKER_LEADER)
                .maxTimeSinceLastSuccessfulRun(Duration.ofMinutes(2))
                .recoveryMethod(RecoveryMethod.NEXT_SCHEDULED_RUN)
                .withDelay(FaireBrandOrderCancellerConfig.taskRunDelay).buildModule(),
        )
        install(
            TaskConfiguration.builder<ShopifyBrandOrderPusherTask>()
                .at(TaskExecutionStrategy.WORKER_LEADER)
                .maxTimeSinceLastSuccessfulRun(Duration.ofMinutes(2))
                .recoveryMethod(RecoveryMethod.NEXT_SCHEDULED_RUN)
                .withDelay(ShopifyBrandOrderPusherConfig.taskRunDelay).buildModule(),
        )
        install(
            TaskConfiguration.builder<ExpireBrandCatalogImportTask>()
                .withCronSchedule("0 0 * * *", DateTimes.PACIFIC_TIMEZONE)
                .maxTimeSinceLastSuccessfulRun(Duration.ofDays(3))
                .recoveryMethod(RecoveryMethod.NEXT_SCHEDULED_RUN)
                .buildModule(),
        )

        install(object : HibernateModule() {
            override fun configureHibernate() {
                bindListener<BrandActiveShopifyIntegrationCacheHibernateListener>(EventType.POST_UPDATE, EventType.POST_INSERT)
                bindListener<BrandProductUpdatedEntityListener>(EventType.POST_UPDATE)
                bindListener<BrandShopCurrencyUpdatedEntityListener>(EventType.POST_UPDATE)
                bindListener<CaseSizeSyncFaireBrandProductHibernateListener>(EventType.POST_UPDATE)
                bindListener<ShopifyProductResourceFeedbackFaireBrandProductHibernateListener>(EventType.POST_UPDATE)
                bindListener<ShopifyProductResourceFeedbackMatchHibernateListener>(EventType.POST_INSERT, EventType.POST_UPDATE)
                bindListener<FaireBrandProductOptionSkuChangedEntityListener>(EventType.POST_INSERT, EventType.POST_UPDATE)
                bindListener<BrandPosOrderCancellationTagEntityListener>(EventType.POST_UPDATE)
                bindListener<BrandOrderFulfillmentSyncStatusEntityListener>(
                    EventType.POST_INSERT,
                    EventType.POST_UPDATE,
                )
                bindListener<FaireBrandShipmentFulfillmentTagEntityListener>(
                    EventType.POST_INSERT,
                    EventType.POST_UPDATE,
                )
                bindListener<BrandOrderFulfillmentTagResyncEntityListener>(EventType.POST_UPDATE)
            }
        })

        @Provides
        @Singleton
        @Named("faireBrandOrderPullerPageSize")
        fun faireBrandOrderPullerPageSize(): Long = 50L

        @Provides
        @Singleton
        @Named("brandInventoryPusherPageSize")
        fun brandInventoryPusherPageSize(): Int = FaireBrandInventoryPusherJobHandler.DEFAULT_PAGE_SIZE

        @Provides
        @Singleton
        @Named("inventoryUpdateBatchSize")
        fun inventoryUpdateBatchSize(): Int = 100

        @Provides
        @Singleton
        @Named("getBrandMatchedPosProductOptionsMaxRequestSize")
        fun getBrandMatchedPosProductOptionsMaxRequestSize(): Int = 500
    }
}
