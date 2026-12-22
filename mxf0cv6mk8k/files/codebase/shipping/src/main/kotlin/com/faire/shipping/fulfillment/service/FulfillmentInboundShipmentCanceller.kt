package com.faire.shipping.fulfillment.service

import com.faire.api.ApiException
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.localization.StringTranslator
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipmentStatusChange
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentContainerQueries
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentQueries
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.PersistenceException

private val logger = Logger.getLogger(ProductArea.FULFILLMENT_INBOUND)

@Singleton
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentCanceller @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val fulfillmentVendorClient: FulfillmentVendorClient,
    private val fulfillmentInboundShipmentIngestor: FulfillmentInboundShipmentIngestor,
    private val dbFulfillmentInboundShipmentStatusChangeFactory: DbFulfillmentInboundShipmentStatusChange.Factory,
    private val clock: Clock,
    private val stringTranslator: StringTranslator,
) {
    fun cancel(brandToken: Token<BRAND>, inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>) {
        val cancellableInboundShipment = findCancellable(brandToken, inboundShipmentToken) ?: return
        val vendorId = cancellableInboundShipment.vendorId

        val cancelledInboundShipment = try {
            fulfillmentVendorClient.cancelInboundShipment(brandToken, vendorId)
        } catch (e: FulfillmentVendorClientException.InboundShipmentCancelRejected) {
            val refreshedInboundShipment = refreshFromVendor(brandToken, inboundShipmentToken, cancellableInboundShipment)
            val cancelIssue = e.cancelIssue ?: if (
                refreshedInboundShipment == null || refreshedInboundShipment.status == Status.AWAITING
            ) {
                FulfillmentInboundShipmentCancelIssue.CONTACT_SUPPORT
            } else {
                FulfillmentInboundShipmentCancelIssue.NO_LONGER_CANCELLABLE
            }
            logger.warn(
                message = "Vendor rejected the inbound shipment cancel",
                metadata = shipmentMetadata(brandToken, inboundShipmentToken, vendorId) +
                    CustomLogDetails.metadata(
                        "vendorStatus" to refreshedInboundShipment?.vendorStatus.orEmpty(),
                        "cancelIssue" to cancelIssue.name,
                    ),
                throwable = e,
            )
            throw cancelConflict(
                message = "Vendor rejected the inbound shipment cancel with $cancelIssue",
                cancelIssue = cancelIssue,
            )
        } catch (_: FulfillmentVendorClientException.RateLimited) {
            throw ApiException.serviceUnavailable("Too many requests to the fulfillment partner, try again in a minute")
        } catch (e: FulfillmentVendorClientException.TemporarilyUnavailable) {
            logger.warn(
                message = "Vendor was temporarily unavailable for the inbound shipment cancel",
                metadata = shipmentMetadata(brandToken, inboundShipmentToken, vendorId),
                throwable = e,
            )
            throw ApiException.serviceUnavailable("The fulfillment partner is unavailable, try again in a minute")
        }

        markCancelledIfAwaiting(brandToken, inboundShipmentToken, cancelledInboundShipment)
    }

    private fun findCancellable(
        brandToken: Token<BRAND>,
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
    ): CancellableInboundShipment? = transactor.callPrimaryReadOnly { session ->
        val dbInboundShipment = FulfillmentInboundShipmentQueries.singleOrNullByTokenAndBrand(
            session = session,
            inboundShipmentToken = inboundShipmentToken,
            brandToken = brandToken,
        ) ?: throw ApiException.notFound(inboundShipmentToken, "Inbound shipment not found")
        if (dbInboundShipment.status == Status.CANCELLED) {
            return@callPrimaryReadOnly null
        }

        if (dbInboundShipment.status == Status.SUBMITTED) {
            throw cancelConflict(
                message = "Inbound shipment is still being submitted to the vendor and can't be cancelled yet",
                cancelIssue = FulfillmentInboundShipmentCancelIssue.SUBMISSION_IN_PROGRESS,
            )
        }

        if (dbInboundShipment.status != Status.AWAITING) {
            throw cancelConflict(
                message = "Inbound shipment is ${dbInboundShipment.status} and can't be cancelled",
                cancelIssue = FulfillmentInboundShipmentCancelIssue.NO_LONGER_CANCELLABLE,
            )
        }
        val vendorId = checkNotNull(dbInboundShipment.vendorId) {
            "Awaiting inbound shipment $inboundShipmentToken has no vendor id"
        }
        CancellableInboundShipment(vendorId = vendorId, fulfillmentVendor = dbInboundShipment.fulfillmentVendor)
    }

    private fun markCancelledIfAwaiting(
        brandToken: Token<BRAND>,
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        cancelledInboundShipment: FulfillmentInboundShipmentResponse,
    ) = transactor.callPrimary { session ->
        val dbInboundShipment = FulfillmentInboundShipmentQueries.singleOrNullByTokenAndBrandForUpdate(
            session = session,
            inboundShipmentToken = inboundShipmentToken,
            brandToken = brandToken,
        ) ?: return@callPrimary
        if (dbInboundShipment.status == Status.CANCELLED) {
            return@callPrimary
        }
        if (dbInboundShipment.status != Status.AWAITING) {
            logger.warn(
                message = "Inbound shipment left AWAITING before its vendor cancel was recorded",
                metadata = shipmentMetadata(brandToken, inboundShipmentToken, cancelledInboundShipment.vendorId) +
                    CustomLogDetails.metadata("status" to dbInboundShipment.status.name),
            )
            return@callPrimary
        }

        dbInboundShipment.markCancelled(
            vendorStatus = cancelledInboundShipment.vendorStatus,
            cancelledAt = cancelledInboundShipment.cancelledAt ?: clock.currentDateTime(),
            vendorLastUpdatedAt = cancelledInboundShipment.vendorLastUpdatedAt,
        )
        FulfillmentInboundShipmentContainerQueries.findByInboundShipmentToken(session, inboundShipmentToken)
            .forEach { dbContainer ->
                dbContainer.markCancelled(vendorStatus = cancelledInboundShipment.vendorStatus)
                session.update(dbContainer)
            }
        dbFulfillmentInboundShipmentStatusChangeFactory.create(
            session = session,
            inboundShipmentToken = inboundShipmentToken,
            fromStatus = Status.AWAITING,
            toStatus = Status.CANCELLED,
            recordedAt = clock.currentInstant(),
            vendorStatus = cancelledInboundShipment.vendorStatus,
        )
        session.update(dbInboundShipment)
    }

    private fun refreshFromVendor(
        brandToken: Token<BRAND>,
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        cancellableInboundShipment: CancellableInboundShipment,
    ): FulfillmentInboundShipmentResponse? {
        return try {
            val fetchResult = fulfillmentVendorClient.fetchInboundShipment(
                brandToken,
                cancellableInboundShipment.vendorId,
            )
            fulfillmentInboundShipmentIngestor.createOrUpdate(
                brandToken = brandToken,
                fulfillmentVendor = cancellableInboundShipment.fulfillmentVendor,
                inboundShipment = fetchResult.inboundShipment,
                vendorContainers = fetchResult.containers,
            )
            fetchResult.inboundShipment
        } catch (e: FulfillmentVendorClientException) {
            logRefreshFailed(brandToken, inboundShipmentToken, cancellableInboundShipment.vendorId, e)
            null
        } catch (e: IllegalStateException) {
            logRefreshFailed(brandToken, inboundShipmentToken, cancellableInboundShipment.vendorId, e)
            null
        } catch (e: PersistenceException) {
            logRefreshFailed(brandToken, inboundShipmentToken, cancellableInboundShipment.vendorId, e)
            null
        }
    }

    private fun cancelConflict(
        message: String,
        cancelIssue: FulfillmentInboundShipmentCancelIssue,
    ): ApiException = ApiException.conflict(
        message = message,
        localizedMessage = stringTranslator.get(cancelIssue.localizationKey),
    )

    private fun logRefreshFailed(
        brandToken: Token<BRAND>,
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        vendorId: String,
        cause: RuntimeException,
    ) {
        logger.warn(
            message = "Could not refresh an inbound shipment from the vendor after its cancel was rejected",
            metadata = shipmentMetadata(brandToken, inboundShipmentToken, vendorId),
            throwable = cause,
        )
    }

    private fun shipmentMetadata(
        brandToken: Token<BRAND>,
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        vendorId: String,
    ): Map<String, Any> = mapOf(LogMetadataKeys.BRAND_TOKEN to brandToken.id) + CustomLogDetails.metadata(
        "inboundShipmentToken" to inboundShipmentToken.id,
        "externalId" to vendorId,
    )

    private data class CancellableInboundShipment(
        val vendorId: String,
        val fulfillmentVendor: FulfillmentVendor,
    )
}
