package com.faire.shipping.client.fake

import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.core.event.ServiceEventFixture
import com.faire.shipments.ShipmentEvent
import com.faire.shipments.actions.definitions.client.toShipmentEventData
import com.faire.shipping.client.applyShipmentUpdate
import com.faire.shipping.proto.ShipmentToUpdate
import com.faire.shipping.proto.ShippingRPCServiceApisClient
import com.faire.shipping.proto.ShippingRPCServiceApisUpdateShipmentsBlockingServer
import com.faire.shipping.proto.UpdateShipmentsRpcRequest
import com.faire.shipping.proto.UpdateShipmentsRpcResponse
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

@Singleton
class FakeShippingRPCServiceApisUpdateShipmentsBlockingServer @Inject internal constructor(
    private val serviceEventFixture: ServiceEventFixture,
    @Named("ShippingRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
    private val gson: Gson,
) : ShippingRPCServiceApisUpdateShipmentsBlockingServer {
    override fun UpdateShipments(
        request: UpdateShipmentsRpcRequest,
    ): UpdateShipmentsRpcResponse {
        requestRecorder.recordRequestAndThrowIfSet(
            ShippingRPCServiceApisClient::UpdateShipments,
            request,
        )

        // One ShipmentEvent per ShipmentToUpdate, in input order, mirroring DbShipmentFactory.
        val results = request.shipments.map { shipment -> shipment.applyUpdate() }

        return UpdateShipmentsRpcResponse(
            shipmentEvents = results.map { it.event.toShipmentEventData(gson) },
            shipmentsWithNewMeasurements = results
                .filter { it.wroteNewMeasurements }
                .map { it.event.token.id },
        )
    }

    private fun ShipmentToUpdate.applyUpdate(): ShipmentUpdateOutcome {
        val event = serviceEventFixture.applyShipmentUpdate(this)
        // The real writer only writes a new measurements row when the request carries measurements
        // that differ from what is already stored; the fake treats any request carrying measurements
        // as a new write.
        return ShipmentUpdateOutcome(event = event, wroteNewMeasurements = measurements != null)
    }

    private data class ShipmentUpdateOutcome(
        val event: ShipmentEvent,
        val wroteNewMeasurements: Boolean,
    )
}
