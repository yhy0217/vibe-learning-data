package com.faire.catalogs.products

import com.faire.backfila.client.BackfillModule
import com.faire.catalogs.brand.inventory.service.CatalogsBrandReferenceFetcher
import com.faire.catalogs.brand.inventory.service.CatalogsProductOptionInventoryUpdater
import com.faire.catalogs.category.CatalogsCategoryTaxonomyModule
import com.faire.catalogs.client.events.BackInStockNotificationEvent
import com.faire.catalogs.inventory.api.BrandReferenceFetcher
import com.faire.catalogs.inventory.api.InventoryProductOptionStateRecomputer
import com.faire.catalogs.inventory.api.InventorySignalSyncOrchestrator
import com.faire.catalogs.inventory.api.ProductOptionInventoryUpdater
import com.faire.catalogs.prepack.CatalogsPublishPrepacksS3BackfillModule
import com.faire.catalogs.prepack.actions.PrepackActionsModule
import com.faire.catalogs.prepack.service.CatalogsPrePackUtilsDataLoader
import com.faire.catalogs.product_based_collections.ProductBasedCollectionActionsModule
import com.faire.catalogs.products.actions.ProductActionsModule
import com.faire.catalogs.products.api.CatalogProductImageSelector
import com.faire.catalogs.products.api.InSessionProductUpdater
import com.faire.catalogs.products.api.ProductLeadTimeUpdater
import com.faire.catalogs.products.api.ProductOptionFulfillmentPreferencesAccessor
import com.faire.catalogs.products.backfill.CatalogsMissingProductVariationMapEntryTranslationsBackfill
import com.faire.catalogs.products.backfill.CatalogsRepairProductOptionVariationsBackfill
import com.faire.catalogs.products.backfill.CatalogsUndeleteProductsBackfill
import com.faire.catalogs.products.backfill.CatalogsUpdateProductsWithBadTranslationsBackfill
import com.faire.catalogs.products.backfill.ClearInstructionsRepeatingFieldNameBackfill
import com.faire.catalogs.products.backfill.DeactivateDuplicateProductCustomizationsBackfill
import com.faire.catalogs.products.backfill.MigrateReducedVatRateBackfill
import com.faire.catalogs.products.backfill.ProductCustomizationDefaultFieldNameBackfill
import com.faire.catalogs.products.backfill.ProductCustomizationOrderIndexBackfill
import com.faire.catalogs.products.backfill.RenameProductCustomizationFieldsAsUnnamedBackfill
import com.faire.catalogs.products.backfill.RepairMissingCustomizationFeesBackfill
import com.faire.catalogs.products.backfill.RequiredCustomizationMinOrderQuantityBackfill
import com.faire.catalogs.products.backfill.SeasonalMistagCorrectionBackfillModule
import com.faire.catalogs.products.backfill.UnnamedTextCustomizationFieldNameBackfill
import com.faire.catalogs.products.bulk_editor.BulkEditorViewsModule
import com.faire.catalogs.products.delisting.ProductDelistingModule
import com.faire.catalogs.products.events.CatalogsBrandProductsCurrencyChangeEventConsumer
import com.faire.catalogs.products.feedback.NoopProductFeedbackRecorderModule
import com.faire.catalogs.products.fulfillment.backfill.BackfillBrandProductOptionFulfillmentStrategiesToFulfilledByBrand
import com.faire.catalogs.products.fulfillment.service.ProductOptionFulfillmentPreferencesProvider
import com.faire.catalogs.products.inventory.service.ProductOptionStateRecomputer
import com.faire.catalogs.products.inventory.task.BackorderedReactivationTask
import com.faire.catalogs.products.inventory_signals.service.InteractiveInventorySignalSyncOrchestrator
import com.faire.catalogs.products.jobs.DeleteAllBrandProductsJob
import com.faire.catalogs.products.jobs.IncrementManualProductCreationMilestoneJob
import com.faire.catalogs.products.jobs.ProductBatchUpdateItemJob
import com.faire.catalogs.products.jobs.UpdateProductVariationAttributeValuesJob
import com.faire.catalogs.products.lead_time.service.ProductLeadTimeUpdateService
import com.faire.catalogs.products.localization.CatalogsProductLocalizationModule
import com.faire.catalogs.products.preorder.BatchExpiredProductPreorderDateJob
import com.faire.catalogs.products.preorder.BatchExpiredProductPreorderDateJobHandler
import com.faire.catalogs.products.preorder.DeactivateExpiredPreorderProductsByBrandJobHandler
import com.faire.catalogs.products.preorder.ExpiredProductPreorderDateJobHandler
import com.faire.catalogs.products.preorder.jobs.DeactivateExpiredPreorderProductsByBrandJob
import com.faire.catalogs.products.preorder.jobs.ExpiredProductPreorderDateJob
import com.faire.catalogs.products.preorder.service.CatalogsDeactivateExpiredPreorderProductsByBrandDataLoader
import com.faire.catalogs.products.preorder.task.ProductExpectedShipDateExpirationTask
import com.faire.catalogs.products.purchasability.BrandProductSetFirstPurchasableAtJobHandler
import com.faire.catalogs.products.purchasability.jobs.BrandProductSetFirstPurchasableAtJob
import com.faire.catalogs.products.sale_state.backfill.PauseDraftOnlyPrepackOptionsBackfill
import com.faire.catalogs.products.sale_state.listeners.ProductOptionStateEventsModule
import com.faire.catalogs.products.service.BackInStockNotifier
import com.faire.catalogs.products.service.CatalogsBackInStockNotifier
import com.faire.catalogs.products.service.CatalogsDefaultBrandPriceServiceDataLoader
import com.faire.catalogs.products.service.CatalogsEnhancedProductFetcherDataLoader
import com.faire.catalogs.products.service.CatalogsProductCreationSourceTracker
import com.faire.catalogs.products.service.CatalogsProductInformationEnhancer
import com.faire.catalogs.products.service.CatalogsProductOwnershipCheckerDataLoader
import com.faire.catalogs.products.service.CatalogsWireCacheProductsCacheDelegateCacheLoader
import com.faire.catalogs.products.service.HandleBrandEventsLifecycleAfterStateChangeListener
import com.faire.catalogs.products.service.InternalProductManager
import com.faire.catalogs.products.service.ProductLifecycleStateService
import com.faire.catalogs.products.service.ProductLifecycleStateServiceAfterChangeListener
import com.faire.catalogs.products.service.RealCatalogProductImageSelector
import com.faire.catalogs.products.service.RealProductLifecycleStateService
import com.faire.catalogs.products.shop_integration.ShopIntegrationPaginationModule
import com.faire.catalogs.products.swatches.IngestAutoGeneratedSwatchJob
import com.faire.catalogs.products.swatches.IngestAutoGeneratedSwatchJobHandler
import com.faire.catalogs.products.tariff_code.SetPredictedTariffCodeForProductsJobHandler
import com.faire.catalogs.products.tariff_code.jobs.SetPredictedTariffCodeForProductsJob
import com.faire.catalogs.products.tariff_code.task.UpdatePredictedTariffCodesTask
import com.faire.catalogs.products.tax.CategoryToTaxCodeMappingBackfillModule
import com.faire.catalogs.products.tax.ProductOptionToTaxCodeMappingBackfillModule
import com.faire.catalogs.products.tax.classification.AmtccClassificationDownloadModule
import com.faire.catalogs.products.tax.classification.AmtccClassificationUploadModule
import com.faire.catalogs.products.tax.classification.TaxonomyTypeIsRiskyBackfillModule
import com.faire.catalogs.products.validation.task.ProductLeadTimeDriftValidationTask
import com.faire.catalogs.products.wholesale.ProductOptionWholesalePriceChangeEventsModule
import com.faire.common.DateTimes
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.EventPublisherModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import com.faire.prepack.PrePackUtils
import com.faire.product.CoreProductsPersistenceModule
import com.faire.product.DefaultBrandPriceService
import com.faire.product.DelegateCacheProductsCache
import com.faire.product.EnhancedProductFetcher
import com.faire.product.ProductCreationSourceTracker
import com.faire.product.ProductInformationEnhancer
import com.faire.product.ProductOwnershipChecker
import com.faire.tasks.RecoveryMethod
import com.faire.tasks.TaskConfiguration
import org.joda.time.DateTimeZone
import java.time.Duration

