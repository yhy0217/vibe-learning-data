package com.faire.catalogs.bulk_products

import com.faire.brand.shop_preferences.ShopPreferencesFetcher
import com.faire.catalogs.bulk_products.admin.product_csv.imports.ImportProductCsvImportJobHandler
import com.faire.catalogs.bulk_products.admin.product_csv.imports.InternalPrepareProductCsvImportJobHandler
import com.faire.catalogs.bulk_products.admin.product_csv.imports.PrepareProductCsvImportJobHandler
import com.faire.catalogs.bulk_products.admin.product_csv.imports.jobs.ImportProductCsvImportJob
import com.faire.catalogs.bulk_products.admin.product_csv.imports.jobs.PrepareProductCsvImportJob
import com.faire.catalogs.bulk_products.admin.product_csv.service.ProductCsvService
import com.faire.catalogs.bulk_products.admin.product_csv.service.RealProductCsvService
import com.faire.catalogs.bulk_products.column_definition_builders.BulkProductCatalogBuildersModule
import com.faire.catalogs.bulk_products.common.service.FileNameGenerator
import com.faire.catalogs.bulk_products.common.service.RealFileNameGenerator
import com.faire.catalogs.bulk_products.definitions.ExistsImportRunForBrandAndLinesheetTypeMigratingAction
import com.faire.catalogs.bulk_products.definitions.GetImportRunsByTokensMigratingAction
import com.faire.catalogs.bulk_products.endpoint.AdminProductCsvAction
import com.faire.catalogs.bulk_products.endpoint.BrandBulkProductDocumentsAction
import com.faire.catalogs.bulk_products.endpoint.BrandBulkProductExportsAction
import com.faire.catalogs.bulk_products.endpoint.BrandBulkProductImagesAction
import com.faire.catalogs.bulk_products.endpoint.BrandBulkProductImportRunsAction
import com.faire.catalogs.bulk_products.endpoint.BrandBulkProductTemplatesAction
import com.faire.catalogs.bulk_products.endpoint.ExistsImportRunForBrandAndLinesheetTypeAction
import com.faire.catalogs.bulk_products.endpoint.GetImportRunsByTokensAction
import com.faire.catalogs.bulk_products.endpoint.ProductBasedCollectionBulkAddErrorsAction
import com.faire.catalogs.bulk_products.endpoint.ProductBasedCollectionBulkAddMatchAction
import com.faire.catalogs.bulk_products.endpoint.ProductBasedCollectionBulkAddProductsAction
import com.faire.catalogs.bulk_products.endpoint.ProductBasedCollectionBulkAddTemplateAction
import com.faire.catalogs.bulk_products.entities.CatalogsBulkProductsEntitiesModule
import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRun
import com.faire.catalogs.bulk_products.events.BulkProductExportChunkEventConsumer
import com.faire.catalogs.bulk_products.events.BulkProductImportRunLogEventConsumer
import com.faire.catalogs.bulk_products.events.BulkProductImportRunOverviewEventConsumer
import com.faire.catalogs.bulk_products.events.ProductCsvErrorEventConsumer
import com.faire.catalogs.bulk_products.events.ProductCsvImportJobEventConsumer
import com.faire.catalogs.bulk_products.events.ProductCsvImportJobStatusEventConsumer
import com.faire.catalogs.bulk_products.internal_service.endpoint.InternalBulkExportAction
import com.faire.catalogs.bulk_products.internal_service.endpoint.InternalBulkImportAction
import com.faire.catalogs.bulk_products.jobs.AnnotatedFileExportJob
import com.faire.catalogs.bulk_products.jobs.AnnotatedFileExportJobHandler
import com.faire.catalogs.bulk_products.jobs.CollectionBulkAddProductsExportJob
import com.faire.catalogs.bulk_products.jobs.CollectionBulkAddProductsExportJobHandler
import com.faire.catalogs.bulk_products.jobs.CollectionBulkAddProductsPartitionJob
import com.faire.catalogs.bulk_products.jobs.CollectionBulkAddProductsPartitionJobHandler
import com.faire.catalogs.bulk_products.jobs.ExportCatalogChunkJob
import com.faire.catalogs.bulk_products.jobs.ExportCatalogChunkJobHandler
import com.faire.catalogs.bulk_products.mapper.LinesheetMapperModule
import com.faire.catalogs.bulk_products.mapper.jobs.LinesheetMapperExecutionJobHandler
import com.faire.catalogs.bulk_products.service.ActionScopedCurrentBrandMeasurementUnitSystemProvider
import com.faire.catalogs.bulk_products.service.ActionScopedManuallySetBrandTokenForBulkUploadProvider
import com.faire.catalogs.bulk_products.service.BrandBulkProductService
import com.faire.catalogs.bulk_products.service.BrandCatalogCurrency
import com.faire.catalogs.bulk_products.service.BrandCatalogCurrencyProvider
import com.faire.catalogs.bulk_products.service.BrandCatalogIterator
import com.faire.catalogs.bulk_products.service.BrandMeasurementUnitSystem
import com.faire.catalogs.bulk_products.service.CatalogsShopPreferencesFetcher
import com.faire.catalogs.bulk_products.service.EntityLevelBulkProductImportRunLogIterator
import com.faire.catalogs.bulk_products.service.ExpressQueueProductGroupImportJob
import com.faire.catalogs.bulk_products.service.ManuallySetBrandTokenForBulkUpload
import com.faire.catalogs.bulk_products.service.ProductGroupImportJob
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataParser
import com.faire.catalogs.bulk_products.service.RealBrandBulkProductService
import com.faire.catalogs.bulk_products.service.SheetLogger
import com.faire.catalogs.bulk_products.task.StaleBulkProductImportRunSweeperTask
import com.faire.catalogs.bulk_products.validators.BulkProductValidatorsModule
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.core.env.Env
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.data.provider.RedisBackedDataProvider
import com.faire.data.provider.RedisBackedDataProviderLoaderModule
import com.faire.tasks.RecoveryMethod
import com.faire.tasks.TaskConfiguration
import com.faire.tasks.TaskExecutionStrategy
import com.google.inject.Provides
import com.google.inject.TypeLiteral
import com.google.inject.assistedinject.FactoryModuleBuilder
import jakarta.inject.Named
import jakarta.inject.Singleton
import misk.scope.ActionScopedProviderModule
import misk.web.WebActionModule
import java.time.Duration
import java.util.Optional

