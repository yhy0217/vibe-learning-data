package com.faire.shipping.fulfillment

import com.faire.address.AddressClientModule
import com.faire.catalogs.client.CatalogsServiceClientModule
import com.faire.catalogs.products.inventory.CatalogsServiceRPCInventoryClientModule
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import com.faire.fulfillment.backfills.FulfillmentBackfillsModule
import com.faire.fulfillment.events.ProductCollectionEventConsumer
import com.faire.fulfillment.events.ProductEventConsumer
import com.faire.fulfillment.events.ProductOptionEventConsumer
import com.faire.fulfillment.events.ProductOptionFulfillmentPreferencesEventConsumer
import com.faire.fulfillment.jobs.FulfillmentBackfillInboundShipmentsJobHandler
import com.faire.fulfillment.jobs.FulfillmentEnqueueBackfillInboundShipmentsJobHandler
import com.faire.fulfillment.jobs.FulfillmentEnqueuePushProductsJobHandler
import com.faire.fulfillment.jobs.FulfillmentPollInboundShipmentsJobHandler
import com.faire.fulfillment.jobs.FulfillmentPushProductsJobHandler
import com.faire.fulfillment.jobs.FulfillmentRefreshCredentialsJobHandler
import com.faire.fulfillment.jobs.FulfillmentResyncBrandProductsJobHandler
import com.faire.fulfillment.jobs.FulfillmentSyncBrandCaseMeasurementsJobHandler
import com.faire.fulfillment.jobs.FulfillmentSyncBundleInventoryJobHandler
import com.faire.fulfillment.jobs.FulfillmentSyncInventoryJobHandler
import com.faire.fulfillment.jobs.FulfillmentSyncInventoryPageJobHandler
import com.faire.fulfillment.jobs.FulfillmentSyncPrepackInventoryJobHandler
import com.faire.fulfillment.jobs.FulfillmentSyncProductPrepacksJobHandler
import com.faire.fulfillment.jobs.FulfillmentUpdateProductCaseMeasurementsJobHandler
import com.faire.fulfillment.jobs.InboundShipmentSubmitJobHandler
import com.faire.fulfillment.jobs.PushFulfillmentRequestToVendorJobHandler
import com.faire.products.inventory.CoreProductInventoryIdempotenceModule
import com.faire.shipping.fulfillment.jobs.FulfillmentBackfillInboundShipmentsJob
import com.faire.shipping.fulfillment.jobs.FulfillmentEnqueueBackfillInboundShipmentsJob
import com.faire.shipping.fulfillment.jobs.FulfillmentEnqueuePushProductsJob
import com.faire.shipping.fulfillment.jobs.FulfillmentPollInboundShipmentsJob
import com.faire.shipping.fulfillment.jobs.FulfillmentPushProductsJob
import com.faire.shipping.fulfillment.jobs.FulfillmentRefreshCredentialsJob
import com.faire.shipping.fulfillment.jobs.FulfillmentResyncBrandProductsJob
import com.faire.shipping.fulfillment.jobs.FulfillmentSyncBrandCaseMeasurementsJob
import com.faire.shipping.fulfillment.jobs.FulfillmentSyncBundleInventoryJob
import com.faire.shipping.fulfillment.jobs.FulfillmentSyncInventoryJob
import com.faire.shipping.fulfillment.jobs.FulfillmentSyncInventoryPageJob
import com.faire.shipping.fulfillment.jobs.FulfillmentSyncPrepackInventoryJob
import com.faire.shipping.fulfillment.jobs.FulfillmentSyncProductPrepacksJob
import com.faire.shipping.fulfillment.jobs.FulfillmentUpdateProductCaseMeasurementsJob
import com.faire.shipping.fulfillment.jobs.InboundShipmentSubmitJob
import com.faire.shipping.fulfillment.jobs.PushFulfillmentRequestToVendorJob
import com.faire.shipping.fulfillment.persistence.cache.FbfBrandReplicationCacheHibernateModule
import com.faire.shipping.fulfillment.task.FulfillmentPollInboundShipmentsTask
import com.faire.shipping.fulfillment.task.FulfillmentRefreshCredentialsTask
import com.faire.shipping.fulfillment.task.FulfillmentSyncBundleInventoryTask
import com.faire.shipping.fulfillment.task.FulfillmentSyncCaseMeasurementsTask
import com.faire.shipping.fulfillment.task.FulfillmentSyncInventoryTask
import com.faire.shipping.fulfillment.task.PushFulfillmentRequestsToVendorTask
import com.faire.shipping.fulfillment.task.SeedShipbobReceivingFulfillmentCentersTask
import com.faire.shipping.fulfillment.task.ShipbobReconcileExceptionOrdersTask
import com.faire.shipping.fulfillment.task.ShipbobReconcileStuckOrdersTask
import com.faire.shipping.fulfillment.task.ShipbobShipmentPushSweeperTask
import com.faire.tasks.RecoveryMethod
import com.faire.tasks.TaskConfiguration
import java.time.Duration