internal object CatalogsProductsImplementationModule : KAbstractModule() {

    override fun configure() {
        install(CoreProductsPersistenceModule)
        install(BulkEditorViewsModule)
        install(ProductActionsModule)
        install(PrepackActionsModule)
        install(ProductBasedCollectionActionsModule)
        install(ProductDelistingModule)
        install(CatalogsProductValidationModule)
        install(ProductLifecycleEventsModule)
        install(ProductOptionStateEventsModule)
        install(ProductOptionWholesalePriceChangeEventsModule)

        install(CatalogsCategoryTaxonomyModule)
        install(ShopIntegrationPaginationModule)
        install(CatalogsProductLocalizationModule)
        install(NoopProductFeedbackRecorderModule)
        install(CategoryToTaxCodeMappingBackfillModule)
        install(CatalogsPublishPrepacksS3BackfillModule)
        install(SeasonalMistagCorrectionBackfillModule)
        install(ProductOptionToTaxCodeMappingBackfillModule)
        install(TaxonomyTypeIsRiskyBackfillModule)
        install(AmtccClassificationDownloadModule)
        install(AmtccClassificationUploadModule)

        bind<InventorySignalSyncOrchestrator>().to<InteractiveInventorySignalSyncOrchestrator>()
        bind<ProductOwnershipChecker.DataLoader>().to<CatalogsProductOwnershipCheckerDataLoader>()
        bind<BackInStockNotifier>().to<CatalogsBackInStockNotifier>()
        install(EventPublisherModule.create<BackInStockNotificationEvent>())

        bind<DelegateCacheProductsCache.DelegateCacheLoader>().to<CatalogsWireCacheProductsCacheDelegateCacheLoader>()
        bind<PrePackUtils.DataLoader>().to<CatalogsPrePackUtilsDataLoader>()

        bind<CatalogProductImageSelector>().toInstance(RealCatalogProductImageSelector)
        bind<InSessionProductUpdater>().to<InternalProductManager>()
        bind<ProductLeadTimeUpdater>().to<ProductLeadTimeUpdateService>()
        bind<ProductOptionFulfillmentPreferencesAccessor>().to<ProductOptionFulfillmentPreferencesProvider>()
        bind<ProductLifecycleStateService>().to<RealProductLifecycleStateService>()
        bind<ProductOptionInventoryUpdater>().to<CatalogsProductOptionInventoryUpdater>()
        bind<BrandReferenceFetcher>().to<CatalogsBrandReferenceFetcher>()
        bind<InventoryProductOptionStateRecomputer>().to<ProductOptionStateRecomputer>()
        bindSet<ProductLifecycleStateServiceAfterChangeListener> {
            to<HandleBrandEventsLifecycleAfterStateChangeListener>()
        }

        // Bindings collapsed from CatalogsCatalogsSharedModule
        bind<DefaultBrandPriceService.DataLoader>().to<CatalogsDefaultBrandPriceServiceDataLoader>()
        bind<ProductCreationSourceTracker>().to<CatalogsProductCreationSourceTracker>()
        bind<EnhancedProductFetcher.DataLoader>().to<CatalogsEnhancedProductFetcherDataLoader>()
        bind<ProductInformationEnhancer>().to<CatalogsProductInformationEnhancer>()
        bind<DeactivateExpiredPreorderProductsByBrandJobHandler.DataLoader>()
            .to<CatalogsDeactivateExpiredPreorderProductsByBrandDataLoader>()

        install(BatchEventConsumerModule.create<CatalogsBrandProductsCurrencyChangeEventConsumer>())

        install(BackfillModule.create<CatalogsUndeleteProductsBackfill>())
        install(BackfillModule.create<CatalogsMissingProductVariationMapEntryTranslationsBackfill>())
        install(BackfillModule.create<CatalogsUpdateProductsWithBadTranslationsBackfill>())
        install(BackfillModule.create<BackfillBrandProductOptionFulfillmentStrategiesToFulfilledByBrand>())
        install(BackfillModule.create<MigrateReducedVatRateBackfill>())
        install(BackfillModule.create<ProductCustomizationDefaultFieldNameBackfill>())
        install(BackfillModule.create<UnnamedTextCustomizationFieldNameBackfill>())
        install(BackfillModule.create<DeactivateDuplicateProductCustomizationsBackfill>())
        install(BackfillModule.create<ClearInstructionsRepeatingFieldNameBackfill>())
        install(BackfillModule.create<RenameProductCustomizationFieldsAsUnnamedBackfill>())
        install(BackfillModule.create<ProductCustomizationOrderIndexBackfill>())
        install(BackfillModule.create<RequiredCustomizationMinOrderQuantityBackfill>())
        install(BackfillModule.create<RepairMissingCustomizationFeesBackfill>())
        install(BackfillModule.create<CatalogsRepairProductOptionVariationsBackfill>())
        install(BackfillModule.create<PauseDraftOnlyPrepackOptionsBackfill>())

        install(EventPublisherModule.create<ProductLifecycleStateChangeEvent>())

        install(
            AmazonSqsQueueConfig
                .builder<BrandProductSetFirstPurchasableAtJob>()
                .queueName("brand-products-first-purchasable")
                .jobPriority(JobPriority.EXTRA_LOW)
                .handlerClass<BrandProductSetFirstPurchasableAtJobHandler>()
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig
                .builder<UpdateBrandProductsCurrencyJob>()
                .queueName("update-brand-products-currency")
                .handlerClass<UpdateBrandProductsCurrencyJobHandler>()
                .maxAttempts(3)
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig
                .builder<UpdateProductVariationAttributeValuesJob>()
                .queueName("product-variation-attributes-update")
                .jobPriority(JobPriority.NORMAL)
                .maxAttempts(3)
                .handlerClass<UpdateProductVariationAttributeValuesJobHandler>()
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig
                .builder<BrandProductsUSMCACertificationJob>()
                .queueName("product-bulk-usmca-certification")
                .jobPriority(JobPriority.NORMAL)
                .maxAttempts(3)
                .handlerClass<BrandProductsUSMCACertificationJobHandler>()
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig
                .builder<BatchExpiredProductPreorderDateJob>()
                .queueName("batch-expired-preorder-products")
                .jobPriority(JobPriority.NORMAL)
                .maxAttempts(3)
                .handlerClass<BatchExpiredProductPreorderDateJobHandler>()
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig
                .builder<DeactivateExpiredPreorderProductsByBrandJob>()
                .queueName("deactivate-expired-preorder-products")
                .jobPriority(JobPriority.NORMAL)
                .maxAttempts(3)
                .handlerClass<DeactivateExpiredPreorderProductsByBrandJobHandler>()
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig
                .builder<ExpiredProductPreorderDateJob>()
                .queueName("products-deactivation")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<ExpiredProductPreorderDateJobHandler>()
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig
                .builder<DeleteAllBrandProductsJob>()
                .queueName("delete-all-brand-products")
                .jobPriority(JobPriority.EXTRA_LOW)
                .handlerClass<DeleteAllBrandProductsJobHandler>()
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig
                .builder<ProductBatchUpdateItemJob>()
                .queueName("product-batch-update")
                .jobPriority(JobPriority.NORMAL)
                .maxAttempts(3)
                .defaultConsumerCount(35)
                .handlerClass<ProductBatchUpdateItemJobHandler>()
                .buildModule(),
        )
        install(
            AmazonSqsQueueConfig
                .builder<UpdateProductWithBadTranslationsJob>()
                .queueName("update-bad-product-translation")
                .jobPriority(JobPriority.NORMAL)
                .consumersPerWorker(3)
                .handlerClass<UpdateProductWithBadTranslationsJobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<SetPredictedTariffCodeForProductsJob>()
                .queueName("set-predicted-tariff-codes-batched-products")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<SetPredictedTariffCodeForProductsJobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<IngestAutoGeneratedSwatchJob>()
                .queueName("ingest-auto-generated-swatch")
                .jobPriority(JobPriority.EXTRA_LOW)
                .maxAttempts(3)
                .defaultConsumerCount(5)
                .handlerClass<IngestAutoGeneratedSwatchJobHandler>()
                .buildModule(),
        )

        install(
            TaskConfiguration
                .builder<UpdatePredictedTariffCodesTask>()
                .withCronSchedule("30 22 * * *", DateTimes.PACIFIC_TIMEZONE)
                .buildModule(),
        )

        // Preorder transitions happen at Pacific midnight. The extra 01:15 run keeps the intervals uneven so
        // TaskConfiguration does not convert this cron into a fixed rate that drifts away from midnight.
        install(
            TaskConfiguration
                .builder<ProductExpectedShipDateExpirationTask>()
                .withCronSchedule("15 0,1,6,12,18 * * *", DateTimes.PACIFIC_TIMEZONE)
                .maxTimeSinceLastSuccessfulRun(Duration.ofHours(20))
                .recoveryMethod(RecoveryMethod.NEXT_SCHEDULED_RUN)
                .buildModule(),
        )
        install(
            TaskConfiguration
                .builder<BackorderedReactivationTask>()
                .withFixedRate(Duration.ofHours(6))
                .maxTimeSinceLastSuccessfulRun(Duration.ofDays(1))
                .recoveryMethod(RecoveryMethod.RUN_IMMEDIATELY)
                .buildModule(),
        )

        // Daily safety net that surfaces product_lead_time rows violating invariants the write path upholds
        // (no active customizations, or lower bound greater than upper bound) via Invariant violations.
        install(
            TaskConfiguration
                .builder<ProductLeadTimeDriftValidationTask>()
                .withCronSchedule("0 8 * * *", DateTimeZone.UTC)
                .recoveryMethod(RecoveryMethod.NEXT_SCHEDULED_RUN)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<IncrementManualProductCreationMilestoneJob>()
                .queueName("increment-manual-product-creation-milestone")
                .jobPriority(JobPriority.NORMAL)
                .maxAttempts(3)
                .handlerClass<IncrementManualProductCreationMilestoneJobHandler>()
                .buildModule(),
        )
    }
}
