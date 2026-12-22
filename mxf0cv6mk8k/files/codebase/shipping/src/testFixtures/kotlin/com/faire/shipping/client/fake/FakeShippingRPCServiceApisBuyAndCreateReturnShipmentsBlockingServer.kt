package com.faire.shipping.client.fake

import com.faire.common.TokenType.RETAILER
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.actions.definitions.client.toShipmentEventData
import com.faire.shipping.client.createReturnShipment
import com.faire.shipping.proto.BuyAndCreateReturnShipmentsRpcRequest
import com.faire.shipping.proto.BuyAndCreateReturnShipmentsRpcResponse
import com.faire.shipping.proto.ShippingRPCServiceApisBuyAndCreateReturnShipmentsBlockingServer
import com.faire.shipping.proto.ShippingRPCServiceApisClient
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

@Singleton
class FakeShippingRPCServiceApisBuyAndCreateReturnShipmentsBlockingServer @Inject internal constructor(
    private val serviceEventFixture: ServiceEventFixture,
    private val shipmentTrackerAnchors: FakeShipmentTrackerAnchors,
    @Named("ShippingRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
    private val gson: Gson,
) : ShippingRPCServiceApisBuyAndCreateReturnShipmentsBlockingServer {
    override fun BuyAndCreateReturnShipments(
        request: BuyAndCreateReturnShipmentsRpcRequest,
    ): BuyAndCreateReturnShipmentsRpcResponse {
        requestRecorder.recordRequestAndThrowIfSet(
            ShippingRPCServiceApisClient::BuyAndCreateReturnShipments,
            request,
        )

        val retailerToken = request.retailerToken?.toToken<RETAILER>()
        val carrier = request.carrier?.let { ShipmentCarrier.carrierFromString(it) }
        val numberOfParcels = request.numberOfParcels ?: 0

        val events = List(numberOfParcels) {
            val event = serviceEventFixture.createReturnShipment(
                owningEntityIdentifier = retailerToken,
                provider = carrier ?: ShipmentCarrier.FEDEX,
                service = request.carrierService,
            )
            shipmentTrackerAnchors.recordShipmentCreated(event.token, serviceEventFixture.clock.currentDateTime())
            event
        }

        return BuyAndCreateReturnShipmentsRpcResponse(
            shipmentEvents = events.map { it.toShipmentEventData(gson) },
        )
    }
}