/**
 * Catalogs-owned bulk product import/export. Ported from the monolith's `backend-brand-bulk-products`;
 * catalogs masters its own copies of the bulk-products tables and calls back into the monolith for data it
 * does not own.
 */
object CatalogsBulkProductsModule : KAbstractModule() {
    override fun configure() {
        install(CatalogsBulkProductsEntitiesModule)

        install(
            TaskConfiguration.builder<StaleBulkProductImportRunSweeperTask>()
                .at(TaskExecutionStrategy.PRIMARY_REGION_WORKER_LEADER)
                .withFixedRate(Duration.ofHours(1))
                .maxTimeSinceLastSuccessfulRun(Duration.ofHours(3))
                .recoveryMethod(RecoveryMethod.NEXT_SCHEDULED_RUN)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<PrepareProductCsvImportJob>()
                .queueName("prepare-product-csv-import")
                .jobPriority(JobPriority.NORMAL)
                .maxAttempts(3)
                .handlerClass<PrepareProductCsvImportJobHandler>()
                .defaultConsumerCount(5)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<ImportProductCsvImportJob>()
                .queueName("import-product-csv-import")
                .jobPriority(JobPriority.NORMAL)
                .maxAttempts(3)
                .handlerClass<ImportProductCsvImportJobHandler>()
                .defaultConsumerCount(5)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<BrandBulkProductsImportJob>()
                .queueName("import-brand-bulk-products-xlsx")
                .jobPriority(JobPriority.LOW)
                .handlerClass<BrandBulkProductsImportJobHandler>()
                .defaultConsumerCount(5)
                .maxAttempts(3)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<BrandBulkProductsChunkImportJob>()
                .queueName("chunk-import-brand-bulk-products-xlsx")
                .jobPriority(JobPriority.LOW)
                .handlerClass<BrandBulkProductsChunkImportJobHandler>()
                .defaultConsumerCount(5)
                .maxAttempts(3)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<ProductGroupImportJob>()
                .queueName("process-chunks-brand-bulk-products-xlsx")
                .maximumAgeOfOldestJob(Duration.ofHours(8))
                .jobPriority(JobPriority.LOW)
                .handlerClass<ProductGroupImportJobHandler>()
                .defaultConsumerCount(30)
                .maxAttempts(10)
                .maxMessagesPerReceive(1)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<ExpressQueueProductGroupImportJob>()
                .queueName("express-process-chunks-brand-bulk-products-xlsx")
                .maximumAgeOfOldestJob(Duration.ofHours(2))
                .handlerClass<ProductGroupImportJobHandler>()
                .defaultConsumerCount(20)
                .maxAttempts(10)
                .maxMessagesPerReceive(1)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<OrderProductsJob>()
                .queueName("order-brand-bulk-products-xlsx")
                .jobPriority(JobPriority.LOW)
                .handlerClass<OrderProductsJobHandler>()
                .maxAttempts(3)
                .defaultConsumerCount(5)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<ExportCatalogChunkJob>()
                .queueName("export-brand-bulk-products-xlsx")
                .jobPriority(JobPriority.LOW)
                .handlerClass<ExportCatalogChunkJobHandler>()
                .defaultConsumerCount(10)
                .maxAttempts(3)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<AnnotatedFileExportJob>()
                .queueName("annotated-file-export-xlsx")
                .jobPriority(JobPriority.LOW)
                .handlerClass<AnnotatedFileExportJobHandler>()
                .defaultConsumerCount(2)
                .maxAttempts(3)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<CollectionBulkAddProductsExportJob>()
                .queueName("collection-bulk-add-products-export")
                .jobPriority(JobPriority.LOW)
                .handlerClass<CollectionBulkAddProductsExportJobHandler>()
                .defaultConsumerCount(2)
                .maxAttempts(3)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<CollectionBulkAddProductsPartitionJob>()
                .queueName("collection-bulk-add-products-partitioner")
                .jobPriority(JobPriority.LOW)
                .handlerClass<CollectionBulkAddProductsPartitionJobHandler>()
                .defaultConsumerCount(2)
                .maxAttempts(3)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<CreateBulkProductImportRunOverviewJob>()
                .queueName("create-bulk-product-import-run-overview-xlsx")
                .jobPriority(JobPriority.EXTRA_LOW)
                .handlerClass<CreateBulkProductImportRunOverviewJobHandler>()
                .maxAttempts(3)
                .defaultConsumerCount(5)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<BrandCatalogPartitionJob>()
                .queueName("export-async-partitioner-xlsx")
                .jobPriority(JobPriority.LOW)
                .handlerClass<BrandCatalogPartitionJobHandler>()
                .defaultConsumerCount(5)
                .maxAttempts(3)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig
                .builder<LinesheetMapperExecutionJobHandler.Job>()
                .queueName("linesheet-mapper-execution")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<LinesheetMapperExecutionJobHandler>()
                .maxAttempts(3)
                .defaultConsumerCount(5)
                .buildModule(),
        )

        install(
            object : ActionScopedProviderModule() {
                override fun configureProviders() {
                    bindProvider(
                        type = object : TypeLiteral<BrandCatalogCurrency>() {},
                        providerType = BrandCatalogCurrencyProvider::class,
                    )

                    bindProvider(
                        type = object : TypeLiteral<BrandMeasurementUnitSystem.CurrentBrandMeasurementUnitSystem>() {},
                        providerType = ActionScopedCurrentBrandMeasurementUnitSystemProvider::class,
                    )

                    bindProvider(
                        type = object : TypeLiteral<Optional<ManuallySetBrandTokenForBulkUpload>>() {},
                        providerType = ActionScopedManuallySetBrandTokenForBulkUploadProvider::class,
                    )
                }
            },
        )

        bind<ProductCsvService>().to<RealProductCsvService>()
        bind<BrandBulkProductService>().to<RealBrandBulkProductService>()
        bind<ShopPreferencesFetcher>().to<CatalogsShopPreferencesFetcher>()
        bind<FileNameGenerator>().to<RealFileNameGenerator>()

        install(FactoryModuleBuilder().build(InternalPrepareProductCsvImportJobHandler.Factory::class.java))
        install(FactoryModuleBuilder().build(EntityLevelBulkProductImportRunLogIterator.Factory::class.java))
        install(FactoryModuleBuilder().build(BrandCatalogIterator.Factory::class.java))
        install(FactoryModuleBuilder().build(SheetLogger.Factory::class.java))
        install(FactoryModuleBuilder().build(ProductOrOptionDataParser.Factory::class.java))

        install(WebActionModule.create<BrandBulkProductTemplatesAction>())
        install(WebActionModule.create<BrandBulkProductImportRunsAction>())
        install(WebActionModule.create<ExistsImportRunForBrandAndLinesheetTypeAction>())
        install(WebActionModule.create<GetImportRunsByTokensAction>())
        bind<ExistsImportRunForBrandAndLinesheetTypeMigratingAction>().to<ExistsImportRunForBrandAndLinesheetTypeAction>()
        bind<GetImportRunsByTokensMigratingAction>().to<GetImportRunsByTokensAction>()
        install(WebActionModule.create<BrandBulkProductDocumentsAction>())
        install(WebActionModule.create<BrandBulkProductExportsAction>())
        install(WebActionModule.create<BrandBulkProductImagesAction>())
        install(WebActionModule.create<InternalBulkExportAction>())
        install(WebActionModule.create<InternalBulkImportAction>())
        install(WebActionModule.create<AdminProductCsvAction>())
        install(WebActionModule.create<ProductBasedCollectionBulkAddProductsAction>())
        install(WebActionModule.create<ProductBasedCollectionBulkAddTemplateAction>())
        install(WebActionModule.create<ProductBasedCollectionBulkAddMatchAction>())
        install(WebActionModule.create<ProductBasedCollectionBulkAddErrorsAction>())

        install(BulkProductValidatorsModule)
        install(BulkProductCatalogBuildersModule)
        install(LinesheetMapperModule)

        install(RedisBackedDataProviderLoaderModule())
        bindSet<RedisBackedDataProvider<*, *>> {
            to<ProductTypeLegacyNameMapper>()
        }

        install(
            BatchEventConsumerModule.create<BulkProductExportChunkEventConsumer>(
                productArea = ProductArea.BULK_PRODUCT_UPLOAD,
            ),
        )

        install(
            BatchEventConsumerModule.create<
                BatchReplicatedExposedEntityEventConsumer<
                    DbCatalogsBulkProductImportRun,
                    BulkProductImportRunMigratingEvent,
                    BULK_PRODUCT_IMPORT_RUN,
                    >,
                >(
                productArea = ProductArea.BULK_PRODUCT_UPLOAD,
            ),
        )
        install(
            BatchEventConsumerModule.create<ProductCsvImportJobStatusEventConsumer>(
                productArea = ProductArea.BULK_PRODUCT_UPLOAD,
            ),
        )
        install(
            BatchEventConsumerModule.create<ProductCsvImportJobEventConsumer>(
                productArea = ProductArea.BULK_PRODUCT_UPLOAD,
            ),
        )
        install(
            BatchEventConsumerModule.create<ProductCsvErrorEventConsumer>(
                productArea = ProductArea.BULK_PRODUCT_UPLOAD,
            ),
        )
        install(
            BatchEventConsumerModule.create<BulkProductImportRunOverviewEventConsumer>(
                productArea = ProductArea.BULK_PRODUCT_UPLOAD,
            ),
        )
        install(
            BatchEventConsumerModule.create<BulkProductImportRunLogEventConsumer>(
                productArea = ProductArea.BULK_PRODUCT_UPLOAD,
            ),
        )
    }

    @Singleton
    @Provides
    @Named("catalog-products-batch-size")
    internal fun catalogProductsBatchSize(env: Env): Int = if (env.isTest) 1 else 100
}
