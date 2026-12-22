package com.faire.shipping.client.fake

import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.shipments.canBeCancelled
import com.faire.shipping.client.requireShipment
import com.faire.shipping.client.updateShipment
import com.faire.shipping.proto.CancelReturnShipmentsRpcRequest
import com.faire.shipping.proto.CancelReturnShipmentsRpcResponse
import com.faire.shipping.proto.ShippingRPCServiceApisCancelReturnShipmentsBlockingServer
import com.faire.shipping.proto.ShippingRPCServiceApisClient
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

@Singleton
class FakeShippingRPCServiceApisCancelReturnShipmentsBlockingServer @Inject internal constructor(
    private val serviceEventFixture: ServiceEventFixture,
    @Named("ShippingRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
) : ShippingRPCServiceApisCancelReturnShipmentsBlockingServer {
    override fun CancelReturnShipments(request: CancelReturnShipmentsRpcRequest): CancelReturnShipmentsRpcResponse {
        requestRecorder.recordRequestAndThrowIfSet(
            ShippingRPCServiceApisClient::CancelReturnShipments,
            request,
        )

        check(request.shipmentTokens.isNotEmpty()) { "shipmentTokens must not be empty" }

        val shipments = request.shipmentTokens.map { serviceEventFixture.requireShipment(it.toToken<SHIPMENT>()) }
        check(shipments.all { it.owningEntityIdentifier?.type() == RETAILER }) {
            "Only retailer-owned return shipments can be cancelled"
        }
        val pendingShipments = shipments.filter { it.cancelledAt == null }
        check(pendingShipments.all { it.canBeCancelled(allowShipmentsThatNeverShipped = false) }) {
            "Shipment is in transit, cancellation is no longer allowed"
        }

        val cancelledAt = serviceEventFixture.clock.currentDateTime()
        for (shipment in pendingShipments) {
            serviceEventFixture.updateShipment(shipment.token) { current ->
                current.copy(cancelledAt = cancelledAt)
            }
        }

        return CancelReturnShipmentsRpcResponse()
    }
}
