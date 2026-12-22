package com.faire.shipping.client.fake

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.proto.data.Shipment
import com.faire.proto.data.Shipment.FulfillmentMethod.AUTO_REIMBURSEMENT
import com.faire.proto.data.Shipment.FulfillmentMethod.FULFILLED_BY_FAIRE
import com.faire.proto.data.Shipment.FulfillmentMethod.SHIP_ON_YOUR_OWN
import com.faire.proto.data.Shipment.FulfillmentMethod.SHIP_WITH_FAIRE
import com.faire.proto.data.Shipment.FulfillmentMethod.THIRD_PARTY_BILLING
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.actions.definitions.client.toShipmentEventData
import com.faire.shipping.client.createOutboundShipment
import com.faire.shipping.proto.CreateShipmentsRpcRequest
import com.faire.shipping.proto.CreateShipmentsRpcResponse
import com.faire.shipping.proto.ShipmentToCreate
import com.faire.shipping.proto.ShippingRPCServiceApisClient
import com.faire.shipping.proto.ShippingRPCServiceApisCreateShipmentsBlockingServer
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

@Singleton
class FakeShippingRPCServiceApisCreateShipmentsBlockingServer @Inject internal constructor(
    private val serviceEventFixture: ServiceEventFixture,
    private val shipmentTrackerAnchors: FakeShipmentTrackerAnchors,
    @Named("ShippingRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
    private val gson: Gson,
) : ShippingRPCServiceApisCreateShipmentsBlockingServer {
    override fun CreateShipments(
        request: CreateShipmentsRpcRequest,
    ): CreateShipmentsRpcResponse {
        requestRecorder.recordRequestAndThrowIfSet(
            ShippingRPCServiceApisClient::CreateShipments,
            request,
        )

        // Mirror DbShipmentFactory's required-field validation
        val brandOwnerToken = request.requireBrandOwnerToken()
        // Brand-order context shared by every shipment in the request.
        val originAddressToken = request.originAddressToken?.toToken<ADDRESS>()
        val destinationAddressToken = request.requireDestinationAddressToken()
        val brandCurrency = request.requireBrandCurrency()
        val retailerCurrency = request.requireRetailerCurrency()

        // One ShipmentEvent per ShipmentToCreate, in input order, mirroring DbShipmentFactory.
        val events = request.shipments.map { shipment ->
            val demux = shipment.demux()
            // CreateShipments is not the entry point for Ship-with-Faire labels: those are purchased
            // through the BuySwfRate RPC, which both buys the EasyPost rate and creates the shipment.
            check(demux.fulfillmentMethod != SHIP_WITH_FAIRE) {
                "CreateShipments does not support Ship-with-Faire shipments; use the BuySwfRate RPC " +
                    "to purchase a Ship-with-Faire label."
            }
            val event = serviceEventFixture.createOutboundShipment(
                owningEntityIdentifier = brandOwnerToken,
                originAddressToken = originAddressToken,
                destinationAddressToken = destinationAddressToken,
                easyPostShipmentId = shipment.easyPostSourceShipment?.id,
                easyPostTrackerId = shipment.easyPostTracker?.id,
                easyPostTracker = shipment.easyPostTracker,
                provider = ShipmentCarrier.carrierFromString(shipment.provider),
                brandProvidedShippingProviderName = shipment.brandProvidedShippingProviderName,
                service = shipment.service,
                trackingCode = shipment.trackingCode,
                shippingLabelUrl = shipment.shippingLabelUrl,
                inTransitAt = shipment.inTransitAt?.toDateTime(),
                deliveredAt = shipment.deliveredAt?.toDateTime(),
                deliveryEtaAt = shipment.deliveryEtaAt?.toDateTime(),
                returnedAt = shipment.returnedAt?.toDateTime(),
                fulfillmentMethod = demux.fulfillmentMethod,
                labelPurchasedBy = demux.labelPurchasedBy,
                handDelivered = shipment.handDelivered ?: false,
                isShipWithFaire = demux.isShipWithFaire,
                brandCurrency = brandCurrency,
                retailerCurrency = retailerCurrency,
                coveredCostShownBrandMinor = shipment.coveredCostShownToBrand?.amountCents ?: 0,
                reportedCostBrandMinor = shipment.reportedCostBrandMinor(demux.fulfillmentMethod),
                packagingAndHandlingFeeBrandMinor = shipment.packagingAndHandlingCost?.amountCents,
                faireCostBrandMinor = shipment.faireCostInBrandCurrency?.amountCents,
                faireCostUsdMinor = shipment.faireCostInUsd?.amountCents,
                palletCount = shipment.palletCount,
                shipmentType = shipment.shipmentType?.takeUnless { it == Shipment.ShipmentType.SHIPMENT_TYPE_UNKNOWN }
                    ?: Shipment.ShipmentType.PARCEL,
            )
            shipmentTrackerAnchors.recordShipmentCreated(event.token, serviceEventFixture.clock.currentDateTime())
            event
        }

        return CreateShipmentsRpcResponse(
            shipmentEvents = events.map { it.toShipmentEventData(gson) },
        )
    }

    /**
     * Resolves the fulfillment method, label purchaser, and ship-with-Faire flag the way
     * `DbShipmentFactory` does when demuxing a [ShipmentToCreate].
     */
    private fun ShipmentToCreate.demux(): ShipmentDemux = when (fulfillmentMethod) {
        THIRD_PARTY_BILLING -> ShipmentDemux(
            fulfillmentMethod = THIRD_PARTY_BILLING,
            labelPurchasedBy = Shipment.LabelPurchasedBy.FAIRE,
            isShipWithFaire = true,
        )
        AUTO_REIMBURSEMENT -> ShipmentDemux(
            fulfillmentMethod = AUTO_REIMBURSEMENT,
            labelPurchasedBy = Shipment.LabelPurchasedBy.BRAND,
            isShipWithFaire = false,
        )
        FULFILLED_BY_FAIRE -> ShipmentDemux(
            fulfillmentMethod = FULFILLED_BY_FAIRE,
            labelPurchasedBy = Shipment.LabelPurchasedBy.FAIRE,
            isShipWithFaire = isShipWithFaire ?: false,
        )
        Shipment.FulfillmentMethod.FULFILLMENT_METHOD_UNKNOWN,
        SHIP_WITH_FAIRE,
        SHIP_ON_YOUR_OWN,
        null,
        -> if (isShipWithFaire == true) {
            ShipmentDemux(
                fulfillmentMethod = SHIP_WITH_FAIRE,
                labelPurchasedBy = Shipment.LabelPurchasedBy.FAIRE,
                isShipWithFaire = true,
            )
        } else {
            ShipmentDemux(
                fulfillmentMethod = SHIP_ON_YOUR_OWN,
                labelPurchasedBy = Shipment.LabelPurchasedBy.BRAND,
                isShipWithFaire = false,
            )
        }
    }

    /**
     * Reported brand cost at creation, mirroring DbShipmentFactory: brand price (or zero)
     * for the merchant-funded methods, and null for the methods whose cost is finalized later.
     */
    @Suppress("ElseCaseInsteadOfExhaustiveWhen")
    private fun ShipmentToCreate.reportedCostBrandMinor(
        fulfillmentMethod: Shipment.FulfillmentMethod,
    ): Long? = when (fulfillmentMethod) {
        SHIP_ON_YOUR_OWN, AUTO_REIMBURSEMENT -> brandPrice?.amountCents ?: 0L
        THIRD_PARTY_BILLING,
        FULFILLED_BY_FAIRE,
        SHIP_WITH_FAIRE,
        Shipment.FulfillmentMethod.FULFILLMENT_METHOD_UNKNOWN,
        -> null
    }

    private data class ShipmentDemux(
        val fulfillmentMethod: Shipment.FulfillmentMethod,
        val labelPurchasedBy: Shipment.LabelPurchasedBy,
        val isShipWithFaire: Boolean,
    )
}

private fun CreateShipmentsRpcRequest.requireBrandOwnerToken(): Token<BRAND> =
    checkNotNull(brandOwnerToken) { "brandOwnerToken is required" }.toToken()

private fun CreateShipmentsRpcRequest.requireDestinationAddressToken(): Token<ADDRESS> =
    checkNotNull(destinationAddressToken) { "destinationAddressToken is required" }.toToken()

private fun CreateShipmentsRpcRequest.requireBrandCurrency(): String =
    checkNotNull(brandCurrency) { "brandCurrency is required" }

private fun CreateShipmentsRpcRequest.requireRetailerCurrency(): String =
    checkNotNull(retailerCurrency) { "retailerCurrency is required" }
