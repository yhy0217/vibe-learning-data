package com.faire.shipments.rates

import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.email.EmailAddress
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Address
import com.faire.proto.data.FaireMoney
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Weight
import com.faire.proto.shipping.Parcel
import com.faire.proto.shipping.api.ShippingLabelPreferences.ShippingLabelSize
import com.faire.shipments.addresses.data.ExpandedAddress
import com.faire.shipments.addresses.data.ValidatedAddresses
import com.faire.shipments.purchase.DutiesBillTo
import com.faire.shipments.purchase.GetShippingRatesRequest
import com.faire.shipments.purchase.Incoterms
import com.faire.shipments.purchase.OrderShippingContext
import com.faire.shipments.purchase.ShipmentContentInfo
import com.faire.shipments.purchase.ShipmentPricingConfig
import com.faire.shipments.purchase.ShipmentPurchaserInformation
import com.faire.shipments.purchase.ShipmentReceiverInformation
import com.faire.shipments.purchase.ShippingPreferences
import com.faire.shipments.shipping_rates.data.CustomsItemData
import com.faire.shipping.proto.GetSwfRatesContentInfo
import com.faire.shipping.proto.GetSwfRatesExpandedAddress
import com.faire.shipping.proto.GetSwfRatesForReportingRpcRequest
import com.faire.shipping.proto.GetSwfRatesOrderShippingContext
import com.faire.shipping.proto.GetSwfRatesPricingConfig
import com.faire.shipping.proto.GetSwfRatesPurchaserInfo
import com.faire.shipping.proto.GetSwfRatesReceiverInfo
import com.faire.shipping.proto.GetSwfRatesRpcRequest
import com.faire.shipping.proto.GetSwfRatesValidatedAddresses
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class GetSwfRatesConversionsTest {

    private val fromAddress = ExpandedAddress(
        address = Address(
            name = "Brand Co",
            address1 = "123 Brand St",
            city = "Portland",
            state = "OR",
            postalCode = "97201",
            country = ISO3166Alpha3.USA.name,
        ),
        company = "Brand Co",
        email = "brand@example.com",
        phoneNumber = "555-0100",
        ownerName = "Brand Owner",
        vat = "VAT123",
        eori = "EORI456",
        gst = "GST789",
    )

    private val toAddress = ExpandedAddress(
        address = Address(
            name = "Retailer Shop",
            address1 = "456 Retailer Ave",
            city = "Seattle",
            state = "WA",
            postalCode = "98101",
            country = ISO3166Alpha3.USA.name,
        ),
        company = "Retailer Shop",
        email = "retailer@example.com",
        phoneNumber = "555-0200",
    )

    private val validatedAddresses = ValidatedAddresses(
        fromAddress = fromAddress,
        toAddress = toAddress,
    )

    private val parcel = Parcel(
        weight = Weight(weightValue = 2.5, weightUnit = MassUnit.POUNDS),
    )

    private val customsItem = CustomsItemData(
        description = "Handmade pottery",
        quantity = 3L,
        value = FaireMoney(amountCents = 4500L, currency = "USD"),
        weight = Weight(weightValue = 1.0, weightUnit = MassUnit.POUNDS),
        hsTariffNumber = "69120010",
        itemIdentifier = "POTTERY-001",
        originCountry = ISO3166Alpha3.USA,
    )

    private val contentInfo = ShipmentContentInfo(
        containsAlcohol = false,
        containsFoodAndBeverageProducts = true,
    )

    private val shipperInfo = ShipmentPurchaserInformation(
        userIdentifier = "b_brand123",
        eori = "EORI-BRAND",
        vat = "VAT-BRAND",
        contactEmail = "contact@brand.com",
        contactName = "Brand Contact",
    )

    private val receiverInfo = ShipmentReceiverInformation(
        userIdentifier = "r_retailer456",
        emailAddress = EmailAddress("retailer@shop.com"),
        eori = "EORI-RETAILER",
        vat = "VAT-RETAILER",
    )

    private val currencyConversionDateTime = DateTime(2026, 4, 1, 12, 0)

    private val orderContext = OrderShippingContext(
        externalReference = "bo_ref123",
        currency = CurrencyUnit.USD,
        shipperInformation = shipperInfo,
        receiverInformation = receiverInfo,
        currencyConversionDateTime = currencyConversionDateTime,
        invoiceNumber = "INV-001",
        contentDescription = "Handcrafted goods",
    )

    private val pricingConfig = ShipmentPricingConfig(
        dutiesTaxesAndFeesBilledTo = DutiesBillTo.FAIRE,
    )

    private val shippingPreferences = ShippingPreferences(
        signatureRequired = true,
        incoterms = Incoterms.DDP,
        labelFormat = "PDF",
        labelSize = ShippingLabelSize.SHIPPING_LABEL_SIZE_4X6,
    )

    private val fullRequest = GetShippingRatesRequest(
        validatedAddresses = validatedAddresses,
        parcels = listOf(parcel),
        customsItems = listOf(customsItem),
        contentInfo = contentInfo,
        orderContext = orderContext,
        isInternalShipment = false,
        pricingConfig = pricingConfig,
        shippingPreferences = shippingPreferences,
    )

    @Test
    fun `ExpandedAddress round-trips through GetSwfRatesExpandedAddress`() {
        val proto = fullRequest.toGetSwfRatesRpcRequest()
        val convertedRequest = proto.toGetShippingRatesRequest()

        val from = convertedRequest.validatedAddresses.fromAddress
        assertThat(from.address).isEqualTo(fromAddress.address)
        assertThat(from.company).isEqualTo(fromAddress.company)
        assertThat(from.email).isEqualTo(fromAddress.email)
        assertThat(from.phoneNumber).isEqualTo(fromAddress.phoneNumber)
        assertThat(from.ownerName).isEqualTo(fromAddress.ownerName)
        assertThat(from.vat).isEqualTo(fromAddress.vat)
        assertThat(from.eori).isEqualTo(fromAddress.eori)
        assertThat(from.gst).isEqualTo(fromAddress.gst)
    }

    @Test
    fun `CustomsItemData round-trips through GetSwfRatesCustomsItem`() {
        val proto = fullRequest.toGetSwfRatesRpcRequest()
        val convertedRequest = proto.toGetShippingRatesRequest()

        val item = convertedRequest.customsItems.single()
        assertThat(item.description).isEqualTo(customsItem.description)
        assertThat(item.quantity).isEqualTo(customsItem.quantity)
        assertThat(item.value).isEqualTo(customsItem.value)
        assertThat(item.weight).isEqualTo(customsItem.weight)
        assertThat(item.hsTariffNumber).isEqualTo(customsItem.hsTariffNumber)
        assertThat(item.itemIdentifier).isEqualTo(customsItem.itemIdentifier)
        assertThat(item.originCountry).isEqualTo(customsItem.originCountry)
    }

    @Test
    fun `ShipmentContentInfo round-trips through GetSwfRatesContentInfo`() {
        val proto = fullRequest.toGetSwfRatesRpcRequest()
        val convertedRequest = proto.toGetShippingRatesRequest()

        assertThat(convertedRequest.contentInfo.containsAlcohol).isEqualTo(contentInfo.containsAlcohol)
        assertThat(convertedRequest.contentInfo.containsFoodAndBeverageProducts)
            .isEqualTo(contentInfo.containsFoodAndBeverageProducts)
    }

    @Test
    fun `OrderShippingContext round-trips through GetSwfRatesOrderShippingContext`() {
        val proto = fullRequest.toGetSwfRatesRpcRequest()
        val convertedRequest = proto.toGetShippingRatesRequest()

        val ctx = convertedRequest.orderContext
        assertThat(ctx.externalReference).isEqualTo(orderContext.externalReference)
        assertThat(ctx.currency).isEqualTo(orderContext.currency)
        assertThat(ctx.currencyConversionDateTime?.millis)
            .isEqualTo(orderContext.currencyConversionDateTime?.millis)
        assertThat(ctx.invoiceNumber).isEqualTo(orderContext.invoiceNumber)
        assertThat(ctx.contentDescription).isEqualTo(orderContext.contentDescription)
    }

    @Test
    fun `ShipmentPurchaserInformation round-trips through GetSwfRatesPurchaserInfo`() {
        val proto = fullRequest.toGetSwfRatesRpcRequest()
        val convertedRequest = proto.toGetShippingRatesRequest()

        val shipper = convertedRequest.orderContext.shipperInformation
        assertThat(shipper.userIdentifier).isEqualTo(shipperInfo.userIdentifier)
        assertThat(shipper.contactEmail).isEqualTo(shipperInfo.contactEmail)
        assertThat(shipper.contactName).isEqualTo(shipperInfo.contactName)
    }

    @Test
    fun `ShipmentReceiverInformation round-trips through GetSwfRatesReceiverInfo`() {
        val proto = fullRequest.toGetSwfRatesRpcRequest()
        val convertedRequest = proto.toGetShippingRatesRequest()

        val receiver = convertedRequest.orderContext.receiverInformation
        assertThat(receiver.userIdentifier).isEqualTo(receiverInfo.userIdentifier)
        assertThat(receiver.emailAddress?.emailAddress).isEqualTo(receiverInfo.emailAddress?.emailAddress)
    }

    @Test
    fun `ShipmentPricingConfig dutiesBilledTo round-trips through GetSwfRatesPricingConfig`() {
        val proto = fullRequest.toGetSwfRatesRpcRequest()
        val convertedRequest = proto.toGetShippingRatesRequest()

        assertThat(convertedRequest.pricingConfig.dutiesTaxesAndFeesBilledTo)
            .isEqualTo(pricingConfig.dutiesTaxesAndFeesBilledTo)
    }

    @Test
    fun `ShippingPreferences round-trips through GetSwfRatesShippingPreferences`() {
        val proto = fullRequest.toGetSwfRatesRpcRequest()
        val convertedRequest = proto.toGetShippingRatesRequest()

        val prefs = convertedRequest.shippingPreferences
        assertThat(prefs.signatureRequired).isEqualTo(shippingPreferences.signatureRequired)
        assertThat(prefs.incoterms).isEqualTo(shippingPreferences.incoterms)
        assertThat(prefs.labelFormat).isEqualTo(shippingPreferences.labelFormat)
        assertThat(prefs.labelSize).isEqualTo(shippingPreferences.labelSize)
    }

    @Test
    fun `full GetShippingRatesRequest round-trips through GetSwfRatesRpcRequest`() {
        val proto = fullRequest.toGetSwfRatesRpcRequest()
        val convertedRequest = proto.toGetShippingRatesRequest()

        assertThat(convertedRequest.isInternalShipment).isEqualTo(fullRequest.isInternalShipment)
        assertThat(convertedRequest.parcels).isEqualTo(fullRequest.parcels)
        assertThat(convertedRequest.customsItems).hasSize(fullRequest.customsItems.size)
        assertThat(convertedRequest.validatedAddresses.fromAddress.company)
            .isEqualTo(fullRequest.validatedAddresses.fromAddress.company)
        assertThat(convertedRequest.validatedAddresses.toAddress.company)
            .isEqualTo(fullRequest.validatedAddresses.toAddress.company)
    }

    @Test
    fun `isFreeShipping true survives round-trip`() {
        val request = fullRequest.copy(
            orderContext = orderContext.copy(isFreeShipping = true),
        )
        val convertedRequest = request.toGetSwfRatesRpcRequest().toGetShippingRatesRequest()

        assertThat(convertedRequest.orderContext.isFreeShipping).isTrue()
    }

    @Test
    fun `isFreeShipping false survives round-trip`() {
        val request = fullRequest.copy(
            orderContext = orderContext.copy(isFreeShipping = false),
        )
        val convertedRequest = request.toGetSwfRatesRpcRequest().toGetShippingRatesRequest()

        assertThat(convertedRequest.orderContext.isFreeShipping).isFalse()
    }

    @Test
    fun `toGetShippingRatesRequest handles null optional fields with defaults`() {
        val minimalProto = GetSwfRatesRpcRequest(
            validatedAddresses = GetSwfRatesValidatedAddresses(
                fromAddress = GetSwfRatesExpandedAddress(
                    address = Address(country = ISO3166Alpha3.USA.name),
                    company = "Minimal Co",
                ),
                toAddress = GetSwfRatesExpandedAddress(
                    address = Address(country = ISO3166Alpha3.USA.name),
                    company = "Minimal Retailer",
                ),
            ),
            contentInfo = GetSwfRatesContentInfo(),
            orderContext = GetSwfRatesOrderShippingContext(
                shipperInformation = GetSwfRatesPurchaserInfo(userIdentifier = "b_minimal"),
                receiverInformation = GetSwfRatesReceiverInfo(userIdentifier = "r_minimal"),
            ),
            pricingConfig = GetSwfRatesPricingConfig(
                dutiesTaxesAndFeesBilledTo = DutiesBillTo.RETAILER.name,
            ),
        )

        val result = minimalProto.toGetShippingRatesRequest()

        assertThat(result.isInternalShipment).isFalse()
        assertThat(result.contentInfo.containsAlcohol).isFalse()
        assertThat(result.contentInfo.containsFoodAndBeverageProducts).isFalse()
        assertThat(result.shippingPreferences.signatureRequired).isFalse()
        assertThat(result.shippingPreferences.incoterms).isNull()
        assertThat(result.orderContext.receiverInformation.emailAddress).isNull()
        assertThat(result.pricingConfig.dutiesTaxesAndFeesBilledTo).isEqualTo(DutiesBillTo.RETAILER)
    }

    @Test
    fun `toGetSwfRatesRpcRequest handles request with no customs items`() {
        val requestWithNoCustoms = fullRequest.copy(customsItems = listOf())
        val proto = requestWithNoCustoms.toGetSwfRatesRpcRequest()

        assertThat(proto.customsItems).isEmpty()
    }

    @Test
    fun `DutiesBillTo all values survive round-trip`() {
        for (billTo in DutiesBillTo.entries) {
            val request = fullRequest.copy(
                pricingConfig = pricingConfig.copy(dutiesTaxesAndFeesBilledTo = billTo),
            )
            val proto = request.toGetSwfRatesRpcRequest()
            val convertedRequest = proto.toGetShippingRatesRequest()

            assertThat(convertedRequest.pricingConfig.dutiesTaxesAndFeesBilledTo).isEqualTo(billTo)
        }
    }

    @Test
    fun `Incoterms all values survive round-trip`() {
        for (incoterm in Incoterms.entries) {
            val request = fullRequest.copy(
                shippingPreferences = shippingPreferences.copy(incoterms = incoterm),
            )
            val proto = request.toGetSwfRatesRpcRequest()
            val convertedRequest = proto.toGetShippingRatesRequest()

            assertThat(convertedRequest.shippingPreferences.incoterms).isEqualTo(incoterm)
        }
    }

    @Test
    fun `null currencyConversionDateTime survives round-trip`() {
        val requestWithNullDateTime = fullRequest.copy(
            orderContext = orderContext.copy(currencyConversionDateTime = null),
        )
        val proto = requestWithNullDateTime.toGetSwfRatesRpcRequest()
        val convertedRequest = proto.toGetShippingRatesRequest()

        assertThat(convertedRequest.orderContext.currencyConversionDateTime).isNull()
    }

    @Test
    fun `GetSwfRatesForReporting request round-trips through the rpc request`() {
        val proto = toGetSwfRatesForReportingRpcRequest(
            brandToken = "b_brand123".toToken<BRAND>(),
            parcels = listOf(parcel),
            validatedAddresses = validatedAddresses,
            retailerToken = "r_retailer456".toToken<RETAILER>(),
            shouldFilter = false,
            brandCurrency = CurrencyUnit.of("EUR"),
            isInternal = true,
        )
        val converted = proto.toGetSwfRatesForReportingRequest()

        assertThat(converted.brandToken.id).isEqualTo("b_brand123")
        assertThat(converted.retailerToken.id).isEqualTo("r_retailer456")
        assertThat(converted.parcels).isEqualTo(listOf(parcel))
        assertThat(converted.validatedAddresses.fromAddress.company)
            .isEqualTo(validatedAddresses.fromAddress.company)
        assertThat(converted.validatedAddresses.toAddress.company)
            .isEqualTo(validatedAddresses.toAddress.company)
        assertThat(converted.shouldFilter).isFalse()
        assertThat(converted.brandCurrency).isEqualTo(CurrencyUnit.of("EUR"))
        assertThat(converted.isInternal).isTrue()
    }

    @Test
    fun `toGetSwfRatesForReportingRequest applies defaults for null optional fields`() {
        val minimalProto = GetSwfRatesForReportingRpcRequest(
            brandToken = "b_minimal",
            parcels = listOf(parcel),
            validatedAddresses = GetSwfRatesValidatedAddresses(
                fromAddress = GetSwfRatesExpandedAddress(
                    address = Address(country = ISO3166Alpha3.USA.name),
                    company = "Minimal Co",
                ),
                toAddress = GetSwfRatesExpandedAddress(
                    address = Address(country = ISO3166Alpha3.USA.name),
                    company = "Minimal Retailer",
                ),
            ),
            retailerToken = "r_minimal",
        )

        val result = minimalProto.toGetSwfRatesForReportingRequest()

        assertThat(result.shouldFilter).isTrue()
        assertThat(result.brandCurrency).isEqualTo(CurrencyUnit.USD)
        assertThat(result.isInternal).isFalse()
    }
}
