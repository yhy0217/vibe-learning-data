package com.faire.shipments.service

import com.faire.address.AddressFixtures.FRANCE_ADDRESS
import com.faire.address.AddressFixtures.UK_ADDRESS
import com.faire.address.AddressFixtures.UK_ADDRESS_LIVERPOOL
import com.faire.address.AddressFixtures.USA_ADDRESS
import com.faire.address.AddressFixtures.USA_ADDRESS_SAN_FRANCISCO
import com.faire.api.isInstanceOf
import com.faire.common.ResourceReader
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.RETAILER
import com.faire.common.fromJson
import com.faire.core.cache.WireAdapter
import com.faire.core.localization.FakeExplicitLocaleStringTranslator
import com.faire.core.logging.LogLevel
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.proto.data.Address
import com.faire.proto.data.CurrencyConversionRate
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ShippingApiVendor
import com.faire.proto.data.ShippingRate
import com.faire.proto.easypost.EasyPostError
import com.faire.proto.easypost.EasyPostMessage
import com.faire.proto.easypost.EasyPostRate
import com.faire.proto.easypost.EasyPostUserType.PARENT_USER
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.measurements.Dimension
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Weight
import com.faire.proto.shipping.Parcel
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.settings.ShipWithFaireSetting.SHIP_WITH_FAIRE_CARRIER_ACCOUNTS
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.addresses.ShippingAddressService
import com.faire.shipments.addresses.data.ValidatedAddresses
import com.faire.shipments.brand_orders.BrandOrderConversionRates
import com.faire.shipments.carriers.CarrierMessageType
import com.faire.shipments.purchase.DutiesBillTo
import com.faire.shipments.purchase.GetShippingRatesRequest
import com.faire.shipments.purchase.OrderShippingContext
import com.faire.shipments.purchase.ShipmentContentInfo
import com.faire.shipments.purchase.ShipmentPricingConfig
import com.faire.shipments.purchase.ShipmentPurchaserInformation
import com.faire.shipments.purchase.ShipmentReceiverInformation
import com.faire.shipments.purchase.ShippingPreferences
import com.faire.shipments.rates.BuySwfRateRequest
import com.faire.shipments.rates.GetSwfRatesForReportingRequest
import com.faire.shipments.shipping_rates.data.BuyShippingRateData
import com.faire.shipments.shipping_rates.data.CustomsItemData
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingBrandSeeder
import com.faire.shipping.backend_views.ShippingBrandShippingCarrierSeeder
import com.faire.shipping.backend_views.ShippingRetailerSeeder
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.vendor.easypost.FakeEasyPostServiceApi
import com.faire.vendor.easypost.FakeEasyPostServiceApi.EasyPostShippingRate
import com.google.gson.Gson
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.GBP
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val FEDEX_USA_CARRIER_ACCOUNT_ID = "ca_ccaa15255ed84551a67a790f6e6b7e27"
private const val UPS_USA_CARRIER_ACCOUNT_ID = "ca_c23efa0f72164bc98dd36da71598e114"

