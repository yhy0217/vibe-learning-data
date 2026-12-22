package com.faire.shipping.fulfillment.service.shipbob

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentRequestQueries
import com.faire.shipping.fulfillment.service.FulfillmentCredentialContext
import com.faire.vendor.shipbob.models.ShipbobGetOrderResponse
import com.faire.vendor.shipbob.models.ShipbobOrderStatus
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

/**
 * Finds the ShipBob order of a fulfillment request. When ShipBob no longer finds the stored external order id, looks
 * the order up by the request token, which is ShipBob's reference id, and repoints the request at the order
 * [ReferenceOrderPicker] picks. Callers must not treat [Result.MultipleLiveOrders] as a missing order.
 */
@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ShipbobOrderResolver @Inject constructor(
    private val shipbobOrderClient: ShipbobOrderClient,
    @CrdbDefaultCustom private val transactor: Transactor,
) {
    fun resolveOrder(
        credentialContext: FulfillmentCredentialContext,
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
        storedExternalOrderId: String,
    ): Result {
        val storedOrder = shipbobOrderClient.findOrder(credentialContext, storedExternalOrderId)
        if (storedOrder != null) {
            return Result.Found(storedOrder)
        }

        val result = ReferenceOrderPicker.pick(
            storedExternalOrderId = storedExternalOrderId,
            referenceId = fulfillmentRequestToken.id,
            orders = shipbobOrderClient.listOrdersByReferenceIds(credentialContext, listOf(fulfillmentRequestToken.id)),
        )
        val details = mapOf(
            "fulfillmentRequestToken" to fulfillmentRequestToken.id,
            "shipbobOrderId" to storedExternalOrderId,
        )
        when (result) {
            is Result.Found -> repoint(
                fulfillmentRequestToken = fulfillmentRequestToken,
                storedExternalOrderId = storedExternalOrderId,
                recoveredExternalOrderId = result.order.id.toString(),
                details = details,
            )
            Result.NotFound -> Unit
            is Result.MultipleLiveOrders -> logger.warn(
                "ShipBob has multiple live orders for a fulfillment request whose order is missing, not picking one",
                details + ("matchingShipbobOrderIds" to result.orderIds.joinToString(",")),
            )
        }
        return result
    }

    private fun repoint(
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
        storedExternalOrderId: String,
        recoveredExternalOrderId: String,
        details: Map<String, String>,
    ) {
        val repointed = transactor.callPrimary { session ->
            val request = FulfillmentRequestQueries.findByTokenForUpdate(session, fulfillmentRequestToken)
            val stillStored = request.externalOrderId == storedExternalOrderId
            if (stillStored) {
                request.repointExternalOrderId(recoveredExternalOrderId)
            }
            stillStored
        }
        if (repointed) {
            logger.warn(
                "Repointed a fulfillment request at the ShipBob order matching its reference id",
                details + ("recoveredShipbobOrderId" to recoveredExternalOrderId),
            )
        }
    }

    sealed interface Result {
        data class Found(val order: ShipbobGetOrderResponse) : Result
        data object NotFound : Result
        data class MultipleLiveOrders(val orderIds: List<Long>) : Result
    }

    /**
     * Picks, among the ShipBob orders carrying a fulfillment request's token as reference id, the order the request
     * should point at once ShipBob no longer finds its stored order. A create that timed out and was retried can leave
     * ShipBob with two orders for one request, and only one of them ships. Picks the only live order, or the latest
     * order when every order is cancelled, since any of them then says the request is cancelled. Never picks between
     * live orders.
     */
    internal object ReferenceOrderPicker {
        fun pick(
            storedExternalOrderId: String,
            referenceId: String,
            orders: List<ShipbobGetOrderResponse>,
        ): Result {
            val candidates = orders.filter { it.referenceId == referenceId && it.id.toString() != storedExternalOrderId }
            val liveOrders = candidates.filter { it.status != ShipbobOrderStatus.CANCELLED }
            return when {
                liveOrders.size > 1 -> Result.MultipleLiveOrders(liveOrders.map { it.id })
                liveOrders.size == 1 -> Result.Found(liveOrders.single())
                candidates.isNotEmpty() -> Result.Found(candidates.maxBy { it.id })
                else -> Result.NotFound
            }
        }
    }
}
