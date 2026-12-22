package com.faire.shipments

import com.faire.address.AddressFixtures
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.currencyUnit
import com.faire.core.money.div
import com.faire.core.money.isEqualToFaireMoney
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.money.FakeConversionRateRetriever
import com.faire.persistence.Transactor
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ShippingApiVendor
import com.faire.proto.data.ShippingRate
import com.faire.proto.easypost.EasyPostAccount
import com.faire.proto.measurements.Dimension
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Weight
import com.faire.proto.shipping.Parcel
import com.faire.proto.shipping.ShipWithFairePassedOnDiscount
import com.faire.proto.shipping.api.GetShipWithFaireShippingRatesResponse
import com.faire.settings.SettingsMutator
import com.faire.settings.ShipWithFaireSetting.SHIP_WITH_FAIRE_PASSED_ON_DISCOUNT_BPS_BY_CARRIER_SERVICE
import com.faire.shipments.addresses.data.ExpandedAddress
import com.faire.shipments.brand_orders.BrandOrderConversionRates
import com.faire.shipments.rates.BuySwfRateResult
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.vendor.easypost.FakeEasyPostServiceApi
import com.faire.vendor.easypost.FakeEasyPostServiceApi.EasyPostShippingRate
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.GBP
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = true)
internal class ShipWithFaireUserFundedShippingPricingPolicyTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var shipWithFaireTestHelper: ShipWithFaireTestHelper

    @Inject
    private lateinit var conversionRateRetriever: FakeConversionRateRetriever

    @Inject
    private lateinit var easyPostServiceApi: FakeEasyPostServiceApi

    @Inject
    private lateinit var transactor: Transactor

    private val brandToken: Token<BRAND> = Token.generate()
    private val originAddressToken = Token.generate<ADDRESS>()
    private val destinationAddressToken = Token.generate<ADDRESS>()

    private val fromAddress = ExpandedAddress(
        address = AddressFixtures.USA_ADDRESS_NEW_YORK,
        company = "Test",
        email = null,
        phoneNumber = "5555555555",
    )
    private val toAddress = ExpandedAddress(
        address = AddressFixtures.USA_ADDRESS_BOSTON,
        company = "Test",
        email = null,
        phoneNumber = "5555555555",
    )

    private val regularParcel = Parcel(
        dimension = Dimension(length = 12.0, width = 12.0, height = 12.0, unit = DistanceUnit.INCHES),
        weight = Weight(weightValue = 50.0, weightUnit = MassUnit.POUNDS),
    )
    private val smallParcel = Parcel(
        dimension = Dimension(length = 2.0, width = 2.0, height = 2.0, unit = DistanceUnit.INCHES),
        weight = Weight(weightValue = 10.0, weightUnit = MassUnit.POUNDS),
    )

    @Test
    fun `swf will get user funded shipping pricing policy price with setting on`() {
        val expectedEasyPostShippingRate = EasyPostShippingRate(
            carrier = "UPS",
            rate = 12_00L,
            listRate = 15_00L,
            retailRate = 20_00L,
            currencyUnit = USD,
        )
        val shippingRates = listOf(expectedEasyPostShippingRate)

        easyPostServiceApi.setEasypostShippingRates(shippingRates)

        val getShippingRatesResponse = getShippingRates()

        // $12 * 1.5 = $18
        val expectedCost = moneyOf(18_00L, USD)
        with(getShippingRatesResponse.rates.single()) {
            assertThat(carrierName).isEqualTo("UPS")
            assertThat(cost).isEqualTo(expectedCost)
        }

        val selectedShippingRate = getShippingRatesResponse.rates.single()
        val buyShippingRateResponse = buyShipWithFaireShippingRate(
            rate = selectedShippingRate,
        )
        assertBuyShipWithFaireRateAndShipments(
            buyShippingRateResponse = buyShippingRateResponse,
            selectedShippingRate = selectedShippingRate,
            expectedCostWithPricingPolicy = expectedCost,
            expectedEasyPostShippingRate = expectedEasyPostShippingRate,
        )
    }

    @Test
    fun `swf will get user funded shipping pricing policy price without margin with brand funded free shipping`() {
        val expectedEasyPostShippingRate = EasyPostShippingRate(
            carrier = "UPS",
            rate = 12_00L,
            listRate = 15_00L,
            retailRate = 20_00L,
            currencyUnit = USD,
        )
        val shippingRates = listOf(expectedEasyPostShippingRate)

        easyPostServiceApi.setEasypostShippingRates(shippingRates)

        val getShippingRatesResponse = getShippingRates(
            isFreeShipping = true,
        )

        // $12 is Faire's price and we apply no margin
        val expectedCost = moneyOf(12_00L, USD)
        with(getShippingRatesResponse.rates.single()) {
            assertThat(carrierName).isEqualTo("UPS")
            assertThat(cost).isEqualTo(expectedCost)
        }

        val selectedShippingRate = getShippingRatesResponse.rates.single()
        val buyShippingRateResponse = buyShipWithFaireShippingRate(
            rate = selectedShippingRate,
            isFreeShipping = true,
        )
        assertBuyShipWithFaireRateAndShipments(
            buyShippingRateResponse = buyShippingRateResponse,
            selectedShippingRate = selectedShippingRate,
            expectedCostWithPricingPolicy = expectedCost,
            expectedEasyPostShippingRate = expectedEasyPostShippingRate,
        )
    }

    @Test
    fun `swf will get user funded shipping pricing policy price without margin with faire funded free shipping`() {
        val expectedEasyPostShippingRate = EasyPostShippingRate(
            carrier = "UPS",
            rate = 12_00L,
            listRate = 15_00L,
            retailRate = 20_00L,
            currencyUnit = USD,
        )
        val shippingRates = listOf(expectedEasyPostShippingRate)

        easyPostServiceApi.setEasypostShippingRates(shippingRates)

        val getShippingRatesResponse = getShippingRates(
            isFreeShipping = true,
        )

        // $12 is Faire's price and we apply no margin
        val expectedCost = moneyOf(12_00L, USD)
        with(getShippingRatesResponse.rates.single()) {
            assertThat(carrierName).isEqualTo("UPS")
            assertThat(cost).isEqualTo(expectedCost)
        }

        val selectedShippingRate = getShippingRatesResponse.rates.single()
        val buyShippingRateResponse = buyShipWithFaireShippingRate(
            rate = selectedShippingRate,
            isFreeShipping = true,
        )
        assertBuyShipWithFaireRateAndShipments(
            buyShippingRateResponse = buyShippingRateResponse,
            selectedShippingRate = selectedShippingRate,
            expectedCostWithPricingPolicy = expectedCost,
            expectedEasyPostShippingRate = expectedEasyPostShippingRate,
        )
    }

    @Test
    fun `swf will get user funded shipping pricing policy for multi-parcel order`() {
        val expectedEasyPostShippingRate = EasyPostShippingRate(
            carrier = "UPS",
            rate = 24_00L,
            listRate = 30_00L,
            retailRate = 40_00L,
            currencyUnit = USD,
        )
        val shippingRates = listOf(
            expectedEasyPostShippingRate,
            EasyPostShippingRate("USPS", rate = 90_00L, listRate = 90_00L, retailRate = 90_00L, currencyUnit = USD),
        )

        easyPostServiceApi.setEasypostShippingRates(shippingRates)

        val getShippingRatesResponse = getShippingRates(
            parcels = listOf(regularParcel, smallParcel),
        )
        // $24 * 1.5 = $36
        val expectedCost = moneyOf(36_00L, USD)
        with(getShippingRatesResponse.rates.single { it.carrierName == "UPS" }) {
            assertThat(cost).isEqualTo(expectedCost)
        }

        with(getShippingRatesResponse.rates.single { it.carrierName == "USPS" }) {
            // No margin is taken on USPS, 2 parcels = $90 * 2 = $180
            assertThat(cost).isEqualTo(moneyOf(180_00L, USD))
        }

        val selectedShippingRate = getShippingRatesResponse.rates.single { it.carrierName == "UPS" }
        val buyShippingRateResponse = buyShipWithFaireShippingRate(
            rate = selectedShippingRate,
        )
        assertBuyShipWithFaireRateAndShipments(
            buyShippingRateResponse = buyShippingRateResponse,
            selectedShippingRate = selectedShippingRate,
            expectedCostWithPricingPolicy = expectedCost,
            expectedEasyPostShippingRate = expectedEasyPostShippingRate,
            numberOfParcels = 2,
        )
    }

    @Test
    fun `swf will get user funded shipping pricing policy price with margin adjustment`() {
        val expectedEasyPostShippingRate = EasyPostShippingRate(
            carrier = "UPS",
            rate = 10_00L,
            listRate = 15_00L,
            retailRate = 20_00L,
            currencyUnit = USD,
        )
        val shippingRates = listOf(
            expectedEasyPostShippingRate,
            // We don't charge margin for USPS
            EasyPostShippingRate("USPS", rate = 12_00L, listRate = 20_00L, retailRate = 18_00L, currencyUnit = USD),
        )

        easyPostServiceApi.setEasypostShippingRates(shippingRates)

        val getShippingRatesResponse = getShippingRates()
        // UPS is originally calculated based on user funded shipping pricing policy.
        // Then the cost is adjusted to be $10.00 + (0.9 * ($12.00 - $10.00)) = $11.80
        val expectedCostMinorWithAdjustment = moneyOf(11_80L, USD)
        with(getShippingRatesResponse.rates.single { it.carrierName == "UPS" }) {
            assertThat(cost).isEqualTo(expectedCostMinorWithAdjustment)
        }

        with(getShippingRatesResponse.rates.single { it.carrierName == "USPS" }) {
            // No margin is taken on USPS
            assertThat(cost).isEqualTo(moneyOf(12_00L, USD))
        }

        val selectedShippingRate = getShippingRatesResponse.rates.single { it.carrierName == "UPS" }
        val buyShippingRateResponse = buyShipWithFaireShippingRate(
            rate = selectedShippingRate,
        )
        assertBuyShipWithFaireRateAndShipments(
            buyShippingRateResponse = buyShippingRateResponse,
            selectedShippingRate = selectedShippingRate,
            expectedCostWithPricingPolicy = expectedCostMinorWithAdjustment,
            expectedEasyPostShippingRate = expectedEasyPostShippingRate,
        )
    }

    @Test
    fun `swf will get and buy user funded shipping pricing policy price without margin adjustment even if margin pricing policy would give margin adjustment`() {
        val shippingRates = listOf(
            EasyPostShippingRate("UPS", rate = 10_00L, listRate = 10_00L, retailRate = 10_00L, currencyUnit = USD),
            EasyPostShippingRate("FedEx", rate = 12_00L, listRate = 15_00L, retailRate = 20_00L, currencyUnit = USD),
            EasyPostShippingRate("Acme", rate = 11_00L, listRate = 20_00L, retailRate = 40_00L, currencyUnit = USD),
        )

        easyPostServiceApi.setEasypostShippingRates(shippingRates)

        val getShippingRatesResponse = getShippingRates()
        with(getShippingRatesResponse.rates) {
            // $10 * 1.5 = $15
            assertThat(single { it.carrierName == "UPS" }.cost).isEqualToUSD(15_00L)
            // $12 * 1.5 = $18
            assertThat(single { it.carrierName == "FedEx" }.cost).isEqualToUSD(18_00L)
            // $11 * 1.5 = $16.50
            assertThat(single { it.carrierName == "Acme" }.cost).isEqualToUSD(16_50L)
        }

        val selectedShippingRate = getShippingRatesResponse.rates.single { it.carrierName == "Acme" }
        val buyShippingRateResponse = buyShipWithFaireShippingRate(
            rate = selectedShippingRate,
        )
        assertBuyShipWithFaireRateAndShipments(
            buyShippingRateResponse = buyShippingRateResponse,
            selectedShippingRate = selectedShippingRate,
            expectedCostWithPricingPolicy = moneyOf(16_50, USD),
            expectedEasyPostShippingRate = shippingRates[2],
        )
    }

    @Test
    fun `swf will get user funded shipping pricing policy price with margin adjustment and for multi-parcel order`() {
        val expectedEasyPostShippingRate = EasyPostShippingRate(
            carrier = "UPS",
            rate = 20_00L,
            listRate = 30_00L,
            retailRate = 40_00L,
            currencyUnit = USD,
        )
        val shippingRates = listOf(
            expectedEasyPostShippingRate,
            // We don't charge margin for USPS
            EasyPostShippingRate("USPS", rate = 12_00L, listRate = 20_00L, retailRate = 18_00L, currencyUnit = USD),
        )

        easyPostServiceApi.setEasypostShippingRates(shippingRates)

        val getShippingRatesResponse = getShippingRates(
            parcels = listOf(regularParcel, smallParcel),
        )
        // UPS is originally calculated based on user funded shipping pricing policy.
        // For UPS, the response from EasyPost is split between parcels whereas USPS is returned post-split, so we multiply
        // the USPS cost by 2.
        // Then the cost is adjusted to be $20.00 + (0.9 * ((2 * $12.00) - $20.00)) = $23.60
        val expectedCostMinorWithAdjustment = moneyOf(23_60L, USD)
        with(getShippingRatesResponse.rates.single { it.carrierName == "UPS" }) {
            assertThat(cost).isEqualTo(expectedCostMinorWithAdjustment)
        }

        with(getShippingRatesResponse.rates.single { it.carrierName == "USPS" }) {
            // No margin is taken on USPS
            assertThat(cost).isEqualTo(moneyOf(24_00L, USD))
        }

        val selectedShippingRate = getShippingRatesResponse.rates.single { it.carrierName == "UPS" }
        val buyShippingRateResponse = buyShipWithFaireShippingRate(
            rate = selectedShippingRate,
        )
        assertBuyShipWithFaireRateAndShipments(
            buyShippingRateResponse = buyShippingRateResponse,
            selectedShippingRate = selectedShippingRate,
            expectedCostWithPricingPolicy = expectedCostMinorWithAdjustment,
            expectedEasyPostShippingRate = expectedEasyPostShippingRate,
            numberOfParcels = 2,
        )
    }

    @Test
    fun `swf will get user funded shipping pricing policy price for different currencies`() {
        conversionRateRetriever.configureRate(GBP, USD, 2.0)

        val expectedEasyPostShippingRate = EasyPostShippingRate(
            carrier = "UPS",
            rate = 12_00L,
            listRate = 15_00L,
            retailRate = 20_00L,
            currencyUnit = USD,
        )
        val shippingRates = listOf(expectedEasyPostShippingRate)

        easyPostServiceApi.setEasypostShippingRates(shippingRates)

        val getShippingRatesResponse = getShippingRates(
            currencyUnit = GBP,
        )
        // 12 * 1.5 = $18 / 2 = £9
        val expectedCost = moneyOf(9_00L, GBP)
        assertThat(expectedCost.amountCents).isEqualTo(9_00L)
        assertThat(expectedCost.currencyUnit()).isEqualTo(GBP)
        with(getShippingRatesResponse.rates.single()) {
            assertThat(carrierName).isEqualTo("UPS")
            assertThat(cost!!.copy(originalCurrency = null, originalAmountCents = null)).isEqualTo(expectedCost)
        }

        val selectedShippingRate = getShippingRatesResponse.rates.single()
        val buyShippingRateResponse = buyShipWithFaireShippingRate(
            rate = selectedShippingRate,
            currencyUnit = GBP,
        )
        assertBuyShipWithFaireRateAndShipments(
            buyShippingRateResponse = buyShippingRateResponse,
            selectedShippingRate = selectedShippingRate,
            expectedCostWithPricingPolicy = expectedCost,
            expectedEasyPostShippingRate = expectedEasyPostShippingRate,
        )
    }

    @Test
    fun `swf will get rate with margin override for carrier account, no service, even when user funded shipping pricing policy is enabled`() {
        val expectedEasyPostShippingRate = EasyPostShippingRate(
            carrier = "UPS",
            rate = 12_00L,
            listRate = 15_00L,
            retailRate = 20_00L,
            currencyUnit = USD,
        )
        val shippingRates = listOf(expectedEasyPostShippingRate)

        val carrierAccountId = carrierAccountId(expectedEasyPostShippingRate)
        settingsMutator.writeSingleValue(
            setting = SHIP_WITH_FAIRE_PASSED_ON_DISCOUNT_BPS_BY_CARRIER_SERVICE,
            value = listOf(
                ShipWithFairePassedOnDiscount(
                    vendorCarrierAccountId = carrierAccountId,
                    vendor = ShippingApiVendor.EASYPOST,
                    allOthersPassedOnDiscountBps = 100_00L,
                    servicePassedOnDiscountBps = mapOf(),
                ),
            ),
        )

        easyPostServiceApi.setEasypostShippingRates(shippingRates)

        val getShippingRatesResponse = getShippingRates()
        // No margin for this carrier account
        val expectedCost = moneyOf(12_00L, USD)
        with(getShippingRatesResponse.rates.single()) {
            assertThat(carrierName).isEqualTo("UPS")
            assertThat(cost).isEqualTo(expectedCost)
        }

        val selectedShippingRate = getShippingRatesResponse.rates.single()
        val buyShippingRateResponse = buyShipWithFaireShippingRate(
            rate = selectedShippingRate,
        )
        assertBuyShipWithFaireRateAndShipments(
            buyShippingRateResponse = buyShippingRateResponse,
            selectedShippingRate = selectedShippingRate,
            expectedCostWithPricingPolicy = expectedCost,
            expectedEasyPostShippingRate = expectedEasyPostShippingRate,
        )
    }

    @Test
    fun `swf will get rate with margin override for carrier account, with service, even when user funded shipping pricing policy is enabled`() {
        val expectedEasyPostShippingRate = EasyPostShippingRate(
            carrier = "UPS",
            service = "Ground",
            rate = 12_00L,
            listRate = 15_00L,
            retailRate = 20_00L,
            currencyUnit = USD,
        )
        val shippingRates = listOf(expectedEasyPostShippingRate)

        val carrierAccountId = carrierAccountId(expectedEasyPostShippingRate)
        settingsMutator.writeSingleValue(
            setting = SHIP_WITH_FAIRE_PASSED_ON_DISCOUNT_BPS_BY_CARRIER_SERVICE,
            value = listOf(
                ShipWithFairePassedOnDiscount(
                    vendorCarrierAccountId = carrierAccountId,
                    vendor = ShippingApiVendor.EASYPOST,
                    allOthersPassedOnDiscountBps = 0L,
                    servicePassedOnDiscountBps = mapOf("Ground" to 100_00L),
                ),
            ),
        )

        easyPostServiceApi.setEasypostShippingRates(shippingRates)

        val getShippingRatesResponse = getShippingRates()
        // No margin for this carrier account and service
        val expectedCost = moneyOf(12_00L, USD)
        with(getShippingRatesResponse.rates.single()) {
            assertThat(carrierName).isEqualTo("UPS")
            assertThat(cost).isEqualTo(expectedCost)
        }

        val selectedShippingRate = getShippingRatesResponse.rates.single()
        val buyShippingRateResponse = buyShipWithFaireShippingRate(
            rate = selectedShippingRate,
        )
        assertBuyShipWithFaireRateAndShipments(
            buyShippingRateResponse = buyShippingRateResponse,
            selectedShippingRate = selectedShippingRate,
            expectedCostWithPricingPolicy = expectedCost,
            expectedEasyPostShippingRate = expectedEasyPostShippingRate,
        )
    }

    @Test
    fun `swf will get rate with no margin override for carrier account when other carriers do have overrides`() {
        val expectedEasyPostShippingRate = EasyPostShippingRate(
            carrier = "FedEx",
            rate = 12_00L,
            listRate = 15_00L,
            retailRate = 20_00L,
            currencyUnit = USD,
        )
        val noMarginEasyPostShippingRate = EasyPostShippingRate(
            carrier = "UPS",
            service = "Ground",
            rate = 10_00L,
            listRate = 15_00L,
            retailRate = 20_00L,
            currencyUnit = USD,
        )
        val shippingRates = listOf(expectedEasyPostShippingRate, noMarginEasyPostShippingRate)

        val carrierAccountId = carrierAccountId(noMarginEasyPostShippingRate)
        settingsMutator.writeSingleValue(
            setting = SHIP_WITH_FAIRE_PASSED_ON_DISCOUNT_BPS_BY_CARRIER_SERVICE,
            value = listOf(
                ShipWithFairePassedOnDiscount(
                    vendorCarrierAccountId = carrierAccountId,
                    vendor = ShippingApiVendor.EASYPOST,
                    allOthersPassedOnDiscountBps = 0L,
                    servicePassedOnDiscountBps = mapOf("Ground" to 100_00L),
                ),
            ),
        )

        easyPostServiceApi.setEasypostShippingRates(shippingRates)

        val getShippingRatesResponse = getShippingRates()

        // $12 * 1.5 = $18
        val expectedCost = moneyOf(18_00L, USD)
        with(getShippingRatesResponse.rates.single { it.carrierName == "FedEx" }) {
            assertThat(cost).isEqualTo(expectedCost)
        }

        // No margin for this carrier account and service
        val expectedNoMarginCost = moneyOf(noMarginEasyPostShippingRate.rate, USD)
        with(getShippingRatesResponse.rates.single { it.carrierName == "UPS" }) {
            assertThat(cost).isEqualTo(expectedNoMarginCost)
        }

        val selectedShippingRate = getShippingRatesResponse.rates.single { it.carrierName == "FedEx" }
        val buyShippingRateResponse = buyShipWithFaireShippingRate(
            rate = selectedShippingRate,
        )
        assertBuyShipWithFaireRateAndShipments(
            buyShippingRateResponse = buyShippingRateResponse,
            selectedShippingRate = selectedShippingRate,
            expectedCostWithPricingPolicy = expectedCost,
            expectedEasyPostShippingRate = expectedEasyPostShippingRate,
        )
    }

    private fun getShippingRates(
        parcels: List<Parcel> = listOf(regularParcel),
        currencyUnit: CurrencyUnit = USD,
        isFreeShipping: Boolean = false,
    ): GetShipWithFaireShippingRatesResponse = shipWithFaireTestHelper.getShipWithFaireShippingRates(
        brandToken = brandToken,
        parcels = parcels,
        fromAddress = fromAddress,
        toAddress = toAddress,
        currency = currencyUnit,
        isFreeShipping = isFreeShipping,
    )

    private fun buyShipWithFaireShippingRate(
        rate: ShippingRate,
        currencyUnit: CurrencyUnit = USD,
        isFreeShipping: Boolean = false,
    ): BuySwfRateResult = shipWithFaireTestHelper.buyShipWithFaireShippingRate(
        brandToken = brandToken,
        rate = rate,
        originAddressToken = originAddressToken,
        destinationAddressToken = destinationAddressToken,
        brandCurrency = currencyUnit,
        isFreeShipping = isFreeShipping,
        conversionRates = conversionRates(currencyUnit),
    )

    private fun conversionRates(currencyUnit: CurrencyUnit): BrandOrderConversionRates {
        val brandToUsdRate = requireNotNull(
            conversionRateRetriever.getCurrencyConversionRate(currencyUnit, USD),
        ) {
            "Missing conversion rate from $currencyUnit to $USD"
        }
        return BrandOrderConversionRates(
            brandToUsd = brandToUsdRate,
            brandToRetailer = brandToUsdRate,
        )
    }

    private fun carrierAccountId(easyPostShippingRate: EasyPostShippingRate): String {
        return "easypost_${easyPostShippingRate.carrier}_${easyPostShippingRate.service}_id"
    }

    private fun assertBuyShipWithFaireRateAndShipments(
        buyShippingRateResponse: BuySwfRateResult,
        selectedShippingRate: ShippingRate,
        expectedCostWithPricingPolicy: FaireMoney,
        expectedEasyPostShippingRate: EasyPostShippingRate,
        numberOfParcels: Int = 1,
    ) {
        with(buyShippingRateResponse) {
            assertThat(carrier).isEqualTo(selectedShippingRate.carrierName)
            assertThat(service).isEqualTo(selectedShippingRate.serviceName)
            assertThat(shippingLabelCost).isEqualTo(expectedCostWithPricingPolicy)
        }

        val shipments = buyShippingRateResponse.shipmentEvents
        assertThat(shipments.size).isEqualTo(numberOfParcels)
        transactor.callPrimaryReadOnly { session ->
            val dbShipments = ShippingShipmentQueries.findByTokens(session, shipments.map { it.token })
            for (dbShipment in dbShipments) {
                assertThat(dbShipment.easyPostShipment?.account).isEqualTo(EasyPostAccount.FAIRE)
                assertThat(dbShipment.easyPostOriginalRetailRateCents)
                    .isEqualTo(expectedEasyPostShippingRate.retailRate!! / numberOfParcels)
                assertThat(dbShipment.easyPostOriginalListRateCents)
                    .isEqualTo(expectedEasyPostShippingRate.listRate!! / numberOfParcels)
                assertThat(dbShipment.easyPostOriginalRateCents)
                    .isEqualTo(expectedEasyPostShippingRate.rate / numberOfParcels)
                assertThat(dbShipment.faireCostInUsd).isEqualToUSD(expectedEasyPostShippingRate.rate / numberOfParcels)
                assertThat(dbShipment.coveredCostShownToBrand)
                    .isEqualToFaireMoney(expectedCostWithPricingPolicy.div(numberOfParcels))
            }
        }
    }

    private val DbShippingShipment.faireCostInUsd: FaireMoney?
        get() = faireCostCents?.let { moneyOf(it, USD) }

    private val DbShippingShipment.coveredCostShownToBrand: FaireMoney
        get() = moneyOf(coveredCostShownBrandMinor, brandCurrency!!)
}