@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = true)
internal class RealShipmentServiceTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var easyPostServiceApi: FakeEasyPostServiceApi

    @Inject
    private lateinit var shipmentService: ShipmentService

    @Inject
    private lateinit var shipWithFaireRateBuyer: ShipWithFaireRateBuyer

    @Inject
    private lateinit var shippingAddressService: ShippingAddressService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var shippingBrandSeeder: ShippingBrandSeeder

    @Inject
    private lateinit var shippingRetailerSeeder: ShippingRetailerSeeder

    @Inject
    private lateinit var shippingBrandShippingCarrierSeeder: ShippingBrandShippingCarrierSeeder

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var gson: Gson

    private lateinit var brandToken: Token<BRAND>
    private lateinit var retailerToken: Token<RETAILER>
    private lateinit var previousLogLevel: LogLevel

    private val largeParcel = Parcel(
        dimension = Dimension(length = 12.0, width = 12.0, height = 12.0, unit = DistanceUnit.INCHES),
        weight = Weight(weightValue = 122.0, weightUnit = MassUnit.POUNDS),
    )

    private val crossBorderCustomsItem = CustomsItemData(
        description = "Ceramic mug",
        quantity = 1L,
        value = FaireMoney(amountCents = 10_00L, currency = "USD"),
        weight = Weight(weightValue = 2.0, weightUnit = MassUnit.POUNDS),
        hsTariffNumber = "123456",
        itemIdentifier = "1",
        originCountry = ISO3166Alpha3.USA,
    )

    @BeforeEach
    fun setup() {
        previousLogLevel = Logger.filterLogLevel
        Logger.addExternalLoggerFactory(TestWarningAppender.getFactory())
        Logger.filterLogLevel = LogLevel.WARN
        TestWarningAppender.reset()

        retailerToken = shippingRetailerSeeder.create()
        brandToken = shippingBrandSeeder.create()

        settingsMutator.writeSingleValue(
            setting = SHIP_WITH_FAIRE_CARRIER_ACCOUNTS,
            value = gson.fromJson(ResourceReader.read("swf/carrier_accounts.json")),
        )
    }

    @AfterEach
    fun tearDown() {
        Logger.filterLogLevel = previousLogLevel
        TestWarningAppender.reset()
    }

    @Test
    fun `getShipWithFaireShippingRateEstimates and getShipWithFaireShippingRatesResponse return similar rates`() {
        // Given
        val brandAddress = USA_ADDRESS
        val retailerAddress = FRANCE_ADDRESS
        val parcels = listOf(largeParcel)
        val validatedAddresses = getValidatedAddresses(
            senderAddress = brandAddress,
            recipientAddress = retailerAddress,
        )

        // When - get the shipping "estimates" (e.g. for checkout)
        val shipWithFaireShippingRateEstimates = shipmentService.getShipWithFaireShippingRateEstimatesForCheckout(
            GetSwfRatesForReportingRequest(
                brandToken = brandToken,
                parcels = parcels,
                validatedAddresses = validatedAddresses,
                retailerToken = retailerToken,
                shouldFilter = true,
                brandCurrency = USD,
                isInternal = false,
            ),
        )

        // When - get the "actual" shipping rates (e.g. for order fulfillment)
        val ratesRequest = buildParallelCarrierRatesRequest(
            requestSenderAddress = brandAddress,
            requestRecipientAddress = retailerAddress,
            parcels = parcels,
        )
        val shipWithFaireShippingRatesResponse = shipmentService.getShipWithFaireShippingRatesResponse(
            request = ratesRequest,
            shouldFilter = true,
        )

        // Then
        val estimatedRates = shipWithFaireShippingRateEstimates.rates
        val actualRates = shipWithFaireShippingRatesResponse.rates
        for ((estimatedRate, actualRate) in estimatedRates.zip(actualRates)) {
            assertThat(estimatedRate.cost).isEqualTo(actualRate.cost).isNotNull()
            assertThat(estimatedRate.listCost).isEqualTo(actualRate.listCost).isNotNull()
            assertThat(estimatedRate.retailCost).isEqualTo(actualRate.retailCost).isNotNull()
            assertThat(estimatedRate.faireCost).isEqualTo(actualRate.faireCost).isNotNull()
            assertThat(estimatedRate.faireUnInflatedCost).isEqualTo(actualRate.faireUnInflatedCost).isNotNull()
        }
    }

    @Test
    fun `should filter out rates with invalid currencies`() {
        // Given
        easyPostServiceApi.availableRateBuilders = mapOf(
            "FEDEX" to EasyPostRate(
                carrier = "FedEx",
                service = "FEDEX_GROUND",
                rate = "20.00",
                list_rate = "15.00",
                retail_rate = "15.00",
                currency = "USD",
                list_currency = "USD",
                retail_currency = "USD",
                carrier_account_id = FEDEX_USA_CARRIER_ACCOUNT_ID,
                id = "FEDEX",
            ),
            "UPS" to EasyPostRate(
                carrier = "UPS",
                service = "UPSSaver",
                rate = "20.00",
                list_rate = "15.00",
                retail_rate = "15.00",
                currency = "RMB", // unsupported currency
                list_currency = "USD",
                retail_currency = "USD",
                carrier_account_id = UPS_USA_CARRIER_ACCOUNT_ID,
                id = "UPSSaver",
            ),
        )

        val brandAddress = USA_ADDRESS
        val retailerAddress = FRANCE_ADDRESS
        val parcels = listOf(largeParcel)
        val validatedAddresses = getValidatedAddresses(
            senderAddress = brandAddress,
            recipientAddress = retailerAddress,
        )

        enqueueRatesForParallelProducers(parcel = largeParcel)

        // When
        val shipWithFaireShippingRateEstimates = shipmentService.getShipWithFaireShippingRateEstimatesForCheckout(
            GetSwfRatesForReportingRequest(
                brandToken = brandToken,
                parcels = parcels,
                validatedAddresses = validatedAddresses,
                retailerToken = retailerToken,
                shouldFilter = true,
                brandCurrency = USD,
                isInternal = false,
            ),
        )
        easyPostServiceApi.clearQueues()
        val ratesRequest = buildGetShippingRatesRequest(
            requestSenderAddress = brandAddress,
            requestRecipientAddress = retailerAddress,
            parcels = parcels,
        )
        enqueueRatesForParallelProducers(parcel = largeParcel)
        val shipWithFaireShippingRatesResponse = shipmentService.getShipWithFaireShippingRatesResponse(
            request = ratesRequest,
            shouldFilter = true,
        )

        // Then
        val estimatedRates = shipWithFaireShippingRateEstimates.rates
        val actualRates = shipWithFaireShippingRatesResponse.rates
        assertThat(estimatedRates).hasSize(1)
        assertThat(actualRates).hasSize(1)
        assertThat(estimatedRates.first().carrierName).isEqualTo("FedEx")
        assertThat(actualRates.first().carrierName).isEqualTo("FedEx")
    }

    @Test
    fun `getShipWithFaireShippingRatesResponse returns rates when createEndShipper fails`() {
        easyPostServiceApi.failNextCreateEndShipperWithError(
            error = EasyPostError.Error(
                code = "PARAMETER.REQUIRED",
                message = "Missing required parameter",
                errors = listOf(),
            ),
        )
        val parcels = listOf(largeParcel)
        enqueueRatesForParallelProducers(parcel = largeParcel)

        val response = shipmentService.getShipWithFaireShippingRatesResponse(
            request = buildParallelCarrierRatesRequest(
                requestSenderAddress = USA_ADDRESS,
                requestRecipientAddress = FRANCE_ADDRESS,
                parcels = parcels,
            ),
            shouldFilter = true,
        )

        assertThat(response.rates).isNotEmpty()
        assertThat(TestErrorAppender.takeLastMessageContaining("Missing required parameter")).isNotNull()
        val warning = TestWarningAppender.takeLastEntryContaining {
            it.message.contains("An error occurred when creating EndShipper via EasyPost")
        }
        assertThat(warning).isNotNull()
        assertThat(warning!!.throwable).hasMessageContaining("Missing required parameter")
    }

    @Test
    fun `buyShipWithFaireRateAndAdjust maps raw EasyPost buy error to shipping exception`() {
        easyPostServiceApi.availableRateBuilders = mapOf(
            "FEDEX" to EasyPostRate(
                carrier = "FedEx",
                service = "FEDEX_GROUND",
                rate = "20.00",
                list_rate = "15.00",
                retail_rate = "15.00",
                currency = "USD",
                list_currency = "USD",
                retail_currency = "USD",
                carrier_account_id = FEDEX_USA_CARRIER_ACCOUNT_ID,
                id = "FEDEX",
            ),
        )
        enqueueRatesForParallelProducers(parcel = largeParcel)
        val response = shipmentService.getShipWithFaireShippingRatesResponse(
            request = buildParallelCarrierRatesRequest(
                requestSenderAddress = USA_ADDRESS,
                requestRecipientAddress = FRANCE_ADDRESS,
                parcels = listOf(largeParcel),
            ),
            shouldFilter = true,
        )
        easyPostServiceApi.failNextBuyOrderWithError(
            error = EasyPostError.Error(
                code = "BAD_REQUEST",
                message = "Missing or Invalid Vendor Collection ID Number",
                errors = listOf(
                    EasyPostError.Error.FieldError(
                        field_ = "test_field",
                        message = "Missing or Invalid Vendor Collection ID Number",
                    ),
                ),
            ),
        )
        val translator = FakeExplicitLocaleStringTranslator()

        assertThatThrownBy {
            shipWithFaireRateBuyer.buyShipWithFaireRateAndAdjust(buySwfRateRequest(response.rates.single()))
        }.isInstanceOf<ShippingServiceException>()
            .satisfies { throwable ->
                val exception = throwable as ShippingServiceException
                assertThat(exception.type).isEqualTo(ShippingServiceException.Type.VENDOR_ERROR_DISPLAY_MESSAGE)
                assertThat(translator.get(LocaleKey.ENGLISH, exception.localizedMessage!!.localizationKey))
                    .isEqualTo("Please use Ship on Your Own for this order.")
            }
    }

    @Test
    fun `buyShipWithFaireRateAndAdjust persists the parcel measurements on the shipment`() {
        // setEasypostShippingRates primes the fake's quote flow so the created EasyPost order is
        // buyable; UPS avoids the fake's FedEx phone-number requirement.
        easyPostServiceApi.setEasypostShippingRates(
            listOf(
                EasyPostShippingRate(
                    carrier = "UPS",
                    service = "ground",
                    rate = 12_00L,
                    listRate = 15_00L,
                    retailRate = 20_00L,
                    currencyUnit = USD,
                ),
            ),
        )
        val response = shipmentService.getShipWithFaireShippingRatesResponse(
            request = buildGetShippingRatesRequest(
                requestSenderAddress = USA_ADDRESS,
                requestRecipientAddress = USA_ADDRESS_SAN_FRANCISCO,
                parcels = listOf(largeParcel),
            ),
            shouldFilter = false,
        )

        val buyResult = shipWithFaireRateBuyer.buyShipWithFaireRateAndAdjust(buySwfRateRequest(response.rates.single()))

        val shipmentToken = buyResult.shipmentEvents.single().token
        val measurements = transactor.callReplicaReadOnly { session ->
            checkNotNull(
                ShippingShipmentQueries.findByToken(session, shipmentToken).physicalMeasurements,
            ).toWire(wireAdapter)
        }
        assertThat(measurements.weight).isEqualTo(1952.0)
        assertThat(measurements.massUnit).isEqualTo(MassUnit.OUNCES)
        assertThat(measurements.length).isEqualTo(12.0)
        assertThat(measurements.width).isEqualTo(12.0)
        assertThat(measurements.height).isEqualTo(12.0)
        assertThat(measurements.distanceUnit).isEqualTo(DistanceUnit.INCHES)
    }

    @Test
    fun `buyShipWithFaireRateAndAdjust surfaces the commercial invoice url for cross-border shipments`() {
        easyPostServiceApi.setEasypostShippingRates(
            listOf(
                EasyPostShippingRate(
                    carrier = "UPS",
                    service = "ground",
                    rate = 12_00L,
                    listRate = 15_00L,
                    retailRate = 20_00L,
                    currencyUnit = USD,
                ),
            ),
        )
        val response = shipmentService.getShipWithFaireShippingRatesResponse(
            request = buildGetShippingRatesRequest(
                requestSenderAddress = USA_ADDRESS,
                requestRecipientAddress = FRANCE_ADDRESS,
                parcels = listOf(largeParcel),
                customsItems = listOf(crossBorderCustomsItem),
            ),
            shouldFilter = false,
        )

        val buyResult = shipWithFaireRateBuyer.buyShipWithFaireRateAndAdjust(buySwfRateRequest(response.rates.single()))

        assertThat(buyResult.purchasedParcels.single().commercialInvoiceUrl)
            .isEqualTo(FakeEasyPostServiceApi.FAKE_COMMERCIAL_INVOICE_URL)
    }

    @Test
    fun `buyShipWithFaireRateAndAdjust returns no commercial invoice for domestic shipments without customs`() {
        easyPostServiceApi.setEasypostShippingRates(
            listOf(
                EasyPostShippingRate(
                    carrier = "UPS",
                    service = "ground",
                    rate = 12_00L,
                    listRate = 15_00L,
                    retailRate = 20_00L,
                    currencyUnit = USD,
                ),
            ),
        )
        val response = shipmentService.getShipWithFaireShippingRatesResponse(
            request = buildGetShippingRatesRequest(
                requestSenderAddress = USA_ADDRESS,
                requestRecipientAddress = USA_ADDRESS_SAN_FRANCISCO,
                parcels = listOf(largeParcel),
            ),
            shouldFilter = false,
        )

        val buyResult = shipWithFaireRateBuyer.buyShipWithFaireRateAndAdjust(buySwfRateRequest(response.rates.single()))

        assertThat(buyResult.purchasedParcels.single().commercialInvoiceUrl).isNull()
    }

    @Test
    fun `buyShipWithFaireRateAndAdjust converts the faire cost to USD with the brand-to-USD rate`() {
        easyPostServiceApi.setEasypostShippingRates(
            listOf(
                EasyPostShippingRate(
                    carrier = "UPS",
                    service = "ground",
                    rate = 12_00L,
                    listRate = 15_00L,
                    retailRate = 20_00L,
                    currencyUnit = GBP,
                ),
            ),
        )
        val response = shipmentService.getShipWithFaireShippingRatesResponse(
            request = buildGetShippingRatesRequest(
                requestSenderAddress = UK_ADDRESS,
                requestRecipientAddress = UK_ADDRESS_LIVERPOOL,
                parcels = listOf(largeParcel),
                brandCurrency = GBP,
            ),
            shouldFilter = false,
        )

        val buyResult = shipWithFaireRateBuyer.buyShipWithFaireRateAndAdjust(
            buySwfRateRequest(
                rate = response.rates.single(),
                brandCurrency = GBP,
                conversionRates = BrandOrderConversionRates(
                    brandToUsd = CurrencyConversionRate(
                        fromCurrency = GBP.code,
                        toCurrency = USD.code,
                        rate = 2.0,
                    ),
                    brandToRetailer = CurrencyConversionRate(
                        fromCurrency = GBP.code,
                        toCurrency = GBP.code,
                        rate = 1.0,
                    ),
                ),
            ),
        )

        val shipmentEvent = buyResult.shipmentEvents.single()
        assertThat(shipmentEvent.brandCurrency).isEqualTo(GBP.code)
        assertThat(shipmentEvent.faireCostBrandMinor).isEqualTo(12_00L)
        // 12.00 GBP label cost * 2.0 brand-to-USD rate
        assertThat(shipmentEvent.faireCostUsdMinor).isEqualTo(24_00L)
    }

    @Test
    fun `Correctly sets reason required`() {
        // Given
        easyPostServiceApi.availableRateBuilders = mapOf(
            "FEDEX" to EasyPostRate(
                carrier = "FedEx",
                service = "FEDEX_GROUND",
                rate = "20.00",
                list_rate = "15.00",
                retail_rate = "15.00",
                currency = "USD",
                list_currency = "USD",
                retail_currency = "USD",
                carrier_account_id = FEDEX_USA_CARRIER_ACCOUNT_ID,
                id = "FEDEX",
            ),
            "UPS" to EasyPostRate(
                carrier = "UPS",
                service = "UPSSaver",
                rate = "20.00",
                list_rate = "15.00",
                retail_rate = "15.00",
                currency = "USD",
                list_currency = "USD",
                retail_currency = "USD",
                carrier_account_id = UPS_USA_CARRIER_ACCOUNT_ID,
                id = "UPSSaver",
            ),
            "UPS_Expedited" to EasyPostRate(
                carrier = "UPS",
                service = "Expedited",
                rate = "40.00",
                list_rate = "20.00",
                retail_rate = "20.00",
                currency = "USD",
                list_currency = "USD",
                retail_currency = "USD",
                carrier_account_id = UPS_USA_CARRIER_ACCOUNT_ID,
                id = "UPS_Expedited",
            ),
        )

        val brandAddress = USA_ADDRESS
        val retailerAddress = FRANCE_ADDRESS
        val parcels = listOf(largeParcel)

        enqueueRatesForParallelProducers(parcel = largeParcel)

        val ratesRequest = buildParallelCarrierRatesRequest(
            requestSenderAddress = brandAddress,
            requestRecipientAddress = retailerAddress,
            parcels = parcels,
        )
        val shipWithFaireShippingRatesResponse = shipmentService.getShipWithFaireShippingRatesResponse(
            request = ratesRequest,
            shouldFilter = true,
        )

        // Then
        val actualRates = shipWithFaireShippingRatesResponse.rates
        assertThat(actualRates).hasSize(3)
        with(actualRates) {
            assertThat(this[0].carrierName).isEqualTo("FedEx")
            assertThat(this[0].serviceName).isEqualTo("FEDEX_GROUND")
            assertThat(this[0].reasonRequired).isFalse()

            assertThat(this[1].carrierName).isEqualTo("UPS")
            assertThat(this[1].serviceName).isEqualTo("UPSSaver")
            assertThat(this[1].reasonRequired).isFalse()

            assertThat(this[2].carrierName).isEqualTo("UPS")
            assertThat(this[2].serviceName).isEqualTo("Expedited")
            assertThat(this[2].reasonRequired).isTrue()
        }
    }

    @Test
    fun `should return messages along with rates when duties are billed to Faire`() {
        val parcels = listOf(largeParcel)
        val easyPostParcel = largeParcel.toEasyPostParcel()
        val fedExRates = listOf(
            EasyPostRate(
                carrier = "FedEx",
                service = "FEDEX_GROUND",
                rate = "1.0",
                list_rate = "1.0",
                currency = "USD",
                list_currency = "USD",
                retail_currency = "USD",
                carrier_account_id = FEDEX_USA_CARRIER_ACCOUNT_ID,
                id = "FEDEX",
            ),
        )

        easyPostServiceApi.enqueueRateResponse(ratesByParcel = mapOf(easyPostParcel to fedExRates))
        easyPostServiceApi.enqueueRateResponse(
            ratesByParcel = mapOf(easyPostParcel to listOf()),
            messages = listOf(
                EasyPostMessage(
                    carrier = "UPS",
                    message = "Unable to retrieve rates for a PO Box destination address.",
                    type = "rate_error",
                ),
            ),
        )

        val response = shipmentService.getShipWithFaireShippingRatesResponse(
            request = buildParallelCarrierRatesRequest(
                requestSenderAddress = USA_ADDRESS,
                requestRecipientAddress = FRANCE_ADDRESS,
                parcels = parcels,
            ),
            shouldFilter = true,
        )

        assertThat(response.rates).hasSize(1)
        assertThat(response.rates.map { Pair(it.carrierName, it.serviceName) }).containsExactlyInAnyOrder(
            Pair("FedEx", "FEDEX_GROUND"),
        )

        assertThat(response.messages).hasSize(1)
        assertThat(response.messages.first().carrierName).isEqualTo("ups")
        assertThat(response.messages.first().message)
            .isEqualTo("Carrier is not available to ship to post office (PO) boxes.")
        assertThat(response.messages.first().type).isEqualTo(CarrierMessageType.PO_BOX.name)
    }

    @Test
    fun `Correctly sets reason required when preferred carriers are set`() {
        // Given
        easyPostServiceApi.availableRateBuilders = mapOf(
            "FEDEX" to EasyPostRate(
                carrier = "FedEx",
                service = "FEDEX_GROUND",
                rate = "20.00",
                list_rate = "15.00",
                retail_rate = "15.00",
                currency = "USD",
                list_currency = "USD",
                retail_currency = "USD",
                carrier_account_id = FEDEX_USA_CARRIER_ACCOUNT_ID,
                id = "FEDEX",
            ),
            "UPS" to EasyPostRate(
                carrier = "UPS",
                service = "UPSSaver",
                rate = "20.00",
                list_rate = "15.00",
                retail_rate = "15.00",
                currency = "USD",
                list_currency = "USD",
                retail_currency = "USD",
                carrier_account_id = UPS_USA_CARRIER_ACCOUNT_ID,
                id = "UPSSaver",
            ),
            "UPS_Expedited" to EasyPostRate(
                carrier = "UPS",
                service = "Expedited",
                rate = "40.00",
                list_rate = "20.00",
                retail_rate = "20.00",
                currency = "USD",
                list_currency = "USD",
                retail_currency = "USD",
                carrier_account_id = UPS_USA_CARRIER_ACCOUNT_ID,
                id = "UPS_Expedited",
            ),
        )
        shippingBrandShippingCarrierSeeder.create(brandToken = brandToken, shipmentCarrier = ShipmentCarrier.UPS)
        shippingBrandShippingCarrierSeeder.create(brandToken = brandToken, shipmentCarrier = ShipmentCarrier.FEDEX)
        shippingBrandShippingCarrierSeeder.create(brandToken = brandToken, shipmentCarrier = ShipmentCarrier.USPS)
        val brandAddress = USA_ADDRESS
        val retailerAddress = FRANCE_ADDRESS
        val parcels = listOf(largeParcel)

        enqueueRatesForParallelProducers(parcel = largeParcel)

        val ratesRequest = buildParallelCarrierRatesRequest(
            requestSenderAddress = brandAddress,
            requestRecipientAddress = retailerAddress,
            parcels = parcels,
        )
        val shipWithFaireShippingRatesResponse = shipmentService.getShipWithFaireShippingRatesResponse(
            request = ratesRequest,
            shouldFilter = true,
        )

        // Then
        val actualRates = shipWithFaireShippingRatesResponse.rates
        assertThat(actualRates).hasSize(3)
        with(actualRates) {
            assertThat(this[0].carrierName).isEqualTo("FedEx")
            assertThat(this[0].serviceName).isEqualTo("FEDEX_GROUND")
            assertThat(this[0].reasonRequired).isFalse()
            assertThat(this[0].initialViewState).isEqualTo(ShippingRate.ViewState.VISIBLE)

            assertThat(this[1].carrierName).isEqualTo("UPS")
            assertThat(this[1].serviceName).isEqualTo("UPSSaver")
            assertThat(this[1].reasonRequired).isFalse()
            assertThat(this[0].initialViewState).isEqualTo(ShippingRate.ViewState.VISIBLE)

            assertThat(this[2].carrierName).isEqualTo("UPS")
            assertThat(this[2].serviceName).isEqualTo("Expedited")
            assertThat(this[2].reasonRequired).isTrue()
            assertThat(this[2].initialViewState).isEqualTo(ShippingRate.ViewState.COLLAPSED)
        }
    }

    @Test
    fun `Correctly sets reason based on percentage thresholds`() {
        // Given
        easyPostServiceApi.availableRateBuilders = mapOf(
            "UPS" to EasyPostRate(
                carrier = "UPS",
                service = "UPSSaver",
                rate = "150.00",
                list_rate = "150.00",
                retail_rate = "150.00",
                currency = "USD",
                list_currency = "USD",
                retail_currency = "USD",
                carrier_account_id = UPS_USA_CARRIER_ACCOUNT_ID,
                id = "UPSSaver",
            ),
            "UPS_Expedited" to EasyPostRate(
                carrier = "UPS",
                service = "Expedited",
                rate = "165.00",
                list_rate = "165.00",
                retail_rate = "165.00",
                currency = "USD",
                list_currency = "USD",
                retail_currency = "USD",
                carrier_account_id = UPS_USA_CARRIER_ACCOUNT_ID,
                id = "UPS_Expedited",
            ),
            "UPS_Really_Expedited" to EasyPostRate(
                carrier = "UPS",
                service = "Express",
                rate = "170.00",
                list_rate = "170.00",
                retail_rate = "170.00",
                currency = "USD",
                list_currency = "USD",
                retail_currency = "USD",
                carrier_account_id = UPS_USA_CARRIER_ACCOUNT_ID,
                id = "UPS_Really_Expedited",
            ),
        )

        val brandAddress = USA_ADDRESS
        val retailerAddress = FRANCE_ADDRESS
        val parcels = listOf(largeParcel)

        enqueueRatesForParallelProducers(parcel = largeParcel)

        val ratesRequest = buildParallelCarrierRatesRequest(
            requestSenderAddress = brandAddress,
            requestRecipientAddress = retailerAddress,
            parcels = parcels,
        )
        val shipWithFaireShippingRatesResponse = shipmentService.getShipWithFaireShippingRatesResponse(
            request = ratesRequest,
            shouldFilter = true,
        )

        // Then
        val actualRates = shipWithFaireShippingRatesResponse.rates
        assertThat(actualRates).hasSize(3)
        with(actualRates) {
            assertThat(this[0].carrierName).isEqualTo("UPS")
            assertThat(this[0].serviceName).isEqualTo("UPSSaver")
            assertThat(this[0].reasonRequired).isFalse()

            // This is not reason required because it is only 10% more expensive
            assertThat(this[1].carrierName).isEqualTo("UPS")
            assertThat(this[1].serviceName).isEqualTo("Expedited")
            assertThat(this[1].reasonRequired).isFalse()

            assertThat(this[2].carrierName).isEqualTo("UPS")
            assertThat(this[2].serviceName).isEqualTo("Express")
            assertThat(this[2].reasonRequired).isTrue()
        }
    }

    @Test
    fun `Does not set reason required based on services that are not offered`() {
        // Given
        val upsUsaAvailableServices = settings.get(SHIP_WITH_FAIRE_CARRIER_ACCOUNTS)
            .single { it.vendorCarrierAccountId == UPS_USA_CARRIER_ACCOUNT_ID }
            .availableServices
        assertThat(upsUsaAvailableServices).doesNotContain("UPS2ndDayAir")

        easyPostServiceApi.availableRateBuilders = mapOf(
            "UPS" to EasyPostRate(
                carrier = "UPS",
                service = "UPSSaver",
                rate = "150.00",
                list_rate = "150.00",
                retail_rate = "150.00",
                currency = "USD",
                list_currency = "USD",
                retail_currency = "USD",
                carrier_account_id = UPS_USA_CARRIER_ACCOUNT_ID,
                id = "UPSSaver",
            ),
            "UPS_NotOffered" to EasyPostRate(
                carrier = "UPS",
                service = "UPS2ndDayAir",
                rate = "100.00",
                list_rate = "100.00",
                retail_rate = "100.00",
                currency = "USD",
                list_currency = "USD",
                retail_currency = "USD",
                carrier_account_id = UPS_USA_CARRIER_ACCOUNT_ID,
                id = "UPS_NotOffered",
            ),
        )

        val brandAddress = USA_ADDRESS
        val retailerAddress = FRANCE_ADDRESS
        val parcels = listOf(largeParcel)

        enqueueRatesForParallelProducers(parcel = largeParcel)

        val ratesRequest = buildParallelCarrierRatesRequest(
            requestSenderAddress = brandAddress,
            requestRecipientAddress = retailerAddress,
            parcels = parcels,
        )
        val shipWithFaireShippingRatesResponse = shipmentService.getShipWithFaireShippingRatesResponse(
            request = ratesRequest,
            shouldFilter = true,
        )

        // Then
        val actualRates = shipWithFaireShippingRatesResponse.rates
        assertThat(actualRates).hasSize(1)
        assertThat(actualRates[0].serviceName).isEqualTo("UPSSaver")
        assertThat(actualRates[0].reasonRequired).isFalse()
    }

    private fun enqueueRatesForParallelProducers(parcel: Parcel) {
        val rates = easyPostServiceApi.availableRateBuilders.values.toList()
        easyPostServiceApi.enqueueRateResponse(
            ratesByParcel = mapOf(parcel.toEasyPostParcel() to rates),
        )
        easyPostServiceApi.enqueueRateResponse(
            ratesByParcel = mapOf(parcel.toEasyPostParcel() to listOf()),
        )
    }

    private fun buySwfRateRequest(
        rate: ShippingRate,
        brandCurrency: CurrencyUnit = USD,
        conversionRates: BrandOrderConversionRates = identityConversionRates(),
    ): BuySwfRateRequest {
        return BuySwfRateRequest(
            buyData = BuyShippingRateData(
                apiVendor = rate.apiVendor ?: ShippingApiVendor.EASYPOST,
                apiVendorOrderId = rate.apiVendorOrderId,
                apiVendorParcelId = null,
                apiVendorRateId = null,
                serviceName = rate.serviceName!!,
                carrierName = rate.carrierName!!,
                shippingAndHandlingCost = null,
                userType = PARENT_USER,
            ),
            brandToken = brandToken,
            primaryBrandOrderToken = Token.generate<BRAND_ORDER>(),
            brandCurrency = brandCurrency,
            retailerCurrency = brandCurrency,
            currencyConversionDateTime = null,
            isFreeShipping = false,
            conversionRates = conversionRates,
            originAddressToken = Token.generate<ADDRESS>(),
            destinationAddressToken = Token.generate(),
            isPickupRequested = false,
            isSignatureRequired = false,
            isEligibleForPackagingAndHandlingCost = false,
            shippingLabelPrintingPreference = null,
            shippingCostCapRetailerCurrency = moneyOf(100_00L, brandCurrency),
        )
    }

    private fun identityConversionRates(): BrandOrderConversionRates {
        val identityRate = CurrencyConversionRate(
            fromCurrency = USD.code,
            toCurrency = USD.code,
            rate = 1.0,
        )
        return BrandOrderConversionRates(
            brandToUsd = identityRate,
            brandToRetailer = identityRate,
        )
    }

    @Test
    fun `rates return prices with user funded shipping pricing policy for retailer funded shipping`() {
        val expectedEasyPostShippingRate = EasyPostShippingRate(
            carrier = "UPS",
            service = "ground",
            rate = 12_00L,
            listRate = 15_00L,
            retailRate = 20_00L,
            currencyUnit = USD,
        )
        val shippingRates = listOf(expectedEasyPostShippingRate)
        easyPostServiceApi.setEasypostShippingRates(shippingRates)

        val brandAddress = USA_ADDRESS
        val retailerAddress = USA_ADDRESS_SAN_FRANCISCO
        val validatedAddresses = getValidatedAddresses(
            senderAddress = brandAddress,
            recipientAddress = retailerAddress,
        )

        val shipWithFaireShippingRateEstimates = shipmentService.getShipWithFaireShippingRateEstimatesForCheckout(
            GetSwfRatesForReportingRequest(
                brandToken = brandToken,
                parcels = listOf(largeParcel),
                validatedAddresses = validatedAddresses,
                retailerToken = retailerToken,
                shouldFilter = true,
                brandCurrency = USD,
                isInternal = false,
            ),
        )

        val estimatedRates = shipWithFaireShippingRateEstimates.rates
        for (estimatedRate in estimatedRates) {
            // User funded shipping pricing policy is 50% -> $12 * 1.5 = $18
            assertThat(estimatedRate.cost).isEqualToUSD(18_00L)
            assertThat(estimatedRate.listCost).isEqualToUSD(15_00L)
            assertThat(estimatedRate.retailCost).isEqualToUSD(20_00L)
            assertThat(estimatedRate.faireCost).isEqualToUSD(12_00L)
        }
    }

    @Test
    fun `rates return prices with user funded shipping pricing policy for non retailer funded shipping`() {
        val expectedEasyPostShippingRate = EasyPostShippingRate(
            carrier = "UPS",
            service = "ground",
            rate = 12_00L,
            listRate = 15_00L,
            retailRate = 20_00L,
            currencyUnit = USD,
        )
        val shippingRates = listOf(expectedEasyPostShippingRate)
        easyPostServiceApi.setEasypostShippingRates(shippingRates)

        val validatedAddresses = getValidatedAddresses(
            senderAddress = USA_ADDRESS,
            recipientAddress = USA_ADDRESS_SAN_FRANCISCO,
        )
        val shipWithFaireShippingRateEstimates = shipmentService.getShipWithFaireShippingRateEstimatesForCheckout(
            GetSwfRatesForReportingRequest(
                brandToken = brandToken,
                parcels = listOf(largeParcel),
                validatedAddresses = validatedAddresses,
                retailerToken = retailerToken,
                shouldFilter = true,
                brandCurrency = USD,
                isInternal = false,
            ),
        )

        val estimatedRates = shipWithFaireShippingRateEstimates.rates
        for (estimatedRate in estimatedRates) {
            // User funded shipping pricing policy is 50% -> $12 * 1.5 = $18
            // The quoted prices includes margin for checkout even when retailer is not paying for shipping
            assertThat(estimatedRate.cost).isEqualToUSD(18_00L)
            assertThat(estimatedRate.listCost).isEqualToUSD(15_00L)
            assertThat(estimatedRate.retailCost).isEqualToUSD(20_00L)
            assertThat(estimatedRate.faireCost).isEqualToUSD(12_00L)
        }
    }

    private fun getValidatedAddresses(
        senderAddress: Address,
        recipientAddress: Address,
    ): ValidatedAddresses {
        return shippingAddressService.getValidatedAddresses(
            brandToken = brandToken,
            retailerToken = retailerToken,
            senderAddress = senderAddress.withIso3CountryCode(),
            recipientAddress = recipientAddress.withIso3CountryCode(),
        )
    }

    private fun Address.withIso3CountryCode(): Address {
        return copy(iso3CountryCode = iso3CountryCode ?: ISO3166Alpha3.valueOf(country!!))
    }

    private fun buildGetShippingRatesRequest(
        requestSenderAddress: Address,
        requestRecipientAddress: Address,
        parcels: List<Parcel>,
        dutiesBillTo: DutiesBillTo = DutiesBillTo.RETAILER,
        customsItems: List<CustomsItemData> = listOf(),
        brandCurrency: CurrencyUnit = USD,
    ): GetShippingRatesRequest {
        return GetShippingRatesRequest(
            validatedAddresses = getValidatedAddresses(
                senderAddress = requestSenderAddress,
                recipientAddress = requestRecipientAddress,
            ),
            parcels = parcels,
            customsItems = customsItems,
            contentInfo = ShipmentContentInfo(
                containsAlcohol = false,
                containsFoodAndBeverageProducts = false,
            ),
            orderContext = OrderShippingContext(
                externalReference = brandToken.id,
                currency = brandCurrency,
                shipperInformation = ShipmentPurchaserInformation(userIdentifier = brandToken.id),
                receiverInformation = ShipmentReceiverInformation(
                    userIdentifier = retailerToken.id,
                    emailAddress = null,
                ),
            ),
            isInternalShipment = false,
            pricingConfig = ShipmentPricingConfig(dutiesTaxesAndFeesBilledTo = dutiesBillTo),
            shippingPreferences = ShippingPreferences(),
        )
    }

    private fun buildParallelCarrierRatesRequest(
        requestSenderAddress: Address,
        requestRecipientAddress: Address,
        parcels: List<Parcel>,
    ): GetShippingRatesRequest {
        // DTF billed to Faire routes through CarrierRatesGraph, matching the old brand-order rates path.
        return buildGetShippingRatesRequest(
            requestSenderAddress = requestSenderAddress,
            requestRecipientAddress = requestRecipientAddress,
            parcels = parcels,
            dutiesBillTo = DutiesBillTo.FAIRE,
        )
    }
}
