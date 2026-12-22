package com.faire.shipping

import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.misk.inject.KAbstractModule
import com.faire.shipments.documents.ShipmentDocumentBatchUploadJobHandlerV2
import com.faire.shipments.documents.ShipmentDocumentBatchUploadJobV2
import com.faire.shipments.documents.ShipmentDocumentCreateJob
import com.faire.shipments.documents.ShipmentDocumentCreateJobHandler
import com.faire.shipments.guaranteed_dtf.UpfrontDtfBrandEligibilityIngestJobHandler
import com.faire.shipments.jobs.UpdateOrderShipmentJob
import com.faire.shipments.jobs.update_shipments.ShipmentTrackingUpdateJob
import com.faire.shipments.jobs.update_shipments.ShippingShipmentTrackingUpdateJobHandler
import com.faire.shipments.modules.ShippingUpsSftpJobsModule
import com.faire.shipping.documents.DeleteShipmentDocumentsJob
import com.faire.shipping.documents.DeleteShipmentDocumentsJobHandler
import com.faire.shipping.dtf_invoices.jobs.ShippingDtfInvoicesJobsModule
import com.faire.shipping.guaranteed_dtf.jobs.UpfrontDtfBrandEligibilityIngestJob
import com.faire.shipping.pallet_brand_eligibility.ingest.PalletShippingBrandEligibilityIngestJob
import com.faire.shipping.pallet_brand_eligibility.ingest.PalletShippingBrandEligibilityIngestJobHandler
import com.faire.shipping.shipment_refund.EasyPostRefundShipmentJob
import com.faire.shipping.shipment_refund.EasyPostRefundStatusShipmentJob
import com.faire.shipping.shipment_refund.ShipmentRefundJobHandler
import com.faire.shipping.shipment_refund.ShipmentRefundStatusJobHandler
import com.faire.shipping.shipment_tracking.UpdateOrderShipmentJobHandler
import com.faire.vendor.easypost.jobs.EasyPostTrackerEventJob
import com.faire.vendor.easypost.jobs.EasyPostTrackerEventJobHandler
import com.faire.vendor.sapient.jobs.SapientTrackerEventJob
import com.faire.vendor.sapient.jobs.SapientTrackerEventJobHandler
import java.time.Duration

object ShippingJobsModule : KAbstractModule() {
    override fun configure() {
        install(ShippingUpsSftpJobsModule)
        install(ShippingUpsLeadTnJobsModule)
        install(ShippingPickupJobsModule)
        install(ShippingDtfInvoicesJobsModule)

        install(
            AmazonSqsQueueConfig.Companion.builder<ShipmentDocumentCreateJob>()
                .queueName("shipment-document-create")
                .maximumAgeOfOldestJob(Duration.ofMinutes(10))
                .handlerClass<ShipmentDocumentCreateJobHandler>()
                .maxAttempts(3)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig.Companion.builder<ShipmentDocumentBatchUploadJobV2>()
                .queueName("shipment-document-batch-upload-v2")
                .maximumAgeOfOldestJob(Duration.ofMinutes(5))
                .handlerClass<ShipmentDocumentBatchUploadJobHandlerV2>()
                .maxAttempts(3)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig.Companion.builder<DeleteShipmentDocumentsJob>()
                .queueName("shipping-delete-shipment-documents")
                .handlerClass<DeleteShipmentDocumentsJobHandler>()
                .defaultConsumerCount(5)
                .maxAttempts(3)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig.Companion.builder<UpdateOrderShipmentJob>()
                .queueName("shipping-update-order-shipment")
                .jobPriority(JobPriority.CRITICAL)
                .handlerClass<UpdateOrderShipmentJobHandler>()
                .consumersPerWorker(2)
                .maxAttempts(3)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig.Companion.builder<EasyPostTrackerEventJob>()
                .queueName("process-easypost-tracker-events")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<EasyPostTrackerEventJobHandler>()
                .defaultConsumerCount(5)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig.Companion.builder<ShipmentTrackingUpdateJob>()
                .queueName("process-shipment-tracking-update-events")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<ShippingShipmentTrackingUpdateJobHandler>()
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig.Companion.builder<SapientTrackerEventJob>()
                .queueName("process-sapient-tracker-events")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<SapientTrackerEventJobHandler>()
                .defaultConsumerCount(5)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig.Companion.builder<EasyPostRefundShipmentJob>()
                .queueName("automated-shipment-refunds")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<ShipmentRefundJobHandler>()
                .defaultConsumerCount(5)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig.Companion.builder<EasyPostRefundStatusShipmentJob>()
                .queueName("automated-shipment-refund-status")
                .jobPriority(JobPriority.NORMAL)
                .handlerClass<ShipmentRefundStatusJobHandler>()
                .defaultConsumerCount(5)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig.Companion.builder<UpfrontDtfBrandEligibilityIngestJob>()
                .queueName("upfront-dtf-brand-eligibility-ingest")
                .jobPriority(JobPriority.CRITICAL)
                .handlerClass<UpfrontDtfBrandEligibilityIngestJobHandler>()
                .maxAttempts(3)
                .buildModule(),
        )

        install(
            AmazonSqsQueueConfig.Companion.builder<PalletShippingBrandEligibilityIngestJob>()
                .queueName("pallet-shipping-brand-eligibility-ingests")
                .jobPriority(JobPriority.CRITICAL)
                .handlerClass<PalletShippingBrandEligibilityIngestJobHandler>()
                .maxAttempts(3)
                .buildModule(),
        )
    }
}
