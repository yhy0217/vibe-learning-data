package com.faire.fulfillment.jobs

import com.faire.common.Randoms
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.fulfillment.jobs.FulfillmentBackfillInboundShipmentsJob
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentIngestor
import com.faire.shipping.fulfillment.service.FulfillmentVendorClientException
import com.faire.shipping.fulfillment.service.RateLimitedRetryScheduler
import com.faire.shipping.fulfillment.service.shipbob.FulfillmentInboundShipmentPageLister
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentBackfillInboundShipmentsJobHandler @Inject constructor(
    private val fulfillmentInboundShipmentIngestor: FulfillmentInboundShipmentIngestor,
    private val fulfillmentInboundShipmentPageLister: FulfillmentInboundShipmentPageLister,
    private val randoms: Randoms,
) : JobHandler<FulfillmentBackfillInboundShipmentsJob> {
    override fun handle(job: FulfillmentBackfillInboundShipmentsJob): JobRun {
        val inboundShipmentPage = try {
            fulfillmentInboundShipmentPageLister.listPageOrNull(brandToken = job.brandToken, page = job.page)
        } catch (e: FulfillmentVendorClientException.RateLimited) {
            return RateLimitedRetryScheduler.deferRetry(e, randoms)
        }
        if (inboundShipmentPage == null) {
            return JobRun.skip("no valid auth for brand ${job.brandToken.id}")
        }

        val inboundShipments = inboundShipmentPage.inboundShipments
        if (inboundShipments.isEmpty()) {
            return JobRun.done()
        }

        try {
            fulfillmentInboundShipmentIngestor.fetchContainersAndCreateOrUpdate(
                brandToken = job.brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                inboundShipments = inboundShipments,
            )
        } catch (e: FulfillmentVendorClientException.RateLimited) {
            return RateLimitedRetryScheduler.deferRetry(e, randoms)
        }

        return JobRun.done()
    }
}
