package com.faire.shipping.client.fake

import com.faire.address.Country
import com.faire.address.containsAllCountries
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.bpsToRate
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.test.ResettableFake
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.protos.toUnit
import com.faire.money.FakeConversionRateRetriever
import com.faire.money.FakeMoneyChanger
import com.faire.money.MoneyChanger
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Shipment
import com.faire.proto.data.ShippingApiVendor
import com.faire.proto.data.ShippingRate
import com.faire.proto.easypost.EasyPostAccount
import com.faire.proto.easypost.EasyPostCustomsInfo
import com.faire.proto.easypost.EasyPostCustomsItem
import com.faire.proto.easypost.EasyPostShipment
import com.faire.proto.measurements.MassUnit
import com.faire.proto.shipping.CarrierMessage
import com.faire.proto.shipping.Parcel
import com.faire.proto.shipping.api.BuyShipWithFaireShippingRateResponse.PurchasedParcel
import com.faire.settings.Settings
import com.faire.settings.ShipWithFaireSetting.SHIP_WITH_FAIRE_USER_FUNDED_SHIPPING_PRICING_POLICY_MARGIN_BPS
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.actions.definitions.client.toShipmentEventData
import com.faire.shipping.client.TestShippingTrackingFixtures
import com.faire.shipping.client.createEasyPostShipment
import com.faire.shipping.client.createOutboundShipment
import com.faire.shipping.proto.BuySwfRateRpcRequest
import com.faire.shipping.proto.BuySwfRateRpcResponse
import com.faire.shipping.proto.GetSwfRatesCustomsItem
import com.faire.shipping.proto.GetSwfRatesForReportingRpcRequest
import com.faire.shipping.proto.GetSwfRatesForReportingRpcResponse
import com.faire.shipping.proto.GetSwfRatesRpcRequest
import com.faire.shipping.proto.GetSwfRatesRpcResponse
import com.faire.shipping.proto.ShippingRPCServiceApisBuySwfRateBlockingServer
import com.faire.shipping.proto.ShippingRPCServiceApisClient
import com.faire.shipping.proto.ShippingRPCServiceApisGetSwfRatesBlockingServer
import com.faire.shipping.proto.ShippingRPCServiceApisGetSwfRatesForReportingBlockingServer
import com.faire.shipping.proto.ShippingRPCServiceApisGetSwfRatesUnfilteredBlockingServer
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.USD
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Vendor-agnostic fake for the Ship-with-Faire rate RPCs. Unconfigured, quotes the EasyPost-mirrored
 * multi-carrier defaults ([DEFAULT_CARRIER_RATES]); a test may narrow via [setRates] /
 * [setShippingRate]. One rate store backs both the quote (`GetSwfRates` / `GetSwfRatesUnfiltered`)
 * and the buy (`BuySwfRate`).
 */
