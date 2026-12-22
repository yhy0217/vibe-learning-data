package com.faire.fulfillment.jobs

import com.faire.common.Randoms
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shipping.fulfillment.jobs.FulfillmentPollInboundShipmentsJob
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentIngestor
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentResponse
import com.faire.shipping.fulfillment.service.FulfillmentVendorClient.Companion.PAGE_SIZE_DEFAULT
import com.faire.shipping.fulfillment.service.FulfillmentVendorClientException
import com.faire.shipping.fulfillment.service.InboundShipmentPageCountResolver
import com.faire.shipping.fulfillment.service.RateLimitedRetryScheduler
import com.faire.shipping.fulfillment.service.shipbob.FulfillmentInboundShipmentPageLister
import com.faire.shipping.fulfillment.service.shipbob.FulfillmentInboundStaleShipmentFinder
import com.faire.shipping.fulfillment.service.shipbob.InboundShipmentPollFilters
import com.faire.shipping.fulfillment.service.shipbob.ShipbobSyncSettingsResolver
import com.faire.shipping.fulfillment.service.shipbob.ShipbobSyncSettingsResolver.Companion.INBOUND_SHIPMENT_SYNC_CONFIG_TYPES
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val FIRST_PAGE = 1

private val logger = Logger.getLogger(ProductArea.FULFILLMENT_INBOUND)

@Singleton
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentPollInboundShipmentsJobHandler @Inject constructor(
    private val fulfillmentInboundShipmentPageLister: FulfillmentInboundShipmentPageLister,
    private val fulfillmentInboundShipmentIngestor: FulfillmentInboundShipmentIngestor,
    private val staleInboundShipmentFinder: FulfillmentInboundStaleShipmentFinder,
    private val shipbobSyncSettingsResolver: ShipbobSyncSettingsResolver,
    private val randoms: Randoms,
) : JobHandler<FulfillmentPollInboundShipmentsJob> {
    override fun handle(job: FulfillmentPollInboundShipmentsJob): JobRun {
        if (!shipbobSyncSettingsResolver.isSyncEnabled(job.brandToken, INBOUND_SHIPMENT_SYNC_CONFIG_TYPES)) {
            return JobRun.skip("INBOUND_SHIPMENT_SYNC not enabled for brand ${job.brandToken.id}")
        }
        return try {
            pollBrand(job.brandToken)
        } catch (e: FulfillmentVendorClientException.RateLimited) {
            RateLimitedRetryScheduler.deferRetry(e, randoms)
        }
    }

    private fun pollBrand(brandToken: Token<BRAND>): JobRun {
        val inProgressShipmentsFromShipbob = listShipmentsFromShipbob(
            brandToken = brandToken,
            vendorStatuses = InboundShipmentPollFilters.NON_TERMINAL_VENDOR_STATUSES,
        ) ?: return skipWithoutAuth(brandToken)
        ingest(brandToken = brandToken, inboundShipments = inProgressShipmentsFromShipbob)

        // A shipment that finished since the last poll run drops out of ShipBob's in-progress list, but our row
        // still says it's in progress. Refresh those rows by id; skip the ones refreshed just above.
        val possiblyFinishedIds = staleInboundShipmentFinder.findPossiblyFinishedIds(
            brandToken = brandToken,
            idsAlreadyRefreshed = inProgressShipmentsFromShipbob.mapToSet { it.vendorId },
        )
        return refreshPossiblyFinishedShipments(brandToken = brandToken, possiblyFinishedIds = possiblyFinishedIds)
    }

    private fun skipWithoutAuth(brandToken: Token<BRAND>): JobRun =
        JobRun.skip("no valid auth for brand ${brandToken.id}")

    private fun listShipmentsFromShipbob(
        brandToken: Token<BRAND>,
        vendorStatuses: List<String>? = null,
        vendorIds: List<String>? = null,
    ): List<FulfillmentInboundShipmentResponse>? {
        val firstPage = fulfillmentInboundShipmentPageLister.listPageOrNull(
            brandToken = brandToken,
            page = FIRST_PAGE,
            vendorStatuses = vendorStatuses,
            vendorIds = vendorIds,
        ) ?: return null

        val reportedPageCount = firstPage.pageCount
        val lastPage = if (vendorIds == null) {
            InboundShipmentPageCountResolver.resolveLastPage(brandToken = brandToken, firstPage = firstPage)
        } else {
            reportedPageCount ?: Math.ceilDiv(vendorIds.size, firstPage.pageSize)
        }

        val inboundShipments = firstPage.inboundShipments.toMutableList()
        var currentPage = firstPage
        for (page in (FIRST_PAGE + 1)..lastPage) {
            if (reportedPageCount == null && currentPage.inboundShipments.size < currentPage.pageSize) break

            currentPage = fulfillmentInboundShipmentPageLister.listPageOrNull(
                brandToken = brandToken,
                page = page,
                vendorStatuses = vendorStatuses,
                vendorIds = vendorIds,
            ) ?: return null
            inboundShipments += currentPage.inboundShipments
        }
        return inboundShipments
    }

    private fun refreshPossiblyFinishedShipments(
        brandToken: Token<BRAND>,
        possiblyFinishedIds: List<String>,
    ): JobRun {
        for (chunk in possiblyFinishedIds.chunked(PAGE_SIZE_DEFAULT)) {
            val shipments = listShipmentsFromShipbob(
                brandToken = brandToken,
                vendorIds = chunk,
            ) ?: return skipWithoutAuth(brandToken)

            val returnedIds = shipments.mapToSet { it.vendorId }
            for (vendorId in chunk) {
                if (vendorId !in returnedIds) {
                    logger.warn(
                        message = "Inbound poll stale inbound shipment was not returned by the vendor list",
                        metadata = CustomLogDetails.metadata(
                            "brandToken" to brandToken.id,
                            "externalId" to vendorId,
                        ),
                    )
                }
            }
            ingest(brandToken = brandToken, inboundShipments = shipments)
        }
        return JobRun.done()
    }

    private fun ingest(
        brandToken: Token<BRAND>,
        inboundShipments: List<FulfillmentInboundShipmentResponse>,
    ) {
        if (inboundShipments.isEmpty()) {
            return
        }

        fulfillmentInboundShipmentIngestor.fetchContainersAndCreateOrUpdate(
            brandToken = brandToken,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            inboundShipments = inboundShipments,
        )
    }
}
