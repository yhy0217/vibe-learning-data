package com.faire.shop_integration

import app.cash.backfila.client.s3.S3DatasourceBackfillModule
import com.faire.backfila.client.BackfillModule
import com.faire.core.firehose.FirehoseRecorderModule
import com.faire.core.jobqueue.DeduperJobPreprocessor
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import com.faire.proto.data.PosIntegrationSource
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.shop_integration.backfill.CreateImportRuleDefaultsS3Backfill
import com.faire.shop_integration.backfill.CrossMatchRemediationBackfill
import com.faire.shop_integration.backfill.CrossMatchRemediationS3Backfill
import com.faire.shop_integration.backfill.DefaultMinOrderQuantityBackfill
import com.faire.shop_integration.backfill.FaireBrandPushAllPricesS3Backfill
import com.faire.shop_integration.backfill.FaireBrandPushProductPricesS3Backfill
import com.faire.shop_integration.backfill.InventorySyncOptionsS3Backfill
import com.faire.shop_integration.backfill.LoadEntityResolutionRequestOptionsS3Backfill
import com.faire.shop_integration.backfill.LoadEntityResolutionRequestsS3Backfill
import com.faire.shop_integration.backfill.MarkGhostMatchesAsFaireDeletedBackfill
import com.faire.shop_integration.backfill.RepublishIncidentUnlistedProductsS3Backfill
import com.faire.shop_integration.backfill.RepublishStrandedAutoCreationBackfill
import com.faire.shop_integration.backfill.RerunShopifyVariantImportsS3Backfill
import com.faire.shop_integration.backfill.ResurrectOrphanedShopifyProductsBackfill
import com.faire.shop_integration.backfill.ResyncAllBrandContentBackfill
import com.faire.shop_integration.backfill.ResyncOutOfStockPolicyBackfill
import com.faire.shop_integration.backfill.ShopifyPosLinkTemplateSuffixBackfill
import com.faire.shop_integration.backfill.ShopifyPosProductTemplateSuffixBackfill
import com.faire.shop_integration.backfill.ShopifyProductVideoImportBackfill
import com.faire.shop_integration.backfill.ShopifySellingPlanGroupsBackfill
import com.faire.shop_integration.backfill.ShopifyShippingCostEnablementRetagBackfill
import com.faire.shop_integration.backfill.UnlinkShopifyVariantImportMetadataBackfill
import com.faire.shop_integration.backfill.UpsertImportRulesS3Backfill
import com.faire.shop_integration.faire.brand.BrandPushShopifyTestOrderAction
import com.faire.shop_integration.faire.brand.FaireBrandModule
import com.faire.shop_integration.faire.brand.GetBrandSummaryAction
import com.faire.shop_integration.faire.brand.admin.AdminGetBrandSummaryAction
import com.faire.shop_integration.faire.brand.admin.AdminListShopifyImpersonateStoresAction
import com.faire.shop_integration.faire.brand.admin.AdminShopifyImpersonateTokenAction
import com.faire.shop_integration.faire.brand.admin.BrandAdminModule
import com.faire.shop_integration.faire.brand.bestseller_nudge.ShopifyMissingDraftsModule
import com.faire.shop_integration.faire.brand.catalog.BrandCatalogImportModule
import com.faire.shop_integration.faire.brand.catalog.CancelBrandCatalogImportAction
import com.faire.shop_integration.faire.brand.catalog.CreateBrandCatalogImportAction
import com.faire.shop_integration.faire.brand.catalog.GetBrandCatalogImportsAction
import com.faire.shop_integration.faire.brand.catalog.GetShopifyImportsAction
import com.faire.shop_integration.faire.brand.catalog.SearchProductsToImportAction
import com.faire.shop_integration.faire.brand.catalog.import_rules.GetImportRulesAction
import com.faire.shop_integration.faire.brand.catalog.import_rules.SaveImportRulesAction
import com.faire.shop_integration.faire.brand.catalog.pipeline.BrandShopifyCatalogImportPipelineModule
import com.faire.shop_integration.faire.brand.catalog.sync.CompleteProductAutoCreationAndStatusSyncMigrationStageAction
import com.faire.shop_integration.faire.brand.catalog.sync.GetProductAutoCreationAndStatusSyncMigrationStageAction
import com.faire.shop_integration.faire.brand.catalog.sync.GetProductAutoCreationAndStatusSyncReleaseStatusAction
import com.faire.shop_integration.faire.brand.catalog.sync.PosProductImportPreferenceModule
import com.faire.shop_integration.faire.brand.entity_resolution.EntityResolutionModule
import com.faire.shop_integration.faire.brand.order_match.BrandOrderMatchModule
import com.faire.shop_integration.faire.brand.order_match.SyncBrandOrderAction
import com.faire.shop_integration.faire.brand.product_match.BrandMatchedPosProductOptionModule
import com.faire.shop_integration.faire.brand.product_match.BrandProductMatchModule
import com.faire.shop_integration.faire.brand.sync.FaireBrandSyncModule
import com.faire.shop_integration.faire.brand.sync.price.GetAllProductOptionPriceSyncPreviewAction
import com.faire.shop_integration.faire.brand.sync.price.GetBrandSourceOfTruthPriceAction
import com.faire.shop_integration.faire.brand.sync.price.ShopifyPricesAction
import com.faire.shop_integration.faire.brand.sync.product.BrandProductStatusSyncModule
import com.faire.shop_integration.faire.brand.sync.product.FaireBrandProductPullerModule
import com.faire.shop_integration.faire.brand.widget.GetShopifyWidgetAppProxyEnablementAction
import com.faire.shop_integration.faire.brand.widget.UpdateShopifyWidgetAppProxyEnablementAction
import com.faire.shop_integration.fsl_settings.ShopIntegrationFslSettingsModule
import com.faire.shop_integration.home_resource.ShopifyAppHomeTemplate
import com.faire.shop_integration.home_resource.ShopifyImpersonationAppRenderAction
import com.faire.shop_integration.home_resource.ShopifyImpersonationStoreIdResolver
import com.faire.shop_integration.home_resource.ShopifySalesChannelAppHomeResourceAction
import com.faire.shop_integration.home_resource.ShopifySalesChannelAppHomeTemplate
import com.faire.shop_integration.home_resource.TransactorShopifyImpersonationStoreIdResolver
import com.faire.shop_integration.kinesis.ShopifyProductAutoCreationAttemptsKinesisRecorder
import com.faire.shop_integration.kinesis.ShopifyProductAutoCreationAttemptsKinesisRecorder.ShopifyProductAutoCreationAttemptEvent
import com.faire.shop_integration.link.BrandUnlinkModule
import com.faire.shop_integration.link.GetBrandSettingsAction
import com.faire.shop_integration.link.UpdateBrandSettingsAction
import com.faire.shop_integration.link.brand.BrandLinkModule
import com.faire.shop_integration.link.brand.GetShopifyBrandAppReauthorizeRedirectAction
import com.faire.shop_integration.link.brand.ShopifySalesChannelBrandSetupModule
import com.faire.shop_integration.link.brand.sync.shopify.CreateOrDeleteShopifyCollectionForPerformanceTrackingJob
import com.faire.shop_integration.link.brand.sync.shopify.CreateOrDeleteShopifyCollectionForPerformanceTrackingJobHandler
import com.faire.shop_integration.link.brand.sync.shopify.ShopifyBrandSyncModule
import com.faire.shop_integration.link.internal.BrandLinkInternalRpcsModule
import com.faire.shop_integration.link.internal.InternalGetActiveMatchedShopifyOptionsMissingProductAttributeSummaryBlockingServer
import com.faire.shop_integration.link.internal.InternalGetBrandInventorySyncEnabledBlockingServer
import com.faire.shop_integration.link.internal.InternalGetBrandProductOptionInventoryBlockingServer
import com.faire.shop_integration.link.internal.InternalGetBrandTokenFromShopIdBlockingServer
import com.faire.shop_integration.link.internal.InternalGetBrandsShopifySalesChannelAppDataBlockingServer
import com.faire.shop_integration.link.internal.InternalGetShopifyWidgetAppProxyEnabledBlockingServer
import com.faire.shop_integration.link.internal.InternalShopIntegrationLinkBrandInboundApplicationBlockingServer
import com.faire.shop_integration.link.internal.InternalShopifyProductAutoCreationAndStatusSyncReleaseStatusBlockingServer
import com.faire.shop_integration.link.internal.InternalShopifyProductCountBlockingServer
import com.faire.shop_integration.location.PosLocationModule
import com.faire.shop_integration.match.RunSkuMatcherAction
import com.faire.shop_integration.shopify_sales_channel.CheckShopifyBannerDismissalAction
import com.faire.shop_integration.shopify_sales_channel.DismissShopifySalesChannelBannerAction
import com.faire.shop_integration.shopify_sales_channel.GetBrandInboundApplicationInfoAction
import com.faire.shop_integration.shopify_sales_channel.GetBrandInfoAction
import com.faire.shop_integration.shopify_sales_channel.GetBrandOnboardingInformationAction
import com.faire.shop_integration.shopify_sales_channel.GetBrandWidgetAction
import com.faire.shop_integration.shopify_sales_channel.GetShopifySalesChannelAppSummaryAction
import com.faire.shop_integration.shopify_sales_channel.GetShopifySalesChannelBannersAction
import com.faire.shop_integration.shopify_sales_channel.GetTemporaryPosLinkKeyAction
import com.faire.shop_integration.shopify_sales_channel.GoLiveWholesaleStorefrontAction
import com.faire.shop_integration.shopify_sales_channel.PostShopifyProductResourceFeedbackJob
import com.faire.shop_integration.shopify_sales_channel.PostShopifyProductResourceFeedbackJobHandler
import com.faire.shop_integration.shopify_sales_channel.RevertGoLiveWholesaleStorefrontAction
import com.faire.shop_integration.shopify_sales_channel.ShopifyPosOrderFulfillmentSubmitAction
import com.faire.shop_integration.shopify_sales_channel.ShopifyPosOrderFulfillmentSyncStatusAction
import com.faire.shop_integration.shopify_sales_channel.ShopifyProductNotPublishedOnFaireResourceFeedbackGenerator
import com.faire.shop_integration.shopify_sales_channel.ShopifyProductResourceFeedbackGenerator
import com.faire.shop_integration.shopify_sales_channel.ShopifyProductValidationResourceFeedbackGenerator
import com.faire.shop_integration.shopify_sales_channel.ShopifySalesChannelBrandLinkModule
import com.faire.shop_integration.shopify_sales_channel.ShopifySalesChannelGraphQLAction
import com.faire.shop_integration.shopify_sales_channel.ShopifySalesChannelImageHashingBrandTokenProvider
import com.faire.shop_integration.shopify_sales_channel.ShopifySalesChannelProductSummaryModule
import com.faire.shop_integration.shopify_sales_channel.ShopifyWebhookProductListingRemoveJobHandler
import com.faire.shop_integration.shopify_sales_channel.ShowShopifySalesChannelBannerAction
import com.faire.shop_integration.shopify_sales_channel.TriggerPostShopifyProductResourceFeedbackJob
import com.faire.shop_integration.shopify_sales_channel.TriggerPostShopifyProductResourceFeedbackJobHandler
import com.faire.shop_integration.shopify_sales_channel.UnlinkBrandInboundApplicationLinkAction
import com.faire.shop_integration.shopify_sales_channel.UnlistFaireProductJobHandler
import com.faire.shop_integration.shopify_sales_channel.ValidateShopifyDbPosProductsJob
import com.faire.shop_integration.shopify_sales_channel.ValidateShopifyDbPosProductsJobHandler
import com.faire.shop_integration.shopify_sales_channel.oauth.GetShopifySalesChannelAppOAuthResultAction
import com.faire.shop_integration.shopify_sales_channel.oauth.GetShopifySalesChannelAppOAuthUrlAction
import com.faire.shop_integration.shopify_sales_channel.oauth.StartShopifySalesChannelIosInstallAction
import com.faire.shop_integration.syncpos.shopify.bindShopifyProductPullConfigurationProvider
import com.faire.shop_integration.syncpos.shopify.brand.BrandShopifyProductPullConfigurationProvider
import com.faire.shop_integration.syncpos.shopify.brand.BrandShopifyWebhookTopicsProvider
import com.faire.shop_integration.syncpos.shopify.collection.ShopifyCollectionForPerformanceTrackingPullerConfig
import com.faire.shop_integration.syncpos.shopify.collection.ShopifyCollectionForPerformanceTrackingPullerJob
import com.faire.shop_integration.syncpos.shopify.collection.ShopifyCollectionForPerformanceTrackingPullerJobHandler
import com.faire.shop_integration.syncpos.shopify.collection.ShopifyCollectionForPerformanceTrackingPullerTask
import com.faire.shop_integration.syncpos.shopify.collection.ShopifyCollectionProductsFirehoseRecorder
import com.faire.shop_integration.syncpos.shopify.collection.ShopifyCollectionProductsFirehoseRecorder.ShopifyCollectionProductRecord
import com.faire.shop_integration.syncpos.shopify.image.ShopifyImageHashingBrandTokenProvider
import com.faire.shop_integration.syncpos.shopify.metafield.ShopifyProductMetafieldPullerConfig
import com.faire.shop_integration.syncpos.shopify.metafield.ShopifyProductMetafieldPullerJob
import com.faire.shop_integration.syncpos.shopify.metafield.ShopifyProductMetafieldPullerJobHandler
import com.faire.shop_integration.syncpos.shopify.metafield.ShopifyProductMetafieldPullerTask
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifyBrandSellingPlanRefetchJob
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifyBrandSellingPlanRefetchJobHandler
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifyPullAllSellingPlanGroupsJob
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifyPullAllSellingPlanGroupsJobHandler
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifyPullExistingSellingPlanGroupsJob
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifyPullExistingSellingPlanGroupsJobHandler
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifyPullNewSellingPlanGroupsJob
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifyPullNewSellingPlanGroupsJobHandler
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifySellingPlanGroupPullerJob
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifySellingPlanGroupPullerJobHandler
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifySellingPlanRefetchSweepJob
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifySellingPlanRefetchSweepJobHandler
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifySellingPlanRefetchSweepTask
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifyWebhookSellingPlanGroupAddOrUpdateJob
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifyWebhookSellingPlanGroupAddOrUpdateJobHandler
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifyWebhookSellingPlanGroupRemoveJob
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifyWebhookSellingPlanGroupRemoveJobHandler
import com.faire.shop_integration.syncpos.shopify.webhook.ShopifyWebhookProductListingAddOrUpdateJob
import com.faire.shop_integration.syncpos.shopify.webhook.ShopifyWebhookProductListingAddOrUpdateJobHandler
import com.faire.shop_integration.syncpos.shopify.webhook.ShopifyWebhookProductListingRemoveJob
import com.faire.shop_integration.syncpos.shopify.webhook.UnlistFaireProductJob
import com.faire.shop_integration.syncpos.shopify.webhook.bindShopifyWebhookTopicsProvider
import com.faire.tasks.RecoveryMethod
import com.faire.tasks.TaskConfiguration
import com.faire.tasks.TaskExecutionStrategy
import misk.web.WebActionModule
import java.time.Duration

