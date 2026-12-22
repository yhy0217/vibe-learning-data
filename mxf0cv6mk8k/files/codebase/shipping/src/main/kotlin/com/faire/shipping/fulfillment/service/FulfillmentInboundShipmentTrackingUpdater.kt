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
import com.faire.localization.StringTranslator
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentContainerQueries
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.FULFILLMENT_INBOUND)

@Singleton
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentTrackingUpdater @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val fulfillmentVendorClient: FulfillmentVendorClient,
    private val stringTranslator: StringTranslator,
) {
    fun update(
        brandToken: Token<BRAND>,
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        trackingUpdate: FulfillmentInboundShipmentTrackingUpdate,
    ) {
        val vendorTrackingUpdate = transactor.callPrimaryReadOnly { session ->
            toVendorTrackingUpdate(session, brandToken, inboundShipmentToken, trackingUpdate)
        }

        try {
            fulfillmentVendorClient.updateInboundShipmentTracking(
                brandToken = brandToken,
                vendorId = vendorTrackingUpdate.vendorId,
                request = vendorTrackingUpdate.request,
            )
        } catch (e: FulfillmentVendorClientException.InboundShipmentTrackingRejected) {
            throw toApiException(
                rejected = e,
                metadata = shipmentMetadata(brandToken, inboundShipmentToken, vendorTrackingUpdate.vendorId),
            )
        } catch (_: FulfillmentVendorClientException.RateLimited) {
            throw ApiException.serviceUnavailable("Too many requests to the fulfillment partner, try again in a minute")
        } catch (e: FulfillmentVendorClientException.TemporarilyUnavailable) {
            logger.warn(
                message = "ShipBob could not take an inbound shipment tracking update right now",
                metadata = shipmentMetadata(brandToken, inboundShipmentToken, vendorTrackingUpdate.vendorId),
                throwable = e,
            )
            throw ApiException.serviceUnavailable(
                "The fulfillment partner is having trouble right now, try again in a few minutes",
            )
        }

        saveTracking(inboundShipmentToken, trackingUpdate)
    }

    private fun toApiException(
        rejected: FulfillmentVendorClientException.InboundShipmentTrackingRejected,
        metadata: Map<String, Any>,
    ): ApiException {
        if (rejected.trackingIssue == null) {
            logger.error(
                message = "ShipBob rejected an inbound shipment tracking update for an unrecognized reason",
                metadata = metadata + CustomLogDetails.metadata("vendorError" to rejected.message),
            )
        }
        val trackingIssue = rejected.trackingIssue ?: FulfillmentInboundShipmentTrackingIssue.UPDATE_FAILED
        return trackingConflict(message = "Vendor rejected the tracking update with $trackingIssue", trackingIssue = trackingIssue)
    }

    private fun toVendorTrackingUpdate(
        session: ReadSession,
        brandToken: Token<BRAND>,
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        trackingUpdate: FulfillmentInboundShipmentTrackingUpdate,
    ): VendorTrackingUpdate {
        val dbInboundShipment = FulfillmentInboundShipmentQueries.singleOrNullByTokenAndBrand(
            session = session,
            inboundShipmentToken = inboundShipmentToken,
            brandToken = brandToken,
        ) ?: throw ApiException.notFound(inboundShipmentToken, "Inbound shipment not found")
        if (dbInboundShipment.status == Status.SUBMITTED) {
            throw trackingConflict(
                message = "Inbound shipment is still being submitted to the vendor and its tracking can't be updated yet",
                trackingIssue = FulfillmentInboundShipmentTrackingIssue.SUBMISSION_IN_PROGRESS,
            )
        }
        if (!dbInboundShipment.isTrackingUpdatable) {
            throw trackingConflict(
                message = "Inbound shipment is ${dbInboundShipment.status} and its tracking can't be updated",
                trackingIssue = FulfillmentInboundShipmentTrackingIssue.NOT_EDITABLE,
            )
        }
        val vendorId = dbInboundShipment.vendorId ?: throw trackingConflict(
            message = "Inbound shipment has not been accepted by the fulfillment partner yet",
            trackingIssue = FulfillmentInboundShipmentTrackingIssue.SUBMISSION_IN_PROGRESS,
        )

        val dbContainersByToken = FulfillmentInboundShipmentContainerQueries
            .findByInboundShipmentToken(session, inboundShipmentToken)
            .associateBy { it.token }
        val requestedTrackingCodesByToken = trackingUpdate.containers.associate { container ->
            if (container.inboundShipmentContainerToken !in dbContainersByToken) {
                throw ApiException.badRequest(
                    "Container ${container.inboundShipmentContainerToken.id} is not part of this inbound shipment",
                )
            }
            container.inboundShipmentContainerToken to container.trackingCode
        }
        val trackingCodesAfterUpdate = dbContainersByToken.mapNotNull { (containerToken, dbContainer) ->
            requestedTrackingCodesByToken[containerToken] ?: dbContainer.trackingCode
        }
        val repeatedTrackingCode = requestedTrackingCodesByToken.values.firstOrNull { requestedTrackingCode ->
            trackingCodesAfterUpdate.count { it == requestedTrackingCode } > 1
        }
        if (repeatedTrackingCode != null) {
            throw trackingConflict(
                message = "Tracking number $repeatedTrackingCode is on more than one container",
                trackingIssue = FulfillmentInboundShipmentTrackingIssue.DUPLICATE_TRACKING_NUMBER,
            )
        }

        return VendorTrackingUpdate(
            vendorId = vendorId,
            request = FulfillmentInboundShipmentTrackingRequestBuilder.build(
                session = session,
                carrierName = trackingUpdate.carrierName,
                dbContainers = dbContainersByToken.values,
                requestedTrackingCodesByToken = requestedTrackingCodesByToken,
            ),
        )
    }

    private fun saveTracking(
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        trackingUpdate: FulfillmentInboundShipmentTrackingUpdate,
    ) {
        val requestedTrackingCodesByToken = trackingUpdate.containers.associate {
            it.inboundShipmentContainerToken to it.trackingCode
        }
        transactor.callPrimary { session ->
            FulfillmentInboundShipmentContainerQueries
                .findByInboundShipmentToken(session, inboundShipmentToken)
                .forEach { dbContainer ->
                    dbContainer.updateTracking(
                        carrier = trackingUpdate.carrierName,
                        trackingCode = requestedTrackingCodesByToken[dbContainer.token] ?: dbContainer.trackingCode,
                    )
                    session.update(dbContainer)
                }
        }
    }

    private fun trackingConflict(
        message: String,
        trackingIssue: FulfillmentInboundShipmentTrackingIssue,
    ): ApiException = ApiException.conflict(
        message = message,
        localizedMessage = stringTranslator.get(trackingIssue.localizationKey),
    )

    private fun shipmentMetadata(
        brandToken: Token<BRAND>,
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        vendorId: String,
    ): Map<String, Any> = mapOf(LogMetadataKeys.BRAND_TOKEN to brandToken.id) + CustomLogDetails.metadata(
        "inboundShipmentToken" to inboundShipmentToken.id,
        "externalId" to vendorId,
    )

    private data class VendorTrackingUpdate(
        val vendorId: String,
        val request: FulfillmentUpdateInboundShipmentTrackingRequest,
    )
}
