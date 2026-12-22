package com.faire.shipments.rates

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.CurrencyConversionRate
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ShipmentState.State
import com.faire.proto.data.ShippingApiVendor
import com.faire.proto.easypost.EasyPostUserType
import com.faire.proto.shipping.Parcel
import com.faire.proto.shipping.api.BuyShipWithFaireShippingRateResponse.PurchasedParcel
import com.faire.shipments.ShipmentEvent
import com.faire.shipments.brand_orders.BrandOrderConversionRates
import com.faire.shipments.shipping_rates.data.BuyShippingRateData
import com.google.gson.Gson
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class BuySwfRateConversionsTest {
    private val gson = mockk<Gson> {
        every { toJson(any<Any>()) } answers { "json-${firstArg<ShipmentEvent>().token.id}" }
    }

    private val brandOrderCreatedAt = DateTime(2026, 4, 15, 10, 30)

    private val buyData = BuyShippingRateData(
        apiVendor = ShippingApiVendor.EASYPOST,
        apiVendorOrderId = "ep_order_001",
        apiVendorParcelId = "ep_parcel_001",
        apiVendorRateId = "ep_rate_001",
        serviceName = "UPS Ground",
        carrierName = "UPS",
        shippingAndHandlingCost = FaireMoney(amountCents = 500L, currency = "USD"),
        userType = EasyPostUserType.PARENT_USER,
    )

    private val conversionRates = BrandOrderConversionRates(
        brandToUsd = CurrencyConversionRate(fromCurrency = "CAD", toCurrency = "USD", rate = 0.75),
        brandToRetailer = CurrencyConversionRate(fromCurrency = "CAD", toCurrency = "EUR", rate = 0.68),
    )

    private val fullRequest = BuySwfRateRequest(
        buyData = buyData,
        brandToken = Token.of("b_brand1234", BRAND),
        primaryBrandOrderToken = Token.of("bo_order1234", BRAND_ORDER),
        brandCurrency = CurrencyUnit.of("CAD"),
        retailerCurrency = CurrencyUnit.EUR,
        currencyConversionDateTime = brandOrderCreatedAt,
        isFreeShipping = false,
        conversionRates = conversionRates,
        originAddressToken = Token.of("a_originaddr", ADDRESS),
        destinationAddressToken = Token.of("a_destaddr00", ADDRESS),
        isPickupRequested = false,
        isSignatureRequired = true,
        isEligibleForPackagingAndHandlingCost = true,
        shippingLabelPrintingPreference = null,
        shippingCostCapRetailerCurrency = FaireMoney(amountCents = 2000L, currency = "EUR"),
    )

    @Test
    fun `BuySwfRateRequest round-trips through BuySwfRateRpcRequest`() {
        val rpcRequest = fullRequest.toRpcRequest()
        val roundTripped = rpcRequest.toBuySwfRateRequest()

        assertThat(roundTripped.brandToken).isEqualTo(fullRequest.brandToken)
        assertThat(roundTripped.primaryBrandOrderToken).isEqualTo(fullRequest.primaryBrandOrderToken)
        assertThat(roundTripped.brandCurrency).isEqualTo(fullRequest.brandCurrency)
        assertThat(roundTripped.retailerCurrency).isEqualTo(fullRequest.retailerCurrency)
        assertThat(roundTripped.currencyConversionDateTime?.millis)
            .isEqualTo(fullRequest.currencyConversionDateTime?.millis)
        assertThat(roundTripped.isFreeShipping).isEqualTo(fullRequest.isFreeShipping)
        assertThat(roundTripped.originAddressToken).isEqualTo(fullRequest.originAddressToken)
        assertThat(roundTripped.destinationAddressToken).isEqualTo(fullRequest.destinationAddressToken)
        assertThat(roundTripped.isPickupRequested).isEqualTo(fullRequest.isPickupRequested)
        assertThat(roundTripped.isSignatureRequired).isEqualTo(fullRequest.isSignatureRequired)
        assertThat(roundTripped.isEligibleForPackagingAndHandlingCost)
            .isEqualTo(fullRequest.isEligibleForPackagingAndHandlingCost)
        assertThat(roundTripped.shippingLabelPrintingPreference)
            .isEqualTo(fullRequest.shippingLabelPrintingPreference)
        assertThat(roundTripped.shippingCostCapRetailerCurrency)
            .isEqualTo(fullRequest.shippingCostCapRetailerCurrency)
    }

    @Test
    fun `BuyShippingRateData round-trips through BuySwfRateBuyData`() {
        val rpcRequest = fullRequest.toRpcRequest()
        val roundTripped = rpcRequest.toBuySwfRateRequest()

        val bd = roundTripped.buyData
        assertThat(bd.apiVendor).isEqualTo(buyData.apiVendor)
        assertThat(bd.apiVendorOrderId).isEqualTo(buyData.apiVendorOrderId)
        assertThat(bd.apiVendorParcelId).isEqualTo(buyData.apiVendorParcelId)
        assertThat(bd.apiVendorRateId).isEqualTo(buyData.apiVendorRateId)
        assertThat(bd.serviceName).isEqualTo(buyData.serviceName)
        assertThat(bd.carrierName).isEqualTo(buyData.carrierName)
        assertThat(bd.shippingAndHandlingCost).isEqualTo(buyData.shippingAndHandlingCost)
        assertThat(bd.userType).isEqualTo(buyData.userType)
    }

    @Test
    fun `BrandOrderConversionRates round-trips through BuySwfRateConversionRates`() {
        val rpcRequest = fullRequest.toRpcRequest()
        val roundTripped = rpcRequest.toBuySwfRateRequest()

        assertThat(roundTripped.conversionRates.brandToUsd).isEqualTo(conversionRates.brandToUsd)
        assertThat(roundTripped.conversionRates.brandToRetailer).isEqualTo(conversionRates.brandToRetailer)
    }

    @Test
    fun `null currencyConversionDateTime survives round-trip`() {
        val request = fullRequest.copy(currencyConversionDateTime = null)
        val roundTripped = request.toRpcRequest().toBuySwfRateRequest()

        assertThat(roundTripped.currencyConversionDateTime).isNull()
    }

    @Test
    fun `null originAddressToken survives round-trip`() {
        val request = fullRequest.copy(originAddressToken = null)
        val roundTripped = request.toRpcRequest().toBuySwfRateRequest()

        assertThat(roundTripped.originAddressToken).isNull()
    }

    @Test
    fun `null brandToRetailer in conversionRates survives round-trip`() {
        val request = fullRequest.copy(
            conversionRates = conversionRates.copy(brandToRetailer = null),
        )
        val roundTripped = request.toRpcRequest().toBuySwfRateRequest()

        assertThat(roundTripped.conversionRates.brandToRetailer).isNull()
    }

    @Test
    fun `null shippingAndHandlingCost in buyData survives round-trip`() {
        val request = fullRequest.copy(
            buyData = buyData.copy(shippingAndHandlingCost = null),
        )
        val roundTripped = request.toRpcRequest().toBuySwfRateRequest()

        assertThat(roundTripped.buyData.shippingAndHandlingCost).isNull()
    }

    @Test
    fun `isFreeShipping true survives round-trip`() {
        val request = fullRequest.copy(isFreeShipping = true)
        val roundTripped = request.toRpcRequest().toBuySwfRateRequest()

        assertThat(roundTripped.isFreeShipping).isTrue()
    }

    @Test
    fun `BuySwfRateResult round-trips through BuySwfRateRpcResponse`() {
        val shipmentEvent = ShipmentEvent(
            token = Token.of("s_shipment01", SHIPMENT),
            version = 1L,
            state = State.NEW,
        )
        val parcel = Parcel()
        val purchasedParcel = PurchasedParcel(
            parcel = parcel,
            trackingCode = "1Z999AA10123456784",
            shippingLabelUrl = "https://easypost.example.com/label.pdf",
        )
        val result = BuySwfRateResult(
            shipmentEvents = listOf(shipmentEvent),
            carrier = "UPS",
            service = "UPS Ground",
            uncappedRetailerCostInRetailerCurrency = FaireMoney(amountCents = 1800L, currency = "USD"),
            shippingLabelCost = FaireMoney(amountCents = 1500L, currency = "USD"),
            purchasedParcels = listOf(purchasedParcel),
        )

        val roundTripped = result.toRpcResponse(gson).toBuySwfRateResult()

        assertThat(roundTripped.carrier).isEqualTo(result.carrier)
        assertThat(roundTripped.service).isEqualTo(result.service)
        assertThat(roundTripped.shippingLabelCost).isEqualTo(result.shippingLabelCost)
        assertThat(roundTripped.uncappedRetailerCostInRetailerCurrency)
            .isEqualTo(result.uncappedRetailerCostInRetailerCurrency)
        assertThat(roundTripped.purchasedParcels).isEqualTo(result.purchasedParcels)
        assertThat(roundTripped.shipmentEvents).hasSize(1)
        assertThat(roundTripped.shipmentEvents[0].token).isEqualTo(shipmentEvent.token)
        assertThat(roundTripped.shipmentEvents[0].version).isEqualTo(shipmentEvent.version)
        assertThat(roundTripped.shipmentEvents[0].state).isEqualTo(shipmentEvent.state)
    }

    @Test
    fun `toRpcResponse serializes each shipment event into eventJson`() {
        val shipmentEvent = ShipmentEvent(
            token = Token.of("s_shipment01", SHIPMENT),
            version = 1L,
            state = State.NEW,
        )
        val otherShipmentEvent = shipmentEvent.copy(token = Token.of("s_shipment02", SHIPMENT))
        val result = BuySwfRateResult(
            shipmentEvents = listOf(shipmentEvent, otherShipmentEvent),
            carrier = "UPS",
            service = "UPS Ground",
            uncappedRetailerCostInRetailerCurrency = null,
            shippingLabelCost = null,
            purchasedParcels = listOf(),
        )

        val response = result.toRpcResponse(gson)

        assertThat(response.shipmentEvents.map { it.eventJson }).containsExactly(
            "json-${shipmentEvent.token.id}",
            "json-${otherShipmentEvent.token.id}",
        )
    }

    @Test
    fun `null costs in result survive round-trip`() {
        val result = BuySwfRateResult(
            shipmentEvents = listOf(),
            carrier = "FedEx",
            service = "FedEx Ground",
            uncappedRetailerCostInRetailerCurrency = null,
            shippingLabelCost = null,
            purchasedParcels = listOf(),
        )
        val roundTripped = result.toRpcResponse(gson).toBuySwfRateResult()

        assertThat(roundTripped.shippingLabelCost).isNull()
        // The monolith skips enrolment on null rather than treating the field as absent, so an unset proto field
        // must not come back as zero.
        assertThat(roundTripped.uncappedRetailerCostInRetailerCurrency).isNull()
    }

    @Test
    fun `multi-parcel result preserves all parcels`() {
        val parcel1 = PurchasedParcel(trackingCode = "TRACK1")
        val parcel2 = PurchasedParcel(trackingCode = "TRACK2")
        val result = BuySwfRateResult(
            shipmentEvents = listOf(),
            carrier = "USPS",
            service = "Priority Mail",
            uncappedRetailerCostInRetailerCurrency = null,
            shippingLabelCost = null,
            purchasedParcels = listOf(parcel1, parcel2),
        )
        val roundTripped = result.toRpcResponse(gson).toBuySwfRateResult()

        assertThat(roundTripped.purchasedParcels).hasSize(2)
        assertThat(roundTripped.purchasedParcels[0].trackingCode).isEqualTo("TRACK1")
        assertThat(roundTripped.purchasedParcels[1].trackingCode).isEqualTo("TRACK2")
    }

    @Test
    fun `shipment event with inTransitAt and deliveredAt survives round-trip`() {
        val inTransitAt = DateTime(2026, 5, 1, 8, 0)
        val deliveredAt = DateTime(2026, 5, 3, 14, 30)
        val event = ShipmentEvent(
            token = Token.of("s_testship01", SHIPMENT),
            version = 2L,
            state = State.DELIVERED,
            inTransitAt = inTransitAt,
            deliveredAt = deliveredAt,
        )
        val result = BuySwfRateResult(
            shipmentEvents = listOf(event),
            carrier = "FedEx",
            service = "FedEx Home Delivery",
            uncappedRetailerCostInRetailerCurrency = null,
            shippingLabelCost = null,
            purchasedParcels = listOf(),
        )
        val roundTripped = result.toRpcResponse(gson).toBuySwfRateResult()

        val roundTrippedEvent = roundTripped.shipmentEvents.single()
        assertThat(roundTrippedEvent.inTransitAt?.millis).isEqualTo(inTransitAt.millis)
        assertThat(roundTrippedEvent.deliveredAt?.millis).isEqualTo(deliveredAt.millis)
    }
}
