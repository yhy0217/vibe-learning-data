package com.faire.shipping.client.fake

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.grpc.FakeRpcClientRequestRecorder
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.env.FakeEnvModule
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventsModule
import com.faire.core.gson.adapters.CommonGsonAdaptersModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClockModule
import com.faire.persistence.FakeTransactor
import com.faire.persistence.Transactor
import com.faire.proto.data.Address
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Shipment
import com.faire.proto.data.ShippingRate
import com.faire.proto.easypost.EasyPostShipment
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Weight
import com.faire.proto.shipping.CarrierMessage
import com.faire.proto.shipping.Parcel
import com.faire.settings.FakeSettings
import com.faire.settings.ShipWithFaireSetting
import com.faire.shipments.CoreShipmentSetting
import com.faire.shipments.ShipmentCarrier
import com.faire.shipping.client.FakeShippingClientTestModule
import com.faire.shipping.client.easyPostShipmentForIdOrNull
import com.faire.shipping.client.singleShipmentOrNull
import com.faire.shipping.proto.BuySwfRateBuyData
import com.faire.shipping.proto.BuySwfRateRpcRequest
import com.faire.shipping.proto.BuySwfRateRpcResponse
import com.faire.shipping.proto.GetSwfRatesCustomsItem
import com.faire.shipping.proto.GetSwfRatesExpandedAddress
import com.faire.shipping.proto.GetSwfRatesForReportingRpcRequest
import com.faire.shipping.proto.GetSwfRatesOrderShippingContext
import com.faire.shipping.proto.GetSwfRatesRpcRequest
import com.faire.shipping.proto.GetSwfRatesValidatedAddresses
import com.faire.shipping.proto.ShippingRPCServiceApisClient
import com.faire.tracer.TestTracerModule
import jakarta.inject.Inject
import jakarta.inject.Named
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import com.faire.proto.currency.CurrencyUnit as ProtoCurrencyUnit