internal object FulfillmentModule : KAbstractModule() {
    override fun configure() {
        install(AddressClientModule)
        install(CatalogsServiceClientModule)
        install(CatalogsServiceRPCInventoryClientModule)
        install(CoreProductInventoryIdempotenceModule)

        install(BatchEventConsumerModule.create<ProductEventConsumer>())
        install(BatchEventConsumerModule.create<ProductOptionEventConsumer>())
        install(BatchEventConsumerModule.create<ProductOptionFulfillmentPreferencesEventConsumer>())
        install(BatchEventConsumerModule.create<ProductCollectionEventConsumer>())

        install(FulfillmentBackfillsModule)
        install(FbfBrandReplicationCacheHibernateModule)

        install(
            AmazonSqsQueueConfig.builder<FulfillmentEnqueuePushProductsJob>()
                .queueName("fulfillment-enqueue-push-products")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<FulfillmentEnqueuePushProductsJobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig.builder<FulfillmentPushProductsJob>()
                .queueName("fulfillment-push-products")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<FulfillmentPushProductsJobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig.builder<FulfillmentSyncProductPrepacksJob>()
                .queueName("fulfillment-sync-product-prepacks")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<FulfillmentSyncProductPrepacksJobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig.builder<FulfillmentResyncBrandProductsJob>()
                .queueName("fulfillment-resync-brand-products")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<FulfillmentResyncBrandProductsJobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig.builder<FulfillmentEnqueueBackfillInboundShipmentsJob>()
                .queueName("fulfillment-enqueue-backfill-inbound-shipments")
                .jobPriority(JobPriority.LOW)
                .handlerClass<FulfillmentEnqueueBackfillInboundShipmentsJobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig.builder<FulfillmentBackfillInboundShipmentsJob>()
                .queueName("fulfillment-backfill-inbound-shipments")
                .jobPriority(JobPriority.LOW)
                .handlerClass<FulfillmentBackfillInboundShipmentsJobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig.builder<FulfillmentPollInboundShipmentsJob>()
                .queueName("fulfillment-poll-inbound-shipments")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<FulfillmentPollInboundShipmentsJobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig.builder<InboundShipmentSubmitJob>()
                .queueName("fulfillment-inbound-shipment-submissions")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<InboundShipmentSubmitJobHandler>()
                .buildModule(),
        )

        install(
            TaskConfiguration.builder<FulfillmentPollInboundShipmentsTask>()
                .withFixedRate(Duration.ofHours(4))
                .maxTimeSinceLastSuccessfulRun(Duration.ofHours(8))
                .recoveryMethod(RecoveryMethod.NEXT_SCHEDULED_RUN)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig.builder<FulfillmentRefreshCredentialsJob>()
                .queueName("fulfillment-refresh-credentials")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<FulfillmentRefreshCredentialsJobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig.builder<PushFulfillmentRequestToVendorJob>()
                .queueName("fulfillment-requests-push-to-vendor")
                .handlerClass<PushFulfillmentRequestToVendorJobHandler>()
                .jobPriority(JobPriority.NORMAL)
                .consumersPerWorker(1)
                .messageRetentionPeriod(Duration.ofDays(1))
                .buildModule(),
        )

        install(
            TaskConfiguration.builder<PushFulfillmentRequestsToVendorTask>()
                .withFixedRate(Duration.ofMinutes(15))
                .maxTimeSinceLastSuccessfulRun(Duration.ofHours(1))
                .recoveryMethod(RecoveryMethod.NEXT_SCHEDULED_RUN)
                .buildModule(),
        )

        install(
            TaskConfiguration.builder<FulfillmentRefreshCredentialsTask>()
                .withFixedRate(Duration.ofHours(12))
                .maxTimeSinceLastSuccessfulRun(Duration.ofHours(24))
                .recoveryMethod(RecoveryMethod.NEXT_SCHEDULED_RUN)
                .buildModule(),
        )

        install(
            TaskConfiguration.builder<SeedShipbobReceivingFulfillmentCentersTask>()
                .manual()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig.builder<FulfillmentSyncInventoryJob>()
                .queueName("fulfillment-sync-inventories")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<FulfillmentSyncInventoryJobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig.builder<FulfillmentSyncInventoryPageJob>()
                .queueName("fulfillment-sync-inventory-pages")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<FulfillmentSyncInventoryPageJobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig.builder<FulfillmentSyncPrepackInventoryJob>()
                .queueName("fulfillment-sync-prepack-inventories")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<FulfillmentSyncPrepackInventoryJobHandler>()
                .buildModule(),
        )

        install(
            TaskConfiguration.builder<FulfillmentSyncInventoryTask>()
                .withFixedRate(Duration.ofMinutes(30))
                .maxTimeSinceLastSuccessfulRun(Duration.ofHours(2))
                .recoveryMethod(RecoveryMethod.NEXT_SCHEDULED_RUN)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig.builder<FulfillmentSyncBundleInventoryJob>()
                .queueName("fulfillment-sync-bundle-inventories")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<FulfillmentSyncBundleInventoryJobHandler>()
                .buildModule(),
        )

        install(
            TaskConfiguration.builder<FulfillmentSyncBundleInventoryTask>()
                .withFixedRate(Duration.ofHours(1))
                .maxTimeSinceLastSuccessfulRun(Duration.ofHours(3))
                .recoveryMethod(RecoveryMethod.NEXT_SCHEDULED_RUN)
                .buildModule(),
        )

        install(
            TaskConfiguration.builder<ShipbobReconcileStuckOrdersTask>()
                .withFixedRate(Duration.ofHours(6))
                .maxTimeSinceLastSuccessfulRun(Duration.ofDays(1))
                .recoveryMethod(RecoveryMethod.NEXT_SCHEDULED_RUN)
                .buildModule(),
        )

        install(
            TaskConfiguration.builder<ShipbobReconcileExceptionOrdersTask>()
                .withFixedRate(Duration.ofMinutes(30))
                .maxTimeSinceLastSuccessfulRun(Duration.ofHours(1))
                .recoveryMethod(RecoveryMethod.NEXT_SCHEDULED_RUN)
                .buildModule(),
        )

        install(
            TaskConfiguration.builder<ShipbobShipmentPushSweeperTask>()
                .withFixedRate(Duration.ofMinutes(15))
                .maxTimeSinceLastSuccessfulRun(Duration.ofHours(1))
                .recoveryMethod(RecoveryMethod.NEXT_SCHEDULED_RUN)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig.builder<FulfillmentSyncBrandCaseMeasurementsJob>()
                .queueName("fulfillment-sync-brand-case-measurements")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<FulfillmentSyncBrandCaseMeasurementsJobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig.builder<FulfillmentUpdateProductCaseMeasurementsJob>()
                .queueName("fulfillment-update-product-case-measurements")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<FulfillmentUpdateProductCaseMeasurementsJobHandler>()
                .buildModule(),
        )

        install(
            TaskConfiguration.builder<FulfillmentSyncCaseMeasurementsTask>()
                .withFixedRate(Duration.ofHours(24))
                .maxTimeSinceLastSuccessfulRun(Duration.ofHours(48))
                .recoveryMethod(RecoveryMethod.NEXT_SCHEDULED_RUN)
                .buildModule(),
        )
    }
}
