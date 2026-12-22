package com.faire.shipping.fulfillment.service.shipbob

import com.faire.api.ApiException
import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_ORDER
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.common.TokenType.FULFILLMENT_SHIPMENT
import com.faire.common.mapNotNullToSet
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentRequestQueries
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentShipmentQueries
import com.faire.shipping.fulfillment.service.FulfillmentRequestSourceResolver
import com.faire.shipping.fulfillment.service.FulfillmentShipmentEventsService
import com.faire.shipping.fulfillment.service.FulfillmentShipmentEventsService.ShippedFulfillmentShipment
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ShipbobFulfillmentShipmentCreator @Inject constructor(
    private val fulfillmentShipmentEventsService: FulfillmentShipmentEventsService,
    @CrdbDefaultCustom private val transactor: Transactor,
) {

    sealed interface CreateResult {
        data object Created : CreateResult

        data class Skipped(val reason: String) : CreateResult

        companion object {
            fun of(
                fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
                outcomes: Map<String, ShipmentOutcome>,
            ): CreateResult {
                if (outcomes.isEmpty()) {
                    return Skipped(
                        "No new ShipBob shipments to create for ${fulfillmentRequestToken.id}: every box is already linked",
                    )
                }
                if (outcomes.values.any { it is ShipmentOutcome.Linked }) {
                    return Created
                }
                val lastBrandOrderRefusal = outcomes.entries.lastOrNull { (_, outcome) ->
                    outcome is ShipmentOutcome.Refused && outcome.type.skipsRequest
                } ?: return Created
                val refusal = lastBrandOrderRefusal.value as ShipmentOutcome.Refused
                return Skipped(
                    "Backend refused ShipBob shipment ${lastBrandOrderRefusal.key} for fulfillment request " +
                        "${fulfillmentRequestToken.id}: ${refusal.exception.message}",
                )
            }
        }
    }

    sealed interface ShipmentOutcome {
        data class Linked(val fulfillmentShipmentToken: Token<FULFILLMENT_SHIPMENT>) : ShipmentOutcome

        data class Refused(val type: RefusalType, val exception: ApiException) : ShipmentOutcome
    }

    /** [skipsRequest] refusals end the request's run without retries; [logsError] refusals need someone to act. */
    enum class RefusalType(val logMessage: String, val skipsRequest: Boolean = false, val logsError: Boolean = false) {
        BRAND_ORDER_STATE(
            "Skipping ShipBob shipment create because the backend refused it for the linked brand order state",
            skipsRequest = true,
        ),
        FULFILLED_OUTSIDE_FBF(
            "ShipBob shipped a box for a brand order that already has non-FBF shipments, possible double fulfillment",
            skipsRequest = true,
            logsError = true,
        ),
        SHIPMENT_UPDATE_REJECTED(
            "Backend refused a ShipBob shipment create as an update to an existing FBF shipment",
        ),
        TRACKING_CODE_IN_USE(
            "Skipping ShipBob shipment create because its tracking code is already in use by another shipment",
        ),
    }

    fun createRemainingShipments(
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
        fulfillmentOrderToken: Token<FULFILLMENT_ORDER>,
        shipmentsToCreate: List<ShippedFulfillmentShipment>,
    ): CreateResult = CreateResult.of(
        fulfillmentRequestToken = fulfillmentRequestToken,
        outcomes = createShipments(fulfillmentRequestToken, fulfillmentOrderToken, shipmentsToCreate),
    )

    fun createShipments(
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
        fulfillmentOrderToken: Token<FULFILLMENT_ORDER>,
        shipmentsToCreate: List<ShippedFulfillmentShipment>,
    ): Map<String, ShipmentOutcome> {
        val linkedExternalShipmentIds = transactor.callPrimaryReadOnly { session ->
            FulfillmentShipmentQueries.findLinkedByFulfillmentRequestToken(session, fulfillmentRequestToken)
                .mapNotNullToSet { it.externalShipmentId }
        }
        val remainingShipments = shipmentsToCreate.filter { shipment ->
            shipment.externalShipmentId !in linkedExternalShipmentIds
        }
        if (remainingShipments.size > 1 && isBatchedFulfillmentRequest(fulfillmentRequestToken)) {
            tryCreateCombinedBackendShipments(fulfillmentRequestToken, fulfillmentOrderToken, remainingShipments)
        }

        return remainingShipments.associate { shipment ->
            shipment.externalShipmentId to attemptCreate(fulfillmentRequestToken, fulfillmentOrderToken, shipment)
        }
    }

    private fun attemptCreate(
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
        fulfillmentOrderToken: Token<FULFILLMENT_ORDER>,
        shipment: ShippedFulfillmentShipment,
    ): ShipmentOutcome {
        return try {
            ShipmentOutcome.Linked(
                fulfillmentShipmentEventsService.createFulfillmentShipmentAndLinkRelatedEntities(
                    fulfillmentRequestToken = fulfillmentRequestToken,
                    fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                    shipment = shipment,
                ),
            )
        } catch (e: ApiException) {
            val type = refusalTypeOrNull(e) ?: throw e
            logRefusal(fulfillmentRequestToken, fulfillmentOrderToken, shipment, type, e)
            ShipmentOutcome.Refused(type = type, exception = e)
        }
    }

    private fun refusalTypeOrNull(exception: ApiException): RefusalType? = when {
        ShipbobBrandOrderShipmentGate.isBrandOrderStateShipmentCreationRejection(exception) ->
            RefusalType.BRAND_ORDER_STATE
        ShipbobBrandOrderShipmentGate.isExistingShipmentUpdateRejection(exception) ->
            RefusalType.SHIPMENT_UPDATE_REJECTED
        ShipbobBrandOrderShipmentGate.isTrackingCodeInUseRejection(exception) -> RefusalType.TRACKING_CODE_IN_USE
        ShipbobBrandOrderShipmentGate.isMixedFulfillmentMethodsRejection(exception) -> RefusalType.FULFILLED_OUTSIDE_FBF
        else -> null
    }

    private fun logRefusal(
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
        fulfillmentOrderToken: Token<FULFILLMENT_ORDER>,
        shipment: ShippedFulfillmentShipment,
        type: RefusalType,
        exception: ApiException,
    ) {
        val metadata = mapOf(
            "fulfillmentOrderToken" to fulfillmentOrderToken.id,
            "externalShipmentId" to shipment.externalShipmentId,
            "fulfillmentRequestToken" to fulfillmentRequestToken.id,
            "trackingNumber" to shipment.trackingNumber,
        )
        if (type.logsError) {
            logger.error(exception, type.logMessage, metadata)
        } else {
            logger.warn(exception, type.logMessage, metadata)
        }
    }

    private fun isBatchedFulfillmentRequest(fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>): Boolean {
        val sourceOrderReferenceId = transactor.callPrimaryReadOnly { session ->
            FulfillmentRequestQueries.findByToken(session, fulfillmentRequestToken).sourceOrderReferenceId
        }
        return FulfillmentRequestSourceResolver.isFulfillmentOrderReference(sourceOrderReferenceId)
    }

    private fun tryCreateCombinedBackendShipments(
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
        fulfillmentOrderToken: Token<FULFILLMENT_ORDER>,
        shipments: List<ShippedFulfillmentShipment>,
    ) {
        try {
            fulfillmentShipmentEventsService.createBackendShipments(
                fulfillmentOrderToken = fulfillmentOrderToken,
                fulfillmentRequestToken = fulfillmentRequestToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                fulfillmentShipments = shipments,
            )
        } catch (e: ApiException) {
            logger.warn(
                e,
                "Creating ShipBob shipments one at a time because the backend refused them in one call",
                mapOf(
                    "fulfillmentOrderToken" to fulfillmentOrderToken.id,
                    "fulfillmentRequestToken" to fulfillmentRequestToken.id,
                    "externalShipmentIds" to shipments.joinToString(",") { it.externalShipmentId },
                ),
            )
        }
    }
}