@MiskTest(startService = false)
@TagProductArea(ProductArea.SHIPPING)
internal class FakeSwfShippingRpcTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(TestClockModule())
            install(TestEventsModule())
            install(TestTracerModule)
            install(FakeEnvModule)
            install(CommonGsonAdaptersModule)
            install(FakeShippingClientTestModule)
            install(FakeSettings.createModule(definitions = setOf(CoreShipmentSetting, ShipWithFaireSetting)))
            bind<Transactor>().toInstance(FakeTransactor)
        }
    }

    @Inject
    private lateinit var swfShippingRpc: FakeSwfShippingRpc

    @Inject
    @field:Named("ShippingRpcRecorder")
    private lateinit var requestRecorder: FakeRpcClientRequestRecorder

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Test
    fun `GetSwfRates returns the EasyPost-mirrored multi-carrier defaults when nothing is configured`() {
        val response = swfShippingRpc.GetSwfRates(GetSwfRatesRpcRequest())

        assertThat(response.rates.mapToSet { it.carrierName }).containsExactlyInAnyOrder("USPS", "FedEx", "UPS")
        val usps = response.rates.single { it.carrierName == "USPS" && it.serviceName == "USPS" }
        assertThat(usps.cost).isEqualTo(FaireMoney(amountCents = 1_00L, currency = "USD"))
        assertThat(usps.apiVendorRateId).isNotNull()
        assertThat(response.messages).isEmpty()
    }

    @Test
    fun `vendor USD quotes FX-convert into the request order-context currency`() {
        val request = GetSwfRatesRpcRequest(
            orderContext = GetSwfRatesOrderShippingContext(currency = "EUR"),
        )

        val usps = swfShippingRpc.GetSwfRates(request).rates
            .single { it.carrierName == "USPS" && it.serviceName == "USPS" }

        // DEFAULT_FAKE_RATES: USD -> EUR = 0.8; $1.00 USPS -> €0.80
        assertThat(usps.cost).isEqualTo(
            FaireMoney(
                amountCents = 80L,
                currency = "EUR",
                originalAmountCents = 1_00L,
                originalCurrency = "USD",
            ),
        )

        swfShippingRpc.setShippingRate(costCents = 10_00L, currency = "USD")
        val configured = swfShippingRpc.GetSwfRates(
            GetSwfRatesRpcRequest(orderContext = GetSwfRatesOrderShippingContext(currency = "GBP")),
        ).rates.single()
        // DEFAULT_FAKE_RATES: USD -> GBP = 0.7
        assertThat(configured.cost).isEqualTo(
            FaireMoney(
                amountCents = 7_00L,
                currency = "GBP",
                originalAmountCents = 10_00L,
                originalCurrency = "USD",
            ),
        )
    }

    @Test
    fun `setShippingRate without a currency quotes in the request order-context currency`() {
        swfShippingRpc.setShippingRate(costCents = 10_00L)

        val rate = swfShippingRpc.GetSwfRates(
            GetSwfRatesRpcRequest(orderContext = GetSwfRatesOrderShippingContext(currency = "GBP")),
        ).rates.single()

        with(rate) {
            assertThat(cost).isEqualTo(FaireMoney(amountCents = 10_00L, currency = "GBP"))
            assertThat(listCost?.currency).isEqualTo("GBP")
            assertThat(retailCost?.currency).isEqualTo("GBP")
        }
    }

    @Test
    fun `useDefaultCarrierRates restores the multi-carrier defaults after rates are narrowed`() {
        swfShippingRpc.setShippingRate(costCents = 9_00L, currency = "USD")
        swfShippingRpc.useDefaultCarrierRates()

        val rates = swfShippingRpc.GetSwfRates(GetSwfRatesRpcRequest()).rates
        assertThat(rates.mapToSet { it.carrierName }).containsExactlyInAnyOrder("USPS", "FedEx", "UPS")
        val uspsPriority = rates.single { it.carrierName == "USPS" && it.serviceName == "Priority" }
        assertThat(uspsPriority.cost).isEqualTo(FaireMoney(amountCents = 1_00L, currency = "USD"))

        val response = swfShippingRpc.BuySwfRate(
            BuySwfRateRpcRequest(buyData = BuySwfRateBuyData(apiVendorRateId = uspsPriority.apiVendorRateId)),
        )
        assertThat(response.shippingLabelCost).isEqualTo(FaireMoney(amountCents = 1_00L, currency = "USD"))
        assertThat(response.shipmentEvents).hasSize(1)
    }

    @Test
    fun `multi-parcel defaults scale USPS quotes and leave FedEx flat with first-shipment buy cost`() {
        val parcels = List(2) { Parcel() }

        val rates = swfShippingRpc.GetSwfRates(GetSwfRatesRpcRequest(parcels = parcels)).rates
        val usps = rates.single { it.carrierName == "USPS" && it.serviceName == "USPS" }
        val fedEx = rates.single { it.carrierName == "FedEx" && it.serviceName == "FEDEX_GROUND" }
        assertThat(usps.cost).isEqualTo(FaireMoney(amountCents = 2_00L, currency = "USD"))
        assertThat(fedEx.cost).isEqualTo(FaireMoney(amountCents = 1_23L, currency = "USD"))

        val uspsBuy = swfShippingRpc.BuySwfRate(
            BuySwfRateRpcRequest(buyData = BuySwfRateBuyData(apiVendorRateId = usps.apiVendorRateId)),
        )
        assertThat(uspsBuy.shippingLabelCost).isEqualTo(FaireMoney(amountCents = 2_00L, currency = "USD"))
        assertThat(replicatedFaireCosts(uspsBuy)).containsExactly(1_00L, 1_00L)

        val fedExBuy = swfShippingRpc.BuySwfRate(
            BuySwfRateRpcRequest(buyData = BuySwfRateBuyData(apiVendorRateId = fedEx.apiVendorRateId)),
        )
        assertThat(replicatedFaireCosts(fedExBuy)).containsExactly(1_23L, 0L)
    }

    @Test
    fun `configured DHL Express scales by parcel and shares tracking, UPS stays flat and even-splits`() {
        swfShippingRpc.setShippingRate(
            costCents = 7_00L,
            currency = "EUR",
            carrier = ShipmentCarrier.DHL_EXPRESS.easyPostName,
            service = ShipmentCarrier.DHL_EXPRESS.easyPostName,
        )
        val dhlQuoted = swfShippingRpc.GetSwfRates(
            GetSwfRatesRpcRequest(parcels = List(2) { Parcel() }),
        ).rates.single()
        assertThat(dhlQuoted.cost).isEqualTo(FaireMoney(amountCents = 14_00L, currency = "EUR"))

        val dhlBuy = swfShippingRpc.BuySwfRate(
            BuySwfRateRpcRequest(
                brandCurrency = ProtoCurrencyUnit.EUR,
                buyData = BuySwfRateBuyData(apiVendorRateId = dhlQuoted.apiVendorRateId),
            ),
        )
        assertThat(replicatedFaireCosts(dhlBuy)).containsExactly(7_00L, 7_00L)
        assertThat(dhlBuy.purchasedParcels).hasSize(2)
        assertThat(dhlBuy.purchasedParcels[0].trackingCode)
            .isEqualTo(dhlBuy.purchasedParcels[1].trackingCode)
        assertThat(dhlBuy.purchasedParcels[0].shippingLabelUrl)
            .isEqualTo(dhlBuy.purchasedParcels[1].shippingLabelUrl)

        swfShippingRpc.setShippingRate(
            costCents = 14_00L,
            currency = "USD",
            carrier = ShipmentCarrier.UPS.easyPostName,
            service = "Ground",
        )
        val upsQuoted = swfShippingRpc.GetSwfRates(
            GetSwfRatesRpcRequest(parcels = List(2) { Parcel() }),
        ).rates.single()
        assertThat(upsQuoted.cost).isEqualTo(FaireMoney(amountCents = 14_00L, currency = "USD"))
        assertThat(
            replicatedFaireCosts(
                swfShippingRpc.BuySwfRate(
                    BuySwfRateRpcRequest(buyData = BuySwfRateBuyData(apiVendorRateId = upsQuoted.apiVendorRateId)),
                ),
            ),
        ).containsExactly(7_00L, 7_00L)
    }

    @Test
    fun `GetSwfRatesForReporting applies margin and scales non-FedEx quotes by parcel count`() {
        val brandToken = Token.generate<BRAND>()

        val rates = swfShippingRpc.GetSwfRatesForReporting(
            GetSwfRatesForReportingRpcRequest(
                brandToken = brandToken.id,
                brandCurrency = "USD",
                parcels = List(2) { Parcel() },
            ),
        ).rates
        val usps = rates.single { it.carrierName == "USPS" && it.serviceName == "USPS" }
        val fedExGround = rates.single { it.carrierName == "FedEx" && it.serviceName == "FEDEX_GROUND" }

        assertThat(usps.cost).isEqualTo(FaireMoney(amountCents = 2_00L, currency = "USD"))
        assertThat(usps.faireCost).isEqualTo(FaireMoney(amountCents = 2_00L, currency = "USD"))
        assertThat(fedExGround.cost).isEqualTo(FaireMoney(amountCents = (1_23L * 1.5).toLong(), currency = "USD"))
        assertThat(fedExGround.faireCost).isEqualTo(FaireMoney(amountCents = 1_23L, currency = "USD"))
    }

    @Test
    fun `setRates is returned by both the filtered and unfiltered RPCs`() {
        val rates = listOf(rate("UPS", 25_00L), rate("FedEx", 30_00L))
        swfShippingRpc.setRates(rates)

        assertThat(swfShippingRpc.GetSwfRates(GetSwfRatesRpcRequest()).rates).isEqualTo(rates)
        assertThat(swfShippingRpc.GetSwfRatesUnfiltered(GetSwfRatesRpcRequest()).rates).isEqualTo(rates)
    }

    @Test
    fun `setCarrierMessages are returned alongside the rates`() {
        val messages = listOf(CarrierMessage(carrierName = "UPS", message = "rate_error", type = "rate_error"))
        swfShippingRpc.setCarrierMessages(messages)

        assertThat(swfShippingRpc.GetSwfRates(GetSwfRatesRpcRequest()).messages).isEqualTo(messages)
    }

    @Test
    fun `setShippingRate makes one rate that the quote surfaces and the buy purchases at the same cost`() {
        swfShippingRpc.setShippingRate(costCents = 10_00L, currency = "USD")

        val quoted = swfShippingRpc.GetSwfRates(GetSwfRatesRpcRequest()).rates.single()
        assertThat(quoted.cost).isEqualTo(FaireMoney(amountCents = 10_00L, currency = "USD"))

        val response = swfShippingRpc.BuySwfRate(
            BuySwfRateRpcRequest(buyData = BuySwfRateBuyData(apiVendorRateId = quoted.apiVendorRateId)),
        )
        assertThat(response.shippingLabelCost).isEqualTo(FaireMoney(amountCents = 10_00L, currency = "USD"))
        assertThat(response.shipmentEvents).hasSize(1)
    }

    @Test
    fun `BuySwfRate replicates one shipment and purchased parcel for each quoted parcel`() {
        swfShippingRpc.setShippingRate(costCents = 10_00L, currency = "USD")
        val quoted = swfShippingRpc.GetSwfRates(
            GetSwfRatesRpcRequest(parcels = List(4) { Parcel() }),
        ).rates.single()
        assertThat(quoted.cost).isEqualTo(FaireMoney(amountCents = 40_00L, currency = "USD"))

        val response = swfShippingRpc.BuySwfRate(
            BuySwfRateRpcRequest(buyData = BuySwfRateBuyData(apiVendorRateId = quoted.apiVendorRateId)),
        )

        assertThat(response.shippingLabelCost).isEqualTo(FaireMoney(amountCents = 40_00L, currency = "USD"))
        assertThat(response.shipmentEvents).hasSize(4)
        assertThat(response.purchasedParcels).hasSize(4)
        assertThat(replicatedFaireCosts(response)).containsExactly(10_00L, 10_00L, 10_00L, 10_00L)
        val purchasedTrackingCodes = response.purchasedParcels.map { it.trackingCode!! }
        val purchasedLabelUrls = response.purchasedParcels.map { it.shippingLabelUrl!! }
        assertThat(purchasedTrackingCodes)
            .containsExactly("EZ1000000001", "EZ2000000002", "EZ3000000003", "EZ4000000004")
        assertThat(purchasedTrackingCodes).doesNotHaveDuplicates()
        val replicatedShipments = response.shipmentEvents.map {
            serviceEventFixture.singleShipmentOrNull(it.token!!.toToken<SHIPMENT>())!!
        }
        assertThat(replicatedShipments.map { it.trackingCode })
            .containsExactlyElementsOf(purchasedTrackingCodes)
        assertThat(replicatedShipments.map { it.shippingLabelUrl })
            .containsExactlyElementsOf(purchasedLabelUrls)
    }

    @Test
    fun `BuySwfRate distributes shipping and handling when eligible and zeroes it otherwise`() {
        swfShippingRpc.setShippingRate(costCents = 10_00L, currency = "USD")
        val quoted = swfShippingRpc.GetSwfRates(
            GetSwfRatesRpcRequest(parcels = List(3) { Parcel() }),
        ).rates.single()

        val eligible = swfShippingRpc.BuySwfRate(
            BuySwfRateRpcRequest(
                buyData = BuySwfRateBuyData(
                    apiVendorRateId = quoted.apiVendorRateId,
                    shippingAndHandlingCost = FaireMoney(amountCents = 25_00L, currency = "USD"),
                ),
                isEligibleForPackagingAndHandlingCost = true,
            ),
        )
        assertThat(
            eligible.shipmentEvents.map {
                serviceEventFixture.singleShipmentOrNull(it.token!!.toToken<SHIPMENT>())!!
                    .packagingAndHandlingFeeBrandMinor
            },
        ).containsExactly(8_33L, 8_33L, 8_34L)

        val ineligible = swfShippingRpc.BuySwfRate(
            BuySwfRateRpcRequest(
                buyData = BuySwfRateBuyData(
                    apiVendorRateId = quoted.apiVendorRateId,
                    shippingAndHandlingCost = FaireMoney(amountCents = 25_00L, currency = "USD"),
                ),
            ),
        )
        assertThat(
            ineligible.shipmentEvents.map {
                serviceEventFixture.singleShipmentOrNull(it.token!!.toToken<SHIPMENT>())!!
                    .packagingAndHandlingFeeBrandMinor
            },
        ).containsExactly(0L, 0L, 0L)
    }

    @Test
    fun `BuySwfRate replicates shipment fields from the quote and buy request`() {
        val quoted = swfShippingRpc.GetSwfRates(
            GetSwfRatesRpcRequest(
                parcels = listOf(
                    Parcel(vendorReference = "order-1"),
                    Parcel(vendorReference = "order-2"),
                ),
            ),
        ).rates.single { it.carrierName == "USPS" && it.serviceName == "USPS" }

        val response = swfShippingRpc.BuySwfRate(
            BuySwfRateRpcRequest(
                buyData = BuySwfRateBuyData(apiVendorRateId = quoted.apiVendorRateId),
                shippingLabelPrintingPreference = Shipment.ShippingLabelPrintingPreference.HALF_PAGE,
            ),
        )

        val shipments = response.shipmentEvents.map {
            serviceEventFixture.singleShipmentOrNull(it.token!!.toToken<SHIPMENT>())!!
        }
        assertThat(shipments.map { it.vendorReference }).containsExactly("order-1", "order-2")
        assertThat(shipments.mapToSet { it.incoterm })
            .containsExactly(EasyPostShipment.Options.Incoterms.DDU)
        assertThat(shipments.mapToSet { it.shippingLabelPrintingPreference })
            .containsExactly(Shipment.ShippingLabelPrintingPreference.HALF_PAGE)
    }

    @Test
    fun `BuySwfRate FX-converts label cost into brand and USD minors`() {
        swfShippingRpc.setShippingRate(costCents = 1_00L, currency = "USD")
        val quoted = swfShippingRpc.GetSwfRates(GetSwfRatesRpcRequest()).rates.single()

        val response = swfShippingRpc.BuySwfRate(
            BuySwfRateRpcRequest(
                brandCurrency = ProtoCurrencyUnit.EUR,
                buyData = BuySwfRateBuyData(apiVendorRateId = quoted.apiVendorRateId),
            ),
        )

        val shipment = serviceEventFixture.singleShipmentOrNull(
            response.shipmentEvents.single().token!!.toToken<SHIPMENT>(),
        )!!
        // DEFAULT_FAKE_RATES: USD -> EUR = 0.8
        assertThat(shipment.faireCostBrandMinor).isEqualTo(80L)
        assertThat(shipment.faireCostUsdMinor).isEqualTo(1_00L)
        assertThat(shipment.coveredCostShownBrandMinor).isEqualTo(80L)
        assertThat(response.shippingLabelCost).isEqualTo(
            FaireMoney(
                amountCents = 80L,
                currency = "EUR",
                originalAmountCents = 1_00L,
                originalCurrency = "USD",
            ),
        )
    }

    @Test
    fun `BuySwfRate applies user funded shipping margin only to marginable rates`() {
        val brandToken = Token.generate<BRAND>()

        fun coveredCost(carrier: String, service: String = carrier): Long {
            swfShippingRpc.setShippingRate(costCents = 10_00L, currency = "USD", carrier = carrier, service = service)
            val quoted = swfShippingRpc.GetSwfRates(GetSwfRatesRpcRequest()).rates.single()
            val response = swfShippingRpc.BuySwfRate(
                BuySwfRateRpcRequest(
                    brandToken = brandToken.id,
                    buyData = BuySwfRateBuyData(apiVendorRateId = quoted.apiVendorRateId),
                ),
            )
            return serviceEventFixture.singleShipmentOrNull(
                response.shipmentEvents.single().token!!.toToken<SHIPMENT>(),
            )!!.coveredCostShownBrandMinor!!
        }

        assertThat(coveredCost(carrier = "USPS")).isEqualTo(10_00L)
        assertThat(coveredCost(carrier = ShipmentCarrier.UPS_DAP.easyPostName)).isEqualTo(10_00L)
        assertThat(coveredCost(carrier = "UPS", service = "Ground")).isEqualTo(15_00L)
    }

    @Test
    fun `BuySwfRate nests EasyPost customs from the most recent matching quote`() {
        swfShippingRpc.setShippingRate(costCents = 10_00L, currency = "EUR")
        swfShippingRpc.GetSwfRates(
            GetSwfRatesRpcRequest(
                validatedAddresses = GetSwfRatesValidatedAddresses(
                    fromAddress = GetSwfRatesExpandedAddress(address = Address(country = "DEU")),
                    toAddress = GetSwfRatesExpandedAddress(address = Address(country = "USA")),
                ),
                customsItems = listOf(
                    GetSwfRatesCustomsItem(
                        description = "First",
                        quantity = 1L,
                        value_ = FaireMoney(amountCents = 10_00L, currency = "EUR"),
                        weight = Weight(weightValue = 1.0, weightUnit = MassUnit.POUNDS),
                        hsTariffNumber = "111111",
                        originCountry = ISO3166Alpha3.DEU,
                    ),
                ),
                orderContext = GetSwfRatesOrderShippingContext(contentDescription = "First quote"),
            ),
        )
        val secondQuoted = swfShippingRpc.GetSwfRates(
            GetSwfRatesRpcRequest(
                validatedAddresses = GetSwfRatesValidatedAddresses(
                    fromAddress = GetSwfRatesExpandedAddress(address = Address(country = "DEU")),
                    toAddress = GetSwfRatesExpandedAddress(address = Address(country = "USA")),
                ),
                customsItems = listOf(
                    GetSwfRatesCustomsItem(
                        description = "Second",
                        quantity = 1L,
                        value_ = FaireMoney(amountCents = 20_00L, currency = "EUR"),
                        weight = Weight(weightValue = 2.0, weightUnit = MassUnit.POUNDS),
                        hsTariffNumber = "222222",
                        originCountry = ISO3166Alpha3.DEU,
                    ),
                ),
                orderContext = GetSwfRatesOrderShippingContext(contentDescription = "Second quote"),
            ),
        ).rates.single()

        val response = swfShippingRpc.BuySwfRate(
            BuySwfRateRpcRequest(buyData = BuySwfRateBuyData(apiVendorRateId = secondQuoted.apiVendorRateId)),
        )
        val shipment = serviceEventFixture.singleShipmentOrNull(
            response.shipmentEvents.single().token!!.toToken(),
        )!!
        val easyPostShipment = serviceEventFixture.easyPostShipmentForIdOrNull(shipment.easyPostShipmentId!!)
        val customsInfo = easyPostShipment!!.customsInfo!!
        assertThat(customsInfo.contents_explanation).isEqualTo("Second quote")
        assertThat(customsInfo.customs_items).hasSize(1)
        with(customsInfo.customs_items.single()) {
            assertThat(hs_tariff_number).isEqualTo("222222")
            assertThat(origin_country).isEqualTo("DE")
            assertThat(weight).isEqualTo(32.0f)
        }
    }

    @Test
    fun `BuySwfRate omits empty non-intra-EU customs and nests empty-items customs for intra-EU`() {
        swfShippingRpc.setShippingRate(costCents = 10_00L, currency = "EUR")

        val nonIntraEuQuoted = swfShippingRpc.GetSwfRates(
            GetSwfRatesRpcRequest(
                validatedAddresses = GetSwfRatesValidatedAddresses(
                    fromAddress = GetSwfRatesExpandedAddress(address = Address(country = "NLD")),
                    toAddress = GetSwfRatesExpandedAddress(address = Address(country = "USA")),
                ),
                orderContext = GetSwfRatesOrderShippingContext(contentDescription = "Merchandise"),
            ),
        ).rates.single()
        val nonIntraEuBuy = swfShippingRpc.BuySwfRate(
            BuySwfRateRpcRequest(buyData = BuySwfRateBuyData(apiVendorRateId = nonIntraEuQuoted.apiVendorRateId)),
        )
        val nonIntraEuShipment = serviceEventFixture.singleShipmentOrNull(
            nonIntraEuBuy.shipmentEvents.single().token!!.toToken(),
        )!!
        assertThat(
            serviceEventFixture.easyPostShipmentForIdOrNull(nonIntraEuShipment.easyPostShipmentId!!)!!.customsInfo,
        ).isNull()

        val intraEuQuoted = swfShippingRpc.GetSwfRates(
            GetSwfRatesRpcRequest(
                validatedAddresses = GetSwfRatesValidatedAddresses(
                    fromAddress = GetSwfRatesExpandedAddress(address = Address(country = "DEU")),
                    toAddress = GetSwfRatesExpandedAddress(address = Address(country = "FRA")),
                ),
                orderContext = GetSwfRatesOrderShippingContext(contentDescription = "Merchandise"),
            ),
        ).rates.single()
        val intraEuBuy = swfShippingRpc.BuySwfRate(
            BuySwfRateRpcRequest(buyData = BuySwfRateBuyData(apiVendorRateId = intraEuQuoted.apiVendorRateId)),
        )
        val intraEuShipment = serviceEventFixture.singleShipmentOrNull(
            intraEuBuy.shipmentEvents.single().token!!.toToken(),
        )!!
        with(
            serviceEventFixture.easyPostShipmentForIdOrNull(intraEuShipment.easyPostShipmentId!!)!!.customsInfo!!,
        ) {
            assertThat(contents_explanation).isEqualTo("Merchandise")
            assertThat(customs_items).isEmpty()
        }
    }

    @Test
    fun `BuySwfRate selects the quoted rate matching the buy carrier and service over the shared order id`() {
        val quoted = swfShippingRpc.GetSwfRates(GetSwfRatesRpcRequest()).rates
        val fedExQuote = quoted.first { it.carrierName == "FedEx" && it.serviceName == "FEDEX_GROUND" }

        val response = swfShippingRpc.BuySwfRate(
            BuySwfRateRpcRequest(
                buyData = BuySwfRateBuyData(
                    apiVendorOrderId = fedExQuote.apiVendorOrderId,
                    carrierName = "FedEx",
                    serviceName = "FEDEX_GROUND",
                ),
            ),
        )

        assertThat(response.shippingLabelCost).isEqualTo(fedExQuote.cost)
        assertThat(response.carrier).isEqualTo("FedEx")
        assertThat(response.service).isEqualTo("FEDEX_GROUND")
    }

    @Test
    fun `setBuyResponse overrides rate selection and shipment replication`() {
        val configured = BuySwfRateRpcResponse(
            carrier = "FedEx",
            service = "FEDEX_GROUND",
            shippingLabelCost = FaireMoney(amountCents = 30_00L, currency = "USD"),
        )
        swfShippingRpc.setBuyResponse(configured)

        assertThat(swfShippingRpc.BuySwfRate(BuySwfRateRpcRequest())).isEqualTo(configured)
    }

    @Test
    fun `reset clears configured rates, messages, and buy response`() {
        swfShippingRpc.setRates(listOf(rate("UPS", 25_00L)))
        swfShippingRpc.setCarrierMessages(listOf(CarrierMessage(carrierName = "UPS", message = "m", type = "t")))
        swfShippingRpc.setBuyResponse(BuySwfRateRpcResponse(carrier = "FedEx"))

        swfShippingRpc.reset()

        val response = swfShippingRpc.GetSwfRates(GetSwfRatesRpcRequest())
        assertThat(response.rates.mapToSet { it.carrierName }).containsExactlyInAnyOrder("USPS", "FedEx", "UPS")
        assertThat(response.messages).isEmpty()
        val usps = response.rates.single { it.carrierName == "USPS" && it.serviceName == "USPS" }
        assertThat(
            swfShippingRpc.BuySwfRate(
                BuySwfRateRpcRequest(buyData = BuySwfRateBuyData(apiVendorRateId = usps.apiVendorRateId)),
            ).carrier,
        ).isEqualTo("USPS")
    }

    @Test
    fun `each RPC records its requests separately`() {
        val filteredRequest = GetSwfRatesRpcRequest(primaryBrandOrderToken = "filtered")
        val unfilteredRequest = GetSwfRatesRpcRequest(primaryBrandOrderToken = "unfiltered")
        val buyRequest = BuySwfRateRpcRequest(primaryBrandOrderToken = "buy")

        swfShippingRpc.GetSwfRates(filteredRequest)
        swfShippingRpc.GetSwfRatesUnfiltered(unfilteredRequest)
        swfShippingRpc.BuySwfRate(buyRequest)

        assertThat(swfShippingRpc.takeGetSwfRatesRequests()).containsExactly(filteredRequest)
        assertThat(swfShippingRpc.takeGetSwfRatesUnfilteredRequests()).containsExactly(unfilteredRequest)
        assertThat(swfShippingRpc.takeBuySwfRateRequests()).containsExactly(buyRequest)
    }

    @Test
    fun `GetSwfRates and BuySwfRate throw when the recorder is configured to throw`() {
        requestRecorder.throwException(ShippingRPCServiceApisClient::GetSwfRates) {
            IllegalStateException("vendor down")
        }
        assertThatThrownBy { swfShippingRpc.GetSwfRates(GetSwfRatesRpcRequest()) }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessage("vendor down")

        requestRecorder.throwException(ShippingRPCServiceApisClient::BuySwfRate) {
            IllegalStateException("buy down")
        }
        assertThatThrownBy { swfShippingRpc.BuySwfRate(BuySwfRateRpcRequest()) }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessage("buy down")
    }

    private fun replicatedFaireCosts(response: BuySwfRateRpcResponse): List<Long> {
        return response.shipmentEvents.map {
            serviceEventFixture.singleShipmentOrNull(it.token!!.toToken<SHIPMENT>())!!.faireCostBrandMinor!!
        }
    }

    private fun rate(carrier: String, costCents: Long): ShippingRate {
        val cost = FaireMoney(amountCents = costCents, currency = "USD")
        return ShippingRate(carrierName = carrier, serviceName = "$carrier Ground", cost = cost)
    }
}