internal object BrandsShopifyCoreModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<AdminListShopifyImpersonateStoresAction>())
        install(WebActionModule.create<AdminShopifyImpersonateTokenAction>())
        install(S3DatasourceBackfillModule.create<FaireBrandPushAllPricesS3Backfill>())
        install(S3DatasourceBackfillModule.create<FaireBrandPushProductPricesS3Backfill>())
        install(S3DatasourceBackfillModule.create<CrossMatchRemediationS3Backfill>())
        install(S3DatasourceBackfillModule.create<InventorySyncOptionsS3Backfill>())
        install(S3DatasourceBackfillModule.create<RepublishIncidentUnlistedProductsS3Backfill>())
        install(S3DatasourceBackfillModule.create<LoadEntityResolutionRequestsS3Backfill>())
        install(S3DatasourceBackfillModule.create<LoadEntityResolutionRequestOptionsS3Backfill>())
        install(S3DatasourceBackfillModule.create<CreateImportRuleDefaultsS3Backfill>())
        install(S3DatasourceBackfillModule.create<UpsertImportRulesS3Backfill>())
        install(S3DatasourceBackfillModule.create<RerunShopifyVariantImportsS3Backfill>())
        install(WebActionModule.create<SyncBrandOrderAction>())
        install(WebActionModule.create<BrandPushShopifyTestOrderAction>())
        install(WebActionModule.create<CancelBrandCatalogImportAction>())
        install(WebActionModule.create<GetShopifyImportsAction>())
        install(WebActionModule.create<CreateBrandCatalogImportAction>())
        install(WebActionModule.create<GetBrandCatalogImportsAction>())
        install(WebActionModule.create<SearchProductsToImportAction>())
        install(WebActionModule.create<GetProductAutoCreationAndStatusSyncReleaseStatusAction>())
        install(WebActionModule.create<GetProductAutoCreationAndStatusSyncMigrationStageAction>())
        install(WebActionModule.create<CompleteProductAutoCreationAndStatusSyncMigrationStageAction>())
        install(WebActionModule.create<GetShopifyWidgetAppProxyEnablementAction>())
        install(WebActionModule.create<UpdateShopifyWidgetAppProxyEnablementAction>())
        install(WebActionModule.create<InternalGetActiveMatchedShopifyOptionsMissingProductAttributeSummaryBlockingServer>())
        install(WebActionModule.create<InternalGetBrandInventorySyncEnabledBlockingServer>())
        install(WebActionModule.create<InternalGetBrandProductOptionInventoryBlockingServer>())
        install(WebActionModule.create<InternalGetBrandTokenFromShopIdBlockingServer>())
        install(WebActionModule.create<InternalGetBrandsShopifySalesChannelAppDataBlockingServer>())
        install(WebActionModule.create<InternalGetShopifyWidgetAppProxyEnabledBlockingServer>())
        install(WebActionModule.create<InternalShopIntegrationLinkBrandInboundApplicationBlockingServer>())
        install(WebActionModule.create<InternalShopifyProductAutoCreationAndStatusSyncReleaseStatusBlockingServer>())
        install(WebActionModule.create<InternalShopifyProductCountBlockingServer>())
        install(BackfillModule.create<ResyncOutOfStockPolicyBackfill>())
        install(BackfillModule.create<DefaultMinOrderQuantityBackfill>())
        install(BackfillModule.create<ShopifyShippingCostEnablementRetagBackfill>())
        install(WebActionModule.create<CheckShopifyBannerDismissalAction>())
        install(WebActionModule.create<ShopifyPosOrderFulfillmentSyncStatusAction>())
        install(WebActionModule.create<DismissShopifySalesChannelBannerAction>())
        install(WebActionModule.create<GetBrandOnboardingInformationAction>())
        install(WebActionModule.create<GetBrandInfoAction>())
        install(WebActionModule.create<GetBrandWidgetAction>())
        install(WebActionModule.create<GoLiveWholesaleStorefrontAction>())
        install(WebActionModule.create<RevertGoLiveWholesaleStorefrontAction>())
        install(WebActionModule.create<GetShopifySalesChannelAppSummaryAction>())
        install(WebActionModule.create<GetBrandInboundApplicationInfoAction>())
        install(WebActionModule.create<ShowShopifySalesChannelBannerAction>())
        install(WebActionModule.create<GetShopifySalesChannelBannersAction>())
        install(WebActionModule.create<GetTemporaryPosLinkKeyAction>())
        install(WebActionModule.create<UnlinkBrandInboundApplicationLinkAction>())
        install(WebActionModule.create<ShopifyPosOrderFulfillmentSubmitAction>())
        install(BrandAdminModule())
        install(BrandCatalogImportModule())
        install(BrandLinkInternalRpcsModule())
        install(BrandLinkModule())
        install(BrandMatchedPosProductOptionModule())
        install(BrandOrderMatchModule())
        install(BrandProductMatchModule())
        install(BrandProductStatusSyncModule())
        install(BrandUnlinkModule())
        install(EntityResolutionModule())
        install(BackfillModule.create<CrossMatchRemediationBackfill>())
        install(FaireBrandModule())
        install(BrandShopifyCatalogImportPipelineModule())
        install(FaireBrandSyncModule())
        install(WebActionModule.create<GetBrandSettingsAction>())
        install(WebActionModule.create<GetImportRulesAction>())
        install(WebActionModule.create<SaveImportRulesAction>())
        install(WebActionModule.create<GetAllProductOptionPriceSyncPreviewAction>())
        install(WebActionModule.create<GetBrandSourceOfTruthPriceAction>())
        install(WebActionModule.create<ShopifyPricesAction>())
        install(FaireBrandProductPullerModule())
        install(WebActionModule.create<GetShopifyBrandAppReauthorizeRedirectAction>())
        install(ShopifySalesChannelBrandSetupModule())
        install(WebActionModule.create<GetShopifySalesChannelAppOAuthResultAction>())
        install(WebActionModule.create<GetShopifySalesChannelAppOAuthUrlAction>())
        install(WebActionModule.create<StartShopifySalesChannelIosInstallAction>())
        install(BackfillModule.create<MarkGhostMatchesAsFaireDeletedBackfill>())
        install(PosLocationModule())
        install(PosProductImportPreferenceModule())
        install(BackfillModule.create<ResurrectOrphanedShopifyProductsBackfill>())
        install(BackfillModule.create<RepublishStrandedAutoCreationBackfill>())
        install(BackfillModule.create<ShopifyProductVideoImportBackfill>())
        install(BackfillModule.create<ShopifyPosLinkTemplateSuffixBackfill>())
        install(BackfillModule.create<ShopifyPosProductTemplateSuffixBackfill>())
        install(BackfillModule.create<ShopifySellingPlanGroupsBackfill>())
        install(BackfillModule.create<ResyncAllBrandContentBackfill>())
        install(WebActionModule.create<RunSkuMatcherAction>())
        install(ShopIntegrationFslSettingsModule())
        install(ShopifyBrandSyncModule())
        install(WebActionModule.create<ShopifyImpersonationAppRenderAction>())
        bind<ShopifyImpersonationStoreIdResolver>().to<TransactorShopifyImpersonationStoreIdResolver>()
        install(ShopifyMissingDraftsModule())
        install(WebActionModule.create<ShopifySalesChannelAppHomeResourceAction>())
        install(FirehoseRecorderModule<ShopifyCollectionProductRecord, ShopifyCollectionProductsFirehoseRecorder>())
        install(
            FirehoseRecorderModule<ShopifyProductAutoCreationAttemptEvent, ShopifyProductAutoCreationAttemptsKinesisRecorder>(),
        )
        install(WebActionModule.create<ShopifySalesChannelGraphQLAction>())
        install(ShopifySalesChannelBrandLinkModule())
        install(ShopifySalesChannelProductSummaryModule())
        install(BackfillModule.create<UnlinkShopifyVariantImportMetadataBackfill>())
        install(WebActionModule.create<UpdateBrandSettingsAction>())
        install(WebActionModule.create<GetBrandSummaryAction>())
        install(WebActionModule.create<AdminGetBrandSummaryAction>())
        bindTypeLiteral<ShopifyAppHomeTemplate.Builder<ShopifySalesChannelAppHomeTemplate>>()
            .to<ShopifySalesChannelAppHomeTemplate.Builder>()

        bindSet<ShopifyProductResourceFeedbackGenerator> {
            to<ShopifyProductValidationResourceFeedbackGenerator>()
            to<ShopifyProductNotPublishedOnFaireResourceFeedbackGenerator>()
        }

        binder().bindShopifyProductPullConfigurationProvider<BrandShopifyProductPullConfigurationProvider>(
            SHOPIFY_SALES_CHANNEL_BRAND,
        )
        binder().bindShopifyWebhookTopicsProvider<BrandShopifyWebhookTopicsProvider>(SHOPIFY_SALES_CHANNEL_BRAND)

        newMapBinder<PosIntegrationSource, ShopifyImageHashingBrandTokenProvider>()
            .addBinding(PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND)
            .to<ShopifySalesChannelImageHashingBrandTokenProvider>()

        install(
            TaskConfiguration.builder<ShopifyCollectionForPerformanceTrackingPullerTask>()
                .at(TaskExecutionStrategy.WORKER_LEADER)
                .maxTimeSinceLastSuccessfulRun(Duration.ofHours(5))
                .recoveryMethod(RecoveryMethod.NEXT_SCHEDULED_RUN)
                .withDelay(ShopifyCollectionForPerformanceTrackingPullerConfig.taskRunDelay).buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<TriggerPostShopifyProductResourceFeedbackJob>()
                .queueName("trigger-post-shopify-product-resource-feedback")
                .handlerClass<TriggerPostShopifyProductResourceFeedbackJobHandler>()
                .jobsPendingPublishPreprocessor<DeduperJobPreprocessor<TriggerPostShopifyProductResourceFeedbackJob>>()
                .defaultConsumerCount(5)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<PostShopifyProductResourceFeedbackJob>()
                .jobsPendingPublishPreprocessor<DeduperJobPreprocessor<PostShopifyProductResourceFeedbackJob>>()
                .queueName("post-shopify-product-resource-feedback")
                .handlerClass<PostShopifyProductResourceFeedbackJobHandler>()
                .defaultConsumerCount(30)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<CreateOrDeleteShopifyCollectionForPerformanceTrackingJob>()
                .queueName("create-or-delete-collection-for-tracking")
                .handlerClass<CreateOrDeleteShopifyCollectionForPerformanceTrackingJobHandler>()
                .maxAttempts(7)
                .defaultConsumerCount(5)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<ShopifyCollectionForPerformanceTrackingPullerJob>()
                .queueName("shopify-collection-for-perf-puller-job")
                .handlerClass<ShopifyCollectionForPerformanceTrackingPullerJobHandler>()
                .jobPriority(JobPriority.LOW)
                .defaultConsumerCount(15)
                .maxAttempts(3)
                .buildModule(),
        )

        install(
            TaskConfiguration.builder<ShopifyProductMetafieldPullerTask>()
                .at(TaskExecutionStrategy.WORKER_LEADER)
                .maxTimeSinceLastSuccessfulRun(Duration.ofDays(2))
                .recoveryMethod(RecoveryMethod.NEXT_SCHEDULED_RUN)
                .withDelay(ShopifyProductMetafieldPullerConfig.taskRunDelay).buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<ShopifyWebhookProductListingAddOrUpdateJob>()
                .queueName("shopify-webhook-product-listings-add-or-update")
                .handlerClass<ShopifyWebhookProductListingAddOrUpdateJobHandler>()
                .jobPriority(JobPriority.CRITICAL)
                .defaultConsumerCount(40)
                .logSuccessfulPublish(false)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<ShopifyWebhookProductListingRemoveJob>()
                .queueName("shopify-webhook-product-listing-remove")
                .handlerClass<ShopifyWebhookProductListingRemoveJobHandler>()
                .defaultConsumerCount(45)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<UnlistFaireProductJob>()
                .queueName("unlist-faire-product")
                .handlerClass<UnlistFaireProductJobHandler>()
                .defaultConsumerCount(45)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<ValidateShopifyDbPosProductsJob>()
                .queueName("validate-shopify-db-pos-products")
                .handlerClass<ValidateShopifyDbPosProductsJobHandler>()
                .defaultConsumerCount(45)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<ShopifyProductMetafieldPullerJob>()
                .queueName("shopify-product-metafield-puller-job")
                .handlerClass<ShopifyProductMetafieldPullerJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(15)
                .maxAttempts(3)
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig.builder<ShopifySellingPlanGroupPullerJob>()
                .queueName("shopify-selling-plan-group-puller")
                .handlerClass<ShopifySellingPlanGroupPullerJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(15)
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig.builder<ShopifyPullAllSellingPlanGroupsJob>()
                .queueName("shopify-selling-plan-group-pull-all")
                .handlerClass<ShopifyPullAllSellingPlanGroupsJobHandler>()
                .jobPriority(JobPriority.LOW)
                .defaultConsumerCount(15)
                .maxAttempts(3)
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig.builder<ShopifyPullNewSellingPlanGroupsJob>()
                .queueName("shopify-selling-plan-group-pull-new")
                .handlerClass<ShopifyPullNewSellingPlanGroupsJobHandler>()
                .jobPriority(JobPriority.LOW)
                .defaultConsumerCount(15)
                .maxAttempts(3)
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig.builder<ShopifyPullExistingSellingPlanGroupsJob>()
                .queueName("shopify-selling-plan-group-pull-existing")
                .handlerClass<ShopifyPullExistingSellingPlanGroupsJobHandler>()
                .jobPriority(JobPriority.LOW)
                .defaultConsumerCount(15)
                .maxAttempts(3)
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig.builder<ShopifyBrandSellingPlanRefetchJob>()
                .queueName("shopify-selling-plan-refetch")
                .handlerClass<ShopifyBrandSellingPlanRefetchJobHandler>()
                .jobPriority(JobPriority.LOW)
                .defaultConsumerCount(5)
                .maxAttempts(3)
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig.builder<ShopifySellingPlanRefetchSweepJob>()
                .queueName("shopify-selling-plan-refetch-sweep")
                .handlerClass<ShopifySellingPlanRefetchSweepJobHandler>()
                .jobPriority(JobPriority.LOW)
                .defaultConsumerCount(1)
                .maxAttempts(3)
                .buildModule(),
        )
        install(
            TaskConfiguration.builder<ShopifySellingPlanRefetchSweepTask>()
                .at(TaskExecutionStrategy.WORKER_LEADER)
                .maxTimeSinceLastSuccessfulRun(Duration.ofHours(2))
                .recoveryMethod(RecoveryMethod.NEXT_SCHEDULED_RUN)
                .withFixedRate(Duration.ofMinutes(15))
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig.builder<ShopifyWebhookSellingPlanGroupRemoveJob>()
                .queueName("shopify-webhook-selling-plan-group-remove")
                .handlerClass<ShopifyWebhookSellingPlanGroupRemoveJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(15)
                .logSuccessfulPublish(false)
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig.builder<ShopifyWebhookSellingPlanGroupAddOrUpdateJob>()
                .queueName("shopify-webhook-selling-plan-group-add-or-update")
                .handlerClass<ShopifyWebhookSellingPlanGroupAddOrUpdateJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .defaultConsumerCount(15)
                .logSuccessfulPublish(false)
                .buildModule(),
        )
    }
}
