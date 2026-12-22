package com.faire.shipping.client.fake

import com.faire.common.TokenType.SHIPMENT
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.proto.data.Shipment.FulfillmentMethod
import com.faire.shipments.RefreshShipmentFromTrackingEvent
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShipmentEvent
import com.faire.shipments.actions.definitions.client.toShipmentEventData
import com.faire.shipping.client.singleShipmentOrNull
import com.faire.shipping.client.updateShipment
import com.faire.shipping.proto.ShippingRPCServiceApisClient
import com.faire.shipping.proto.ShippingRPCServiceApisUpdateShipmentTrackingBackendRequestBlockingServer
import com.faire.shipping.proto.UpdateShipmentTrackingRpcRequest
import com.faire.shipping.proto.UpdateShipmentTrackingRpcResponse
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

// Mirrors shipping-migrating's UpdateOrderShipmentJob.UPDATE_ORDER_SHIPMENT_JOB_DELAY_HOURS and
// FulfillmentMethodExtensions.hasDelayedCreateUpdate, which cannot be imported here because
// shipping-migrating-api depends on this module.
private const val DELAYED_REFRESH_HOURS = 3

/**
 * Fake brand-facing tracking update backed by [ServiceEventFixture]. Mirrors the shipping service's
 * `ShipmentUpdater`: applies the carrier / tracking-code change to the shipment's replicated event
 * (whose replication updates the shared shipment row the monolith reads) and, when a tracking code
 * changes, publishes a [RefreshShipmentFromTrackingEvent] so the monolith's refresh fake re-enqueues
 * the shipment for tracker refresh, exactly as `ShipmentRefreshPublisher` does in production.
 */
@Singleton
class FakeShippingRPCServiceApisUpdateShipmentTrackingBackendRequestBlockingServer @Inject internal constructor(
    private val serviceEventFixture: ServiceEventFixture,
    private val eventBus: TestEventBus,
    @Named("ShippingRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
    private val gson: Gson,
) : ShippingRPCServiceApisUpdateShipmentTrackingBackendRequestBlockingServer {
    override fun UpdateShipmentTrackingBackendRequest(
        request: UpdateShipmentTrackingRpcRequest,
    ): UpdateShipmentTrackingRpcResponse {
        requestRecorder.recordRequestAndThrowIfSet(
            ShippingRPCServiceApisClient::UpdateShipmentTrackingBackendRequest,
            request,
        )

        val trackingCodeChanged = mutableListOf<ShipmentEvent>()
        val events = request.shipments.mapNotNull { update ->
            val shipmentToken = checkNotNull(update.token) { "Shipment token is required" }.toToken<SHIPMENT>()
            val existing = serviceEventFixture.singleShipmentOrNull(shipmentToken) ?: return@mapNotNull null

            val newTrackingCode = update.trackingCode?.trim()?.takeIf { it.isNotEmpty() }
            val codeChanged = newTrackingCode != null && newTrackingCode != existing.trackingCode

            val newProvider: ShipmentCarrier?
            val newBrandProvidedName: String?
            when {
                !update.provider.isNullOrBlank() -> {
                    newProvider = ShipmentCarrier.fromClientString(update.provider)
                    newBrandProvidedName = null
                }
                !update.userProvidedShippingProviderName.isNullOrBlank() -> {
                    newProvider = null
                    newBrandProvidedName = update.userProvidedShippingProviderName
                }
                else -> {
                    newProvider = existing.provider
                    newBrandProvidedName = existing.brandProvidedShippingProviderName
                }
            }
            val providerChanged = newProvider != existing.provider ||
                newBrandProvidedName != existing.brandProvidedShippingProviderName

            // Don't bump version on no-op change. Not strictly needed but matches existing test expectations
            if (!codeChanged && !providerChanged) return@mapNotNull existing

            val updated = serviceEventFixture.updateShipment(shipmentToken) { event ->
                event.copy(
                    provider = newProvider,
                    brandProvidedShippingProviderName = newBrandProvidedName,
                    trackingCode = if (codeChanged) newTrackingCode else event.trackingCode,
                )
            }
            if (codeChanged) trackingCodeChanged += updated
            updated
        }

        if (trackingCodeChanged.isNotEmpty()) {
            val delayHours = if (trackingCodeChanged.any { it.fulfillmentMethod.hasDelayedCreateUpdate() }) {
                DELAYED_REFRESH_HOURS
            } else {
                0
            }
            for (event in trackingCodeChanged) {
                eventBus.simulatePublish(
                    RefreshShipmentFromTrackingEvent(shipmentToken = event.token, delayHours = delayHours),
                )
            }
        }

        return UpdateShipmentTrackingRpcResponse(
            shipmentEvents = events.map { it.toShipmentEventData(gson) },
        )
    }
}

private fun FulfillmentMethod.hasDelayedCreateUpdate(): Boolean = when (this) {
    FulfillmentMethod.FULFILLMENT_METHOD_UNKNOWN,
    FulfillmentMethod.SHIP_WITH_FAIRE,
    -> false
    FulfillmentMethod.SHIP_ON_YOUR_OWN,
    FulfillmentMethod.AUTO_REIMBURSEMENT,
    FulfillmentMethod.THIRD_PARTY_BILLING,
    FulfillmentMethod.FULFILLED_BY_FAIRE,
    -> true
}
