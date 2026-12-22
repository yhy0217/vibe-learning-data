package com.faire.shipping.client.fake

import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.core.event.ServiceEventFixture
import com.faire.shipments.actions.definitions.client.toShipmentEventData
import com.faire.shipping.client.applyShipmentAdvances
import com.faire.shipping.proto.AdvanceShipmentsRpcRequest
import com.faire.shipping.proto.AdvanceShipmentsRpcResponse
import com.faire.shipping.proto.ShippingRPCServiceApisAdvanceShipmentsBlockingServer
import com.faire.shipping.proto.ShippingRPCServiceApisClient
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

/**
 * Self-contained fake for the `AdvanceShipments` RPC. Mirrors `AdvanceShipmentsRPCAction` →
 * `RealShipmentAdvancer.advance`: advances for each shipment are folded onto the fixture
 * [com.faire.shipments.ShipmentEvent] and published once at the final state, so the fake takes no
 * dependency on shipping-migrating entity writers or `DbShipment`.
 */
@Singleton
class FakeShippingRPCServiceApisAdvanceShipmentsBlockingServer @Inject internal constructor(
    private val serviceEventFixture: ServiceEventFixture,
    @Named("ShippingRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
    private val gson: Gson,
) : ShippingRPCServiceApisAdvanceShipmentsBlockingServer {
    override fun AdvanceShipments(
        request: AdvanceShipmentsRpcRequest,
    ): AdvanceShipmentsRpcResponse {
        requestRecorder.recordRequestAndThrowIfSet(
            ShippingRPCServiceApisClient::AdvanceShipments,
            request,
        )

        val events = serviceEventFixture.applyShipmentAdvances(request.shipments)

        return AdvanceShipmentsRpcResponse(
            shipmentEvents = events.map { it.toShipmentEventData(gson) },
        )
    }
}
