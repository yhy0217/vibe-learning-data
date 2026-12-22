package com.faire.shipping.client.fake

import com.faire.common.TokenType.BRAND
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.actions.definitions.client.toShipmentEventData
import com.faire.shipping.client.createBuybackShipment
import com.faire.shipping.proto.BuyAndCreateBuybackShipmentsRpcRequest
import com.faire.shipping.proto.BuyAndCreateBuybackShipmentsRpcResponse
import com.faire.shipping.proto.ShippingRPCServiceApisBuyAndCreateBuybackShipmentsBlockingServer
import com.faire.shipping.proto.ShippingRPCServiceApisClient
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

@Singleton
class FakeShippingRPCServiceApisBuyAndCreateBuybackShipmentsBlockingServer @Inject internal constructor(
    private val serviceEventFixture: ServiceEventFixture,
    private val shipmentTrackerAnchors: FakeShipmentTrackerAnchors,
    @Named("ShippingRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
    private val gson: Gson,
) : ShippingRPCServiceApisBuyAndCreateBuybackShipmentsBlockingServer {
    override fun BuyAndCreateBuybackShipments(
        request: BuyAndCreateBuybackShipmentsRpcRequest,
    ): BuyAndCreateBuybackShipmentsRpcResponse {
        requestRecorder.recordRequestAndThrowIfSet(
            ShippingRPCServiceApisClient::BuyAndCreateBuybackShipments,
            request,
        )

        val brandOwnerToken = request.brandOwnerToken?.toToken<BRAND>()
        val carrier = request.carrier?.let { ShipmentCarrier.carrierFromString(it) }

        // The buyback RPC buys exactly one outbound shipment per request.
        val event = serviceEventFixture.createBuybackShipment(
            owningEntityIdentifier = brandOwnerToken,
            provider = carrier ?: ShipmentCarrier.FEDEX,
            service = request.carrierService,
        )
        shipmentTrackerAnchors.recordShipmentCreated(event.token, serviceEventFixture.clock.currentDateTime())

        return BuyAndCreateBuybackShipmentsRpcResponse(
            shipmentEvents = listOf(event.toShipmentEventData(gson)),
        )
    }
}
