package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_CENTER
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import com.faire.proto.shipping.InboundShipmentCreatedVia.CreatedVia
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipment
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentQueries
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private val logger = Logger.getLogger(ProductArea.FULFILLMENT_INBOUND)

internal data class FulfillmentInboundShipmentCreateOrUpdateResult(
    val inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
    val vendorFieldsWritten: Boolean,
)

@Singleton
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentWriter @Inject constructor(
    private val dbFulfillmentInboundShipmentFactory: DbFulfillmentInboundShipment.Factory,
) {
    fun createOrUpdate(
        session: WriteSession,
        brandToken: Token<BRAND>,
        fulfillmentVendor: FulfillmentVendor,
        inboundShipment: FulfillmentInboundShipmentResponse,
        fulfillmentCenterToken: Token<FULFILLMENT_CENTER>?,
        lastSyncedAt: DateTime,
    ): FulfillmentInboundShipmentCreateOrUpdateResult {
        val dbExistingInboundShipment = FulfillmentInboundShipmentQueries.singleOrNullByVendorAndVendorId(
            session = session,
            fulfillmentVendor = fulfillmentVendor,
            vendorId = inboundShipment.vendorId,
        )

        if (dbExistingInboundShipment != null && dbExistingInboundShipment.brandToken != brandToken) {
            logger.error(
                message = "Skipping inbound shipment write because brand token does not match the existing row",
                metadata = mapOf(
                    "inboundShipmentToken" to dbExistingInboundShipment.token,
                    "externalId" to inboundShipment.vendorId,
                    "existingBrandToken" to dbExistingInboundShipment.brandToken,
                    "incomingBrandToken" to brandToken,
                ),
            )
            return FulfillmentInboundShipmentCreateOrUpdateResult(
                inboundShipmentToken = dbExistingInboundShipment.token,
                vendorFieldsWritten = false,
            )
        }

        val dbInboundShipment = dbExistingInboundShipment ?: dbFulfillmentInboundShipmentFactory.create(
            session = session,
            brandToken = brandToken,
            fulfillmentVendor = fulfillmentVendor,
            status = inboundShipment.status,
            packageType = inboundShipment.packageType,
            packagingStrategy = inboundShipment.packagingStrategy,
            createdVia = CreatedVia.VENDOR_PORTAL,
            fulfillmentCenterToken = fulfillmentCenterToken,
            vendorId = inboundShipment.vendorId,
            vendorStatus = inboundShipment.vendorStatus,
            expectedArrivalDate = inboundShipment.expectedArrivalDate,
            purchaseOrderNumber = inboundShipment.purchaseOrderNumber,
            boxLabelsUri = inboundShipment.boxLabelsUri,
            createdAt = inboundShipment.vendorInsertedAt,
        )

        val incomingStatusIsApplicable = canApplyIncomingStatus(
            existingStatus = dbInboundShipment.status,
            incomingStatus = inboundShipment.status,
        )
        val vendorFieldsWritten = vendorGetIsNotStale(
            incomingVendorLastUpdatedAt = inboundShipment.vendorLastUpdatedAt,
            existingVendorLastUpdatedAt = dbInboundShipment.vendorLastUpdatedAt,
        ) && incomingStatusIsApplicable

        if (dbExistingInboundShipment != null && !incomingStatusIsApplicable) {
            logger.warn(
                message = "Skipping inbound shipment vendor fields because incoming status is STATUS_UNKNOWN",
                metadata = mapOf(
                    "inboundShipmentToken" to dbInboundShipment.token,
                    "externalId" to inboundShipment.vendorId,
                    "existingStatus" to dbInboundShipment.status,
                    "incomingStatus" to inboundShipment.status,
                ),
            )
        }

        if (vendorFieldsWritten) {
            val submittedAt = when (dbInboundShipment.createdVia) {
                CreatedVia.BRAND_PORTAL -> dbInboundShipment.submittedAt
                CreatedVia.VENDOR_PORTAL, CreatedVia.CREATED_VIA_UNKNOWN -> inboundShipment.vendorInsertedAt
            }
            dbInboundShipment.setVendorFields(
                status = inboundShipment.status,
                vendorStatus = inboundShipment.vendorStatus,
                packageType = inboundShipment.packageType,
                packagingStrategy = inboundShipment.packagingStrategy,
                expectedArrivalDate = inboundShipment.expectedArrivalDate ?: dbInboundShipment.expectedArrivalDate,
                purchaseOrderNumber = inboundShipment.purchaseOrderNumber ?: dbInboundShipment.purchaseOrderNumber,
                boxLabelsUri = inboundShipment.boxLabelsUri ?: dbInboundShipment.boxLabelsUri,
                submittedAt = submittedAt,
                arrivedAt = inboundShipment.arrivedAt ?: dbInboundShipment.arrivedAt,
                receivingStartedAt = inboundShipment.receivingStartedAt ?: dbInboundShipment.receivingStartedAt,
                completedAt = inboundShipment.completedAt ?: dbInboundShipment.completedAt,
                cancelledAt = inboundShipment.cancelledAt ?: dbInboundShipment.cancelledAt,
                vendorLastUpdatedAt = inboundShipment.vendorLastUpdatedAt,
                fulfillmentCenterToken = fulfillmentCenterToken ?: dbInboundShipment.fulfillmentCenterToken,
            )
        }
        dbInboundShipment.markLastSyncedAt(lastSyncedAt)
        session.update(dbInboundShipment)

        return FulfillmentInboundShipmentCreateOrUpdateResult(
            inboundShipmentToken = dbInboundShipment.token,
            vendorFieldsWritten = vendorFieldsWritten,
        )
    }

    private fun vendorGetIsNotStale(
        incomingVendorLastUpdatedAt: DateTime,
        existingVendorLastUpdatedAt: DateTime?,
    ): Boolean =
        existingVendorLastUpdatedAt == null || !incomingVendorLastUpdatedAt.isBefore(existingVendorLastUpdatedAt)

    private fun canApplyIncomingStatus(existingStatus: Status, incomingStatus: Status): Boolean =
        incomingStatus != Status.STATUS_UNKNOWN || existingStatus == Status.STATUS_UNKNOWN
}
