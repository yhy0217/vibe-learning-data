package com.faire.shipping.client.fake

import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.shipments.canBeCancelled
import com.faire.shipping.client.requireShipment
import com.faire.shipping.client.updateShipment
import com.faire.shipping.proto.CancelShipmentsRpcRequest
import com.faire.shipping.proto.CancelShipmentsRpcResponse
import com.faire.shipping.proto.ShippingRPCServiceApisCancelShipmentsBlockingServer
import com.faire.shipping.proto.ShippingRPCServiceApisClient
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

@Singleton
class FakeShippingRPCServiceApisCancelShipmentsBlockingServer @Inject internal constructor(
    private val serviceEventFixture: ServiceEventFixture,
    @Named("ShippingRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
) : ShippingRPCServiceApisCancelShipmentsBlockingServer {
    override fun CancelShipments(request: CancelShipmentsRpcRequest): CancelShipmentsRpcResponse {
        requestRecorder.recordRequestAndThrowIfSet(
            ShippingRPCServiceApisClient::CancelShipments,
            request,
        )

        checkNotNull(request.brandOrderToken) { "brandOrderToken is required" }.toToken<BRAND_ORDER>()
        check(request.shipmentTokens.isNotEmpty()) { "shipmentTokens must not be empty" }

        val shipmentTokens = request.shipmentTokens.map { it.toToken<SHIPMENT>() }
        val shipments = shipmentTokens.map { token -> serviceEventFixture.requireShipment(token) }
        val allowShipmentsThatNeverShipped = request.allowShipmentsThatNeverShipped == true
        check(shipments.all { it.canBeCancelled(allowShipmentsThatNeverShipped) }) {
            "Shipment is in transit, cancellation is no longer allowed"
        }

        val cancelledAt = serviceEventFixture.clock.currentDateTime()
        for (token in shipmentTokens) {
            serviceEventFixture.updateShipment(token) { current ->
                current.copy(cancelledAt = cancelledAt)
            }
        }

        return CancelShipmentsRpcResponse()
    }
}