@Singleton
class FakeSwfShippingRpc @Inject internal constructor(
    private val serviceEventFixture: ServiceEventFixture,
    private val settings: Settings,
    private val shipmentTrackerAnchors: FakeShipmentTrackerAnchors,
    conversionRateRetriever: FakeConversionRateRetriever,
    @Named("ShippingRpcRecorder") private val requestRecorder: FakeRpcClientRequestRecorder,
    private val gson: Gson,
) : ShippingRPCServiceApisGetSwfRatesBlockingServer,
    ShippingRPCServiceApisGetSwfRatesForReportingBlockingServer,
    ShippingRPCServiceApisGetSwfRatesUnfilteredBlockingServer,
    ShippingRPCServiceApisBuySwfRateBlockingServer,
    ResettableFake {

    private val moneyChanger: MoneyChanger = FakeMoneyChanger(conversionRateRetriever)

    private var rates: List<ShippingRate>? = null
    private var carrierMessages: List<CarrierMessage> = listOf()
    private var buyResponse: BuySwfRateRpcResponse? = null
    private val quotedOffers = mutableListOf<FakeQuotedOffer>()

    /**
     * Configures a single buyable rate; the drop-in replacement for `easyPostServiceApi.setShippingRate`.
     * [costCents] is a per-parcel vendor cost for carriers EasyPost merges by summing (e.g. USPS, DHL
     * Express) and an order-total for carriers EasyPost `formRates` treats as already-totaled (UPS,
     * UPS DAP, FedEx). When [currency] is omitted, the rate is quoted in the requesting order's
     * currency, the way the real service prices rates in the brand's currency.
     */
    fun setShippingRate(
        costCents: Long,
        currency: String? = null,
        carrier: String = DEFAULT_CARRIER_NAME,
        service: String = DEFAULT_SERVICE_NAME,
    ) {
        setRates(listOf(buyableRate(carrier = carrier, service = service, costCents = costCents, currency = currency)))
    }

    fun setRates(rates: List<ShippingRate>) {
        this.rates = rates
        clearQuotedParcelState()
    }

    fun setCarrierMessages(messages: List<CarrierMessage>) {
        carrierMessages = messages
    }

    /**
     * Restores the EasyPost-mirrored multi-carrier default ([DEFAULT_CARRIER_RATES]) after a test has
     * narrowed rates via [setRates] / [setShippingRate]. Unconfigured FakeSwf already returns this set.
     * Vendor USD costs FX-convert into the request currency; USPS / DHL quotes scale by parcel count
     * while UPS / FedEx stay flat order totals.
     */
    fun useDefaultCarrierRates() {
        setRates(DEFAULT_CARRIER_RATES)
    }

    fun setBuyResponse(response: BuySwfRateRpcResponse) {
        buyResponse = response
    }

    fun takeGetSwfRatesRequests(): List<GetSwfRatesRpcRequest> =
        requestRecorder.takeRequests(ShippingRPCServiceApisClient::GetSwfRates)

    fun takeGetSwfRatesUnfilteredRequests(): List<GetSwfRatesRpcRequest> =
        requestRecorder.takeRequests(ShippingRPCServiceApisClient::GetSwfRatesUnfiltered)

    fun takeBuySwfRateRequests(): List<BuySwfRateRpcRequest> =
        requestRecorder.takeRequests(ShippingRPCServiceApisClient::BuySwfRate)

    fun takeGetSwfRatesForReportingRequests(): List<GetSwfRatesForReportingRpcRequest> =
        requestRecorder.takeRequests(ShippingRPCServiceApisClient::GetSwfRatesForReporting)

    override fun GetSwfRates(request: GetSwfRatesRpcRequest): GetSwfRatesRpcResponse {
        requestRecorder.recordRequestAndThrowIfSet(ShippingRPCServiceApisClient::GetSwfRates, request)
        val response = ratesResponse(request.orderContext?.currency, request.parcels.size)
        rememberQuotedOffers(response.rates, request)
        return response
    }

    override fun GetSwfRatesUnfiltered(request: GetSwfRatesRpcRequest): GetSwfRatesRpcResponse {
        requestRecorder.recordRequestAndThrowIfSet(ShippingRPCServiceApisClient::GetSwfRatesUnfiltered, request)
        val response = ratesResponse(request.orderContext?.currency, request.parcels.size)
        rememberQuotedOffers(response.rates, request)
        return response
    }

    override fun GetSwfRatesForReporting(
        request: GetSwfRatesForReportingRpcRequest,
    ): GetSwfRatesForReportingRpcResponse {
        requestRecorder.recordRequestAndThrowIfSet(ShippingRPCServiceApisClient::GetSwfRatesForReporting, request)
        val brandToken = request.brandToken?.toToken<BRAND>()
        val currency = request.brandCurrency ?: DEFAULT_CURRENCY
        return GetSwfRatesForReportingRpcResponse(
            rates = activeRates()
                .map {
                    it.withParcelCount(request.parcels.size)
                        .withCurrency(currency)
                        .withReportingUserFundedMargin(brandToken)
                },
            messages = carrierMessages,
        )
    }

    override fun BuySwfRate(request: BuySwfRateRpcRequest): BuySwfRateRpcResponse {
        requestRecorder.recordRequestAndThrowIfSet(ShippingRPCServiceApisClient::BuySwfRate, request)
        val configuredResponse = buyResponse
        if (configuredResponse != null) {
            return configuredResponse
        }

        val buyData = request.buyData
        val quotedOffer = selectedQuotedOffer(request) ?: quotedOffers.lastOrNull()
        val rate = quotedOffer?.rate ?: selectedConfiguredRate(request)
        val brandToken = request.brandToken?.toToken<BRAND>()
        val quotedParcels = (quotedOffer?.parcels ?: defaultQuotedParcels()).sharedAcrossParcelsIfDhlExpress(rate)
        val brandCurrency = CurrencyUnit.of(request.brandCurrency?.name ?: DEFAULT_CURRENCY)
        val totalLabelCost = rate.cost ?: FaireMoney(amountCents = DEFAULT_RATE_CENTS, currency = DEFAULT_CURRENCY)
        // RealShipmentService converts the EasyPost/vendor label cost into brand + USD minors before
        // writing the shipment; mirror that so covered-cost / faire-cost asserts match EasyPost.
        val totalLabelCostBrand = moneyChanger.convert(totalLabelCost, brandCurrency)
        val totalLabelCostUsd = moneyChanger.convert(totalLabelCost, USD)
        val parcelLabelCostsBrand = totalLabelCostBrand.parcelLabelCosts(rate, quotedParcels.size)
        val parcelLabelCostsUsd = totalLabelCostUsd.parcelLabelCosts(rate, quotedParcels.size)
        // RealShipmentService zeroes the S&H cost when the order is not eligible for it
        // (e.g. brand-funded free shipping), even if the buy request carries one.
        val handlingMinor = buyData?.shippingAndHandlingCost?.amountCents
            ?.let { if (request.isEligibleForPackagingAndHandlingCost == true) it else 0L }
        // The order's single S&H cost is distributed across the bought shipments the way
        // RealShipmentService.distributeShipmentCosts does, not applied in full to each parcel.
        var remainingHandlingMinor = handlingMinor ?: 0L
        val customsInfo = shapeEasyPostCustomsInfo(quotedOffer?.customs ?: FakeQuotedCustoms.EMPTY)
        val shipmentEvents = quotedParcels.mapIndexed { i, quotedParcel ->
            val parcelHandlingMinor = remainingHandlingMinor / (quotedParcels.size - i)
            remainingHandlingMinor -= parcelHandlingMinor
            val parcelLabelCostBrand = parcelLabelCostsBrand[i]
            val parcelLabelCostUsd = parcelLabelCostsUsd[i]
            val shipmentToken: Token<SHIPMENT> = serviceEventFixture.tokenGenerator.generateToken(SHIPMENT)
            val easyPostShipmentId = "shp_fake_${shipmentToken.id}"
            val shipmentEvent = serviceEventFixture.createOutboundShipment(
                shipmentToken = shipmentToken,
                owningEntityIdentifier = brandToken,
                originAddressToken = request.originAddressToken?.toToken<ADDRESS>(),
                destinationAddressToken = request.destinationAddressToken?.toToken<ADDRESS>(),
                isShipWithFaire = true,
                fulfillmentMethod = Shipment.FulfillmentMethod.SHIP_WITH_FAIRE,
                labelPurchasedBy = Shipment.LabelPurchasedBy.FAIRE,
                provider = ShipmentCarrier.carrierFromString(buyData?.carrierName ?: rate.carrierName),
                service = buyData?.serviceName ?: rate.serviceName,
                brandCurrency = brandCurrency.code,
                retailerCurrency = request.retailerCurrency?.name ?: DEFAULT_CURRENCY,
                reportedCostBrandMinor = null,
                trackingCode = quotedParcel.trackingCode,
                shippingLabelUrl = quotedParcel.shippingLabelUrl,
                // A SHIP_WITH_FAIRE shipment only finalizes its costs once both Faire-cost fields are set.
                faireCostBrandMinor = parcelLabelCostBrand.amountCents,
                faireCostUsdMinor = parcelLabelCostUsd.amountCents,
                packagingAndHandlingFeeBrandMinor = if (handlingMinor == null) null else parcelHandlingMinor,
                coveredCostShownBrandMinor = coveredCostShownBrandMinor(
                    marginRate = userFundedShippingMarginRate(
                        isFreeShipping = request.isFreeShipping == true,
                        brandToken = brandToken,
                        rate = rate,
                    ),
                    labelCostMinor = parcelLabelCostBrand.amountCents ?: 0L,
                    handlingMinor = parcelHandlingMinor,
                ),
                // The legacy EasyPost path defaults every non-GBR→GBR shipment to DDU; the SWF buy
                // mirrors that so downstream incoterm reads stay non-null.
                incoterm = DEFAULT_INCOTERM,
                vendorReference = quotedParcel.vendorReference,
                shippingLabelPrintingPreference = request.shippingLabelPrintingPreference,
                easyPostShipmentId = easyPostShipmentId,
            )
            serviceEventFixture.createEasyPostShipment(
                shipmentId = easyPostShipmentId,
                customsInfo = customsInfo,
                account = EasyPostAccount.FAIRE,
            )
            shipmentTrackerAnchors.recordShipmentCreated(
                shipmentEvent.token,
                serviceEventFixture.clock.currentDateTime(),
            )
            shipmentEvent.toShipmentEventData(gson)
        }
        return BuySwfRateRpcResponse(
            shipmentEvents = shipmentEvents,
            carrier = buyData?.carrierName ?: rate.carrierName,
            service = buyData?.serviceName ?: rate.serviceName,
            shippingLabelCost = totalLabelCostBrand,
            // Mirror the replicated shipments so callers that read purchased parcels see consistent labels.
            purchasedParcels = quotedParcels.map { quotedParcel ->
                PurchasedParcel(
                    trackingCode = quotedParcel.trackingCode,
                    shippingLabelUrl = quotedParcel.shippingLabelUrl,
                    signatureRequired = request.isSignatureRequired == true,
                )
            },
        )
    }

    override fun reset() {
        rates = null
        carrierMessages = listOf()
        buyResponse = null
        clearQuotedParcelState()
    }

    private fun activeRates(): List<ShippingRate> = rates ?: DEFAULT_CARRIER_RATES

    private fun ratesResponse(currency: String?, requestedParcelCount: Int): GetSwfRatesRpcResponse =
        GetSwfRatesRpcResponse(
            rates = activeRates()
                .map {
                    // Scale in vendor currency first so FX originals match the merged total, then
                    // convert when the request names a currency; otherwise keep explicit vendor
                    // currencies and fill nulls with USD (setShippingRate without a currency).
                    val scaled = it.withParcelCount(requestedParcelCount)
                    if (currency != null) scaled.withCurrency(currency) else scaled.fillNullCurrency(DEFAULT_CURRENCY)
                },
            messages = carrierMessages,
        )

    // The rate being bought, matched by the apiVendorRateId the caller echoes back, then carrier +
    // service among the quoted rates. Quoted rates can share one vendor order id (an EasyPost order
    // quotes many rates), so the order-id lookup is only a fallback.
    private fun selectedQuotedOffer(request: BuySwfRateRpcRequest): FakeQuotedOffer? {
        val buyData = request.buyData
        val rateId = buyData?.apiVendorRateId
        val orderId = buyData?.apiVendorOrderId
        return rateId?.let { id -> quotedOffers.lastOrNull { it.rate.apiVendorRateId == id } }
            ?: quotedOffers.lastOrNull {
                it.rate.carrierName == buyData?.carrierName && it.rate.serviceName == buyData?.serviceName
            }
            ?: orderId?.let { id -> quotedOffers.lastOrNull { it.rate.apiVendorOrderId == id } }
    }

    private fun selectedConfiguredRate(request: BuySwfRateRpcRequest): ShippingRate {
        val buyData = request.buyData
        val available = activeRates()
            .map { it.withCurrency(request.brandCurrency?.name ?: DEFAULT_CURRENCY) }
        return available.firstOrNull { it.apiVendorRateId != null && it.apiVendorRateId == buyData?.apiVendorRateId }
            ?: available.firstOrNull { it.carrierName == buyData?.carrierName && it.serviceName == buyData?.serviceName }
            ?: available.first()
    }

    private fun rememberQuotedOffers(rates: List<ShippingRate>, request: GetSwfRatesRpcRequest) {
        val quotedParcels = fakeQuotedParcels(request.parcels)
        val quotedCustoms = FakeQuotedCustoms(
            customsItems = request.customsItems,
            contentDescription = request.orderContext?.contentDescription,
            fromCountry = request.validatedAddresses?.fromAddress?.address?.country?.let { Country.fromIsoCode(it) },
            toCountry = request.validatedAddresses?.toAddress?.address?.country?.let { Country.fromIsoCode(it) },
        )
        for (rate in rates) {
            quotedOffers.add(
                FakeQuotedOffer(
                    rate = rate,
                    parcels = quotedParcels,
                    customs = quotedCustoms,
                ),
            )
        }
    }

    private fun shapeEasyPostCustomsInfo(quoted: FakeQuotedCustoms): EasyPostCustomsInfo? {
        val fromCountry = quoted.fromCountry
        val toCountry = quoted.toCountry
        val isIntraEuShipment = fromCountry != null &&
            toCountry != null &&
            fromCountry != toCountry &&
            CountryGroup.EUROPEAN_UNION.containsAllCountries(fromCountry, toCountry)
        if (quoted.customsItems.isEmpty() && !isIntraEuShipment) {
            return null
        }

        val customsItems = if (quoted.customsItems.isEmpty() && isIntraEuShipment) {
            listOf()
        } else {
            quoted.customsItems.map { it.toEasyPostCustomsItem() }
        }

        return EasyPostCustomsInfo(
            contents_type = "merchandise",
            contents_explanation = quoted.contentDescription,
            restriction_type = "none",
            eel_pfc = "NOEEI 30.37(a)",
            customs_items = customsItems,
        )
    }

    private fun GetSwfRatesCustomsItem.toEasyPostCustomsItem(): EasyPostCustomsItem {
        val value = checkNotNull(value_) { "customsItem.value is required" }
        return EasyPostCustomsItem(
            code = itemIdentifier,
            description = description,
            origin_country = originCountry?.let { Country.fromIsoCode(it)?.iso3166alpha2?.name },
            weight = weight?.let { itemWeight ->
                itemWeight.copy(weightUnit = itemWeight.weightUnit ?: MassUnit.POUNDS)
                    .toUnit(MassUnit.OUNCES)
                    .weightValue
                    ?.toFloat()
            },
            quantity = quantity?.toFloat(),
            hs_tariff_number = hsTariffNumber,
            value_ = value.amountCents?.let { it / 100f },
            currency = value.currency,
        )
    }

    private fun clearQuotedParcelState() {
        quotedOffers.clear()
    }

    // Null currency adopts the request currency at the same minor amount (setShippingRate without
    // currency). Explicit vendor currencies (DEFAULT_CARRIER_RATES' USD) FX-convert into the
    // request currency the way RealShippingRateAdjuster converts EasyPost quotes.
    private fun ShippingRate.withCurrency(currency: String): ShippingRate {
        return copy(
            cost = cost?.toQuoteCurrency(currency),
            listCost = listCost?.toQuoteCurrency(currency),
            retailCost = retailCost?.toQuoteCurrency(currency),
            faireCost = faireCost?.toQuoteCurrency(currency),
            faireUnInflatedCost = faireUnInflatedCost?.toQuoteCurrency(currency),
        )
    }

    private fun ShippingRate.fillNullCurrency(currency: String): ShippingRate {
        return copy(
            cost = cost?.fillNullCurrency(currency),
            listCost = listCost?.fillNullCurrency(currency),
            retailCost = retailCost?.fillNullCurrency(currency),
            faireCost = faireCost?.fillNullCurrency(currency),
            faireUnInflatedCost = faireUnInflatedCost?.fillNullCurrency(currency),
        )
    }

    private fun ShippingRate.withReportingUserFundedMargin(brandToken: Token<BRAND>?): ShippingRate {
        val marginRate = userFundedShippingMarginRate(
            isFreeShipping = false,
            brandToken = brandToken,
            rate = this,
        )
        if (marginRate == 0.0) return this

        val baseCost = cost ?: return this
        val baseCostCents = baseCost.amountCents ?: return this
        val adjustedCostCents = BigDecimal.valueOf(baseCostCents)
            .multiply(BigDecimal.valueOf(1.0 + marginRate))
            .setScale(0, RoundingMode.HALF_EVEN)
            .toLong()
        return copy(cost = baseCost.copy(amountCents = adjustedCostCents))
    }

    private fun FaireMoney.toQuoteCurrency(currency: String): FaireMoney {
        if (this.currency == null) return copy(currency = currency)
        if (this.currency == currency) return this
        return moneyChanger.convert(this, CurrencyUnit.of(currency))
    }

    private fun FaireMoney.fillNullCurrency(currency: String): FaireMoney {
        return if (this.currency == null) copy(currency = currency) else this
    }

    // EasyPost quotes one per-parcel rate then adjustAndMergeRates sums them for carriers like
    // USPS. UPS / UPS DAP / FedEx rates are order totals that formRates divides across parcels
    // before merge sums them back, so the quote stays flat. FedEx buys still put the full label
    // cost on the first shipment only.
    private fun ShippingRate.withParcelCount(parcelCount: Int): ShippingRate {
        if (usesOrderTotalQuoteCost()) return this

        val multiplier = parcelCount.coerceAtLeast(DEFAULT_PARCEL_COUNT).toLong()
        if (multiplier == 1L) return this

        return copy(
            cost = cost?.times(multiplier),
            listCost = listCost?.times(multiplier),
            retailCost = retailCost?.times(multiplier),
            faireCost = faireCost?.times(multiplier),
            faireUnInflatedCost = faireUnInflatedCost?.times(multiplier),
        )
    }

    private fun ShippingRate.usesOrderTotalQuoteCost(): Boolean {
        val carrier = ShipmentCarrier.fromEasyPostString(carrierName)
        return carrier == ShipmentCarrier.FEDEX ||
            carrier == ShipmentCarrier.UPS ||
            carrier == ShipmentCarrier.UPS_DAP
    }

    private fun ShippingRate.usesFirstShipmentOnlyLabelCost(): Boolean =
        ShipmentCarrier.fromEasyPostString(carrierName) == ShipmentCarrier.FEDEX

    private fun FaireMoney.times(multiplier: Long): FaireMoney {
        return copy(
            amountCents = amountCents?.times(multiplier),
            originalAmountCents = originalAmountCents?.times(multiplier),
        )
    }

    private fun FaireMoney.parcelLabelCosts(rate: ShippingRate, parcelCount: Int): List<FaireMoney> {
        val count = parcelCount.coerceAtLeast(DEFAULT_PARCEL_COUNT)
        if (rate.usesFirstShipmentOnlyLabelCost()) {
            val zero = copy(amountCents = 0L)
            return List(count) { index -> if (index == 0) this else zero }
        }
        val perParcel = copy(amountCents = amountCents?.div(count.toLong()))
        return List(count) { perParcel }
    }

    private fun userFundedShippingMarginRate(
        isFreeShipping: Boolean,
        brandToken: Token<BRAND>?,
        rate: ShippingRate,
    ): Double {
        if (isFreeShipping || brandToken == null || !rate.qualifiesForUserFundedShippingMargin()) return 0.0

        return settings.get(brandToken, SHIP_WITH_FAIRE_USER_FUNDED_SHIPPING_PRICING_POLICY_MARGIN_BPS).bpsToRate()
    }

    private fun ShippingRate.qualifiesForUserFundedShippingMargin(): Boolean {
        val carrier = ShipmentCarrier.fromEasyPostString(carrierName)
        return listCost != null &&
            carrier != ShipmentCarrier.USPS &&
            carrier != ShipmentCarrier.UPS_DAP &&
            !qualifiesForFedExFullDiscount(carrier, serviceName)
    }

    private fun qualifiesForFedExFullDiscount(carrier: ShipmentCarrier?, serviceName: String?): Boolean {
        return carrier == ShipmentCarrier.FEDEX && serviceName in FEDEX_SERVICES_WITH_FULL_DISCOUNT
    }

    private fun coveredCostShownBrandMinor(marginRate: Double, labelCostMinor: Long, handlingMinor: Long): Long {
        val adjustedLabelMinor = BigDecimal.valueOf(labelCostMinor)
            .multiply(BigDecimal.valueOf(1.0 + marginRate))
            .setScale(0, RoundingMode.HALF_EVEN)
            .toLong()
        return adjustedLabelMinor + handlingMinor
    }

    private fun fakeQuotedParcels(parcels: List<Parcel>): List<FakeQuotedParcel> =
        List(parcels.size.coerceAtLeast(DEFAULT_PARCEL_COUNT)) { index ->
            fakeQuotedParcel(index, parcels.getOrNull(index)?.vendorReference)
        }

    // DHL Express multi-parcel buys only stamp the first EasyPost shipment; toShippableParcel then
    // copies that tracking code + label onto the rest.
    private fun List<FakeQuotedParcel>.sharedAcrossParcelsIfDhlExpress(rate: ShippingRate): List<FakeQuotedParcel> {
        if (rate.carrierName != DHL_EXPRESS_CARRIER_NAME || isEmpty()) return this
        val shared = first()
        return map { it.copy(trackingCode = shared.trackingCode, shippingLabelUrl = shared.shippingLabelUrl) }
    }

    private fun defaultQuotedParcels(): List<FakeQuotedParcel> = listOf(fakeQuotedParcel(index = 0))

    private fun fakeQuotedParcel(index: Int, vendorReference: String? = null): FakeQuotedParcel =
        FakeQuotedParcel(
            trackingCode = FAKE_TEST_TRACKING_CODES[index % FAKE_TEST_TRACKING_CODES.size],
            shippingLabelUrl = "$FAKE_SHIPPING_LABEL_URL_PREFIX${index + 1}",
            vendorReference = vendorReference,
        )

    private fun defaultRate(currency: String?): ShippingRate =
        buyableRate(DEFAULT_CARRIER_NAME, DEFAULT_SERVICE_NAME, DEFAULT_RATE_CENTS, currency ?: DEFAULT_CURRENCY)

    private fun buyableRate(carrier: String, service: String, costCents: Long, currency: String?): ShippingRate =
        ShippingRate(
            carrierName = carrier,
            serviceName = service,
            cost = FaireMoney(amountCents = costCents, currency = currency),
            listCost = FaireMoney(amountCents = costCents + LIST_RATE_MARKUP_CENTS, currency = currency),
            retailCost = FaireMoney(amountCents = costCents + RETAIL_RATE_MARKUP_CENTS, currency = currency),
            faireCost = FaireMoney(amountCents = costCents, currency = currency),
            faireUnInflatedCost = FaireMoney(amountCents = costCents, currency = currency),
            // ShipmentApiV3 rejects buying a quote with no vendor identifiers, so every rate carries them.
            apiVendor = ShippingApiVendor.EASYPOST,
            apiVendorOrderId = DEFAULT_API_VENDOR_ORDER_ID,
            apiVendorRateId = DEFAULT_API_VENDOR_RATE_ID,
        )

    companion object {
        const val FEDEX_EXPRESS_SAVER_SERVICE = "FEDEX_EXPRESS_SAVER"

        // Mirrors FakeEasyPostServiceApi default available rates (same carriers, services, and costs).
        const val USPS_RATE_CENTS = 1_00L
        const val USPS_LIST_RATE_CENTS = 1_50L
        const val USPS_RETAIL_RATE_CENTS = 2_00L
        const val FEDEX_RATE_CENTS = 1_23L
        const val FEDEX_LIST_RATE_CENTS = 1_87L
        const val FEDEX_RETAIL_RATE_CENTS = 2_00L
        const val UPS_RATE_CENTS = 1_00L
        const val UPS_LIST_RATE_CENTS = 1_50L
        const val UPS_RETAIL_RATE_CENTS = 1_00L

        // Each rate carries a distinct apiVendorRateId so a buy selects unambiguously.
        val STANDARD_USPS_RATE = carrierRate(
            carrier = "USPS",
            service = "USPS",
            vendorRateId = "USPS",
            costCents = USPS_RATE_CENTS,
            listCents = USPS_LIST_RATE_CENTS,
            retailCents = USPS_RETAIL_RATE_CENTS,
        )
        val STANDARD_USPS_PRIORITY_RATE = carrierRate(
            carrier = "USPS",
            service = "Priority",
            vendorRateId = "USPS_PRIORITY",
            costCents = USPS_RATE_CENTS,
            listCents = USPS_LIST_RATE_CENTS,
            retailCents = USPS_RETAIL_RATE_CENTS,
        )
        val STANDARD_USPS_FIRST_RATE = carrierRate(
            carrier = "USPS",
            service = "First",
            vendorRateId = "USPS_FIRST",
            costCents = USPS_RATE_CENTS,
            listCents = USPS_LIST_RATE_CENTS,
            retailCents = USPS_RETAIL_RATE_CENTS,
        )
        val STANDARD_FEDEX_RATE = carrierRate(
            carrier = "FedEx",
            service = "FEDEX_GROUND",
            vendorRateId = "FEDEX",
            costCents = FEDEX_RATE_CENTS,
            listCents = FEDEX_LIST_RATE_CENTS,
            retailCents = FEDEX_RETAIL_RATE_CENTS,
        )
        val FEDEX_EXPRESS_SAVER_RATE = carrierRate(
            carrier = "FedEx",
            service = FEDEX_EXPRESS_SAVER_SERVICE,
            vendorRateId = FEDEX_EXPRESS_SAVER_SERVICE,
            costCents = FEDEX_RATE_CENTS,
            listCents = FEDEX_LIST_RATE_CENTS,
            retailCents = FEDEX_RETAIL_RATE_CENTS,
        )
        val STANDARD_UPS_RATE = carrierRate(
            carrier = "UPS",
            service = "Ground",
            vendorRateId = "UPS",
            costCents = UPS_RATE_CENTS,
            listCents = UPS_LIST_RATE_CENTS,
            retailCents = UPS_RETAIL_RATE_CENTS,
        )
        val STANDARD_UPS_SAVER_RATE = carrierRate(
            carrier = "UPS",
            service = "UPSSaver",
            vendorRateId = "UPSSaver",
            costCents = UPS_RATE_CENTS,
            listCents = UPS_LIST_RATE_CENTS,
            retailCents = UPS_RETAIL_RATE_CENTS,
        )

        val DEFAULT_CARRIER_RATES: List<ShippingRate> = listOf(
            STANDARD_USPS_RATE,
            STANDARD_USPS_PRIORITY_RATE,
            STANDARD_USPS_FIRST_RATE,
            STANDARD_FEDEX_RATE,
            FEDEX_EXPRESS_SAVER_RATE,
            STANDARD_UPS_RATE,
            STANDARD_UPS_SAVER_RATE,
        )

        private const val DEFAULT_CARRIER_NAME = "USPS"
        private const val DEFAULT_SERVICE_NAME = "USPS"
        private const val DEFAULT_CURRENCY = "USD"
        private const val DEFAULT_PARCEL_COUNT = 1
        private const val DEFAULT_RATE_CENTS = USPS_RATE_CENTS
        private const val LIST_RATE_MARKUP_CENTS = 50L
        private const val RETAIL_RATE_MARKUP_CENTS = 1_00L
        private const val DEFAULT_API_VENDOR_ORDER_ID = "fake_swf_vendor_order_id"
        private const val DEFAULT_API_VENDOR_RATE_ID = "fake_swf_vendor_rate_id"
        private const val FAKE_SHIPPING_LABEL_URL_PREFIX =
            "https://easypost-files.s3-us-west-2.amazonaws.com/files/labels/"
        private const val DHL_EXPRESS_CARRIER_NAME = "DHLExpress"
        private val FAKE_TEST_TRACKING_CODES = TestShippingTrackingFixtures.TEST_TRACKING_CODES
        private val DEFAULT_INCOTERM = EasyPostShipment.Options.Incoterms.DDU
        private val FEDEX_SERVICES_WITH_FULL_DISCOUNT = setOf(
            "INTERNATIONAL_ECONOMY",
            "INTERNATIONAL_PRIORITY",
            "FEDEX_INTERNATIONAL_CONNECT_PLUS",
        )

        private fun carrierRate(
            carrier: String,
            service: String,
            vendorRateId: String,
            costCents: Long,
            listCents: Long,
            retailCents: Long?,
        ): ShippingRate = ShippingRate(
            carrierName = carrier,
            serviceName = service,
            cost = FaireMoney(amountCents = costCents, currency = DEFAULT_CURRENCY),
            listCost = FaireMoney(amountCents = listCents, currency = DEFAULT_CURRENCY),
            retailCost = retailCents?.let { FaireMoney(amountCents = it, currency = DEFAULT_CURRENCY) },
            faireCost = FaireMoney(amountCents = costCents, currency = DEFAULT_CURRENCY),
            faireUnInflatedCost = FaireMoney(amountCents = costCents, currency = DEFAULT_CURRENCY),
            apiVendor = ShippingApiVendor.EASYPOST,
            apiVendorOrderId = DEFAULT_API_VENDOR_ORDER_ID,
            apiVendorRateId = vendorRateId,
        )
    }

    private data class FakeQuotedParcel(
        val trackingCode: String,
        val shippingLabelUrl: String,
        val vendorReference: String? = null,
    )

    private data class FakeQuotedCustoms(
        val customsItems: List<GetSwfRatesCustomsItem>,
        val contentDescription: String?,
        val fromCountry: Country?,
        val toCountry: Country?,
    ) {
        companion object {
            val EMPTY = FakeQuotedCustoms(
                customsItems = listOf(),
                contentDescription = null,
                fromCountry = null,
                toCountry = null,
            )
        }
    }

    private data class FakeQuotedOffer(
        val rate: ShippingRate,
        val parcels: List<FakeQuotedParcel>,
        val customs: FakeQuotedCustoms,
    )
}
