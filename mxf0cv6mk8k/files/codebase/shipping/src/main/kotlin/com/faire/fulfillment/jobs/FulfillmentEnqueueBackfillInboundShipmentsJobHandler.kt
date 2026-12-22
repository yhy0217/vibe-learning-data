package com.faire.fulfillment.jobs

import com.faire.common.Randoms
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.fulfillment.jobs.FulfillmentBackfillInboundShipmentsJob
import com.faire.shipping.fulfillment.jobs.FulfillmentEnqueueBackfillInboundShipmentsJob
import com.faire.shipping.fulfillment.service.FulfillmentVendorClientException
import com.faire.shipping.fulfillment.service.InboundShipmentPageCountResolver
import com.faire.shipping.fulfillment.service.RateLimitedRetryScheduler
import com.faire.shipping.fulfillment.service.shipbob.FulfillmentInboundShipmentPageLister
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val FIRST_PAGE = 1

private val logger = Logger.getLogger(ProductArea.FULFILLMENT_INBOUND)

@Singleton
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentEnqueueBackfillInboundShipmentsJobHandler @Inject constructor(
    private val fulfillmentInboundShipmentPageLister: FulfillmentInboundShipmentPageLister,
    private val jobPublisher: JobPublisher,
    private val randoms: Randoms,
) : JobHandler<FulfillmentEnqueueBackfillInboundShipmentsJob> {
    override fun handle(job: FulfillmentEnqueueBackfillInboundShipmentsJob): JobRun {
        val inboundShipmentPage = try {
            fulfillmentInboundShipmentPageLister.listPageOrNull(brandToken = job.brandToken, page = FIRST_PAGE)
        } catch (e: FulfillmentVendorClientException.RateLimited) {
            return RateLimitedRetryScheduler.deferRetry(e, randoms)
        }
        if (inboundShipmentPage == null) {
            logger.warn(
                message = "Skipping inbound shipment backfill because the brand no longer has valid auth",
                metadata = mapOf("brandToken" to job.brandToken.id),
            )
            return JobRun.skip("no valid auth for brand ${job.brandToken.id}")
        }
        if (inboundShipmentPage.inboundShipments.isEmpty()) {
            return JobRun.done()
        }

        val lastPage = InboundShipmentPageCountResolver.resolveLastPage(brandToken = job.brandToken, firstPage = inboundShipmentPage)
        jobPublisher.publishInBatch(
            (FIRST_PAGE..lastPage).map { page ->
                FulfillmentBackfillInboundShipmentsJob(brandToken = job.brandToken, page = page)
            },
        )
        logger.info(
            message = "Published inbound shipment backfill page jobs",
            metadata = buildMap {
                put("brandToken", job.brandToken.id)
                put("lastPage", lastPage)
                put("pageSize", inboundShipmentPage.pageSize)
                inboundShipmentPage.totalPages?.let { put("totalPages", it) }
                inboundShipmentPage.totalCount?.let { put("totalCount", it) }
            },
        )
        return JobRun.done()
    }
}
