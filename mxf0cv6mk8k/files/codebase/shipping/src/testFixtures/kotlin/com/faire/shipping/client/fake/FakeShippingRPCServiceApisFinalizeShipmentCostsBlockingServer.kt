package com.faire.shipping.client.fake

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.shipments.ShipmentEvent
import com.faire.shipments.actions.definitions.client.toShipmentEventData
import com.faire.shipments.hasFinalizedCosts
import com.faire.shipping.client.advancedToCostsFinalized
import com.faire.shipping.client.advancedToDelivered
import com.faire.shipping.client.requireShipment
import com.faire.shipping.client.updateShipment
import com.faire.shipping.client.withShipmentUpdate
import com.faire.shipping.proto.FaireCostsByShipmentToken
import com.faire.shipping.proto.FinalizeShipmentCostsRpcRequest
import com.faire.shipping.proto.FinalizeShipmentCostsRpcResponse
import com.faire.shipping.proto.ShipmentToUpdate
import com.faire.shipping.proto.ShippingRPCServiceApisClient
import com.faire.shipping.proto.ShippingRPCServiceApisFinalizeShipmentCostsBackendRequestBlockingServer
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

/**
 * Self-contained fake for the `FinalizeShipmentCostsBackendRequest` RPC. Mirrors
 * `ShipmentEntityWriter.finalizeShipmentEntityCost`:
 * walks Faire-cost writes, cost-finalization advancement (with `inTransitAt` backfill), and
 * per-shipment updates in request order, folding each into a pending `ShipmentEvent` per token,
 * then publishing once — matching one DB transaction → one `ShipmentEvent`. The fake takes no
 * dependency on the service's `*-migrating` entity writers.
 */
@Singleton
class FakeShippingRPCServiceApisFinalizeShipmentCostsBlockingServer @Inject internal constructor(
    private val serviceEventFixture: ServiceEventFixture,
    @Named("ShippingRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
    private val gson: Gson,
) : ShippingRPCServiceApisFinalizeShipmentCostsBackendRequestBlockingServer {
    override fun FinalizeShipmentCostsBackendRequest(
        request: FinalizeShipmentCostsRpcRequest,
    ): FinalizeShipmentCostsRpcResponse {
        requestRecorder.recordRequestAndThrowIfSet(
            ShippingRPCServiceApisClient::FinalizeShipmentCostsBackendRequest,
            request,
        )
        checkNotNull(request.brandOrderToken) { "brandOrderToken is required" }

        val now = serviceEventFixture.clock.currentDateTime()
        val pending = mutableMapOf<Token<SHIPMENT>, ShipmentEvent>()

        // Faire-cost writes (3PB only; empty for other fulfillment methods).
        for (entry in request.faireCostsByShipmentToken) {
            val token = entry.requireShipmentToken()
            pending[token] = pending.getOrPut(token) { serviceEventFixture.requireShipment(token) }.copy(
                faireCostBrandMinor = checkNotNull(entry.faireCostInBrandCurrency) {
                    "faireCostInBrandCurrency is required on FaireCostsByShipmentToken"
                }.amountCents,
                faireCostUsdMinor = checkNotNull(entry.faireCostInUsd) {
                    "faireCostInUsd is required on FaireCostsByShipmentToken"
                }.amountCents,
            )
        }

        // State advancement for shipments that have not yet finalized costs.
        for (tokenStr in request.shipmentTokens) {
            val token = tokenStr.toToken<SHIPMENT>()
            val existing = pending[token] ?: serviceEventFixture.requireShipment(token)
            if (existing.state.hasFinalizedCosts()) continue
            var next = existing.advancedToCostsFinalized(now)
            val deliveredAt = next.deliveredAt
            if (deliveredAt != null) {
                next = next.advancedToDelivered(deliveredAt)
            }
            pending[token] = next
        }

        // Per-shipment cost / tracking writes.
        for (update in request.shipmentUpdates) {
            val token = update.requireShipmentToken()
            pending[token] = pending.getOrPut(token) { serviceEventFixture.requireShipment(token) }
                .withShipmentUpdate(update, now)
        }

        val finalByToken = pending.mapValues { (token, event) ->
            serviceEventFixture.updateShipment(token) { current ->
                event.copy(version = current.version)
            }
        }

        return FinalizeShipmentCostsRpcResponse(
            shipmentEvents = request.shipmentUpdates.map { update ->
                finalByToken.getValue(update.requireShipmentToken()).toShipmentEventData(gson)
            },
        )
    }
}

private fun FaireCostsByShipmentToken.requireShipmentToken(): Token<SHIPMENT> {
    return checkNotNull(shipmentToken) {
        "shipmentToken is required on FaireCostsByShipmentToken"
    }.toToken()
}

private fun ShipmentToUpdate.requireShipmentToken(): Token<SHIPMENT> {
    return checkNotNull(shipmentToken) {
        "shipmentToken is required on ShipmentToUpdate"
    }.toToken()
}
