package com.faire.shipments.ship_with_faire

import com.faire.address.AddressFixtures
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.bpsToRate
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToEUR
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.money.ConversionRateRetriever
import com.faire.persistence.Transactor
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ShippingRate
import com.faire.proto.easypost.EasyPostAccount
import com.faire.proto.easypost.EasyPostAddress
import com.faire.proto.easypost.EasyPostCarrierService
import com.faire.proto.easypost.EasyPostRate
import com.faire.proto.easypost.EasyPostRateInflation
import com.faire.proto.iso3166.ISO3166Alpha3.FRA
import com.faire.proto.iso3166.ISO3166Alpha3.USA
import com.faire.proto.measurements.Dimension
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Weight
import com.faire.proto.shipping.Parcel
import com.faire.proto.shipping.api.GetShipWithFaireShippingRatesResponse
import com.faire.settings.EasyPostSetting.EASY_POST_RATE_INFLATION
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.settings.ShipWithFaireSetting.SHIP_WITH_FAIRE_ENABLED_FROM_COUNTRIES
import com.faire.settings.ShipWithFaireSetting.SHIP_WITH_FAIRE_USER_FUNDED_SHIPPING_PRICING_POLICY_MARGIN_BPS
import com.faire.shipments.ShipWithFaireTestHelper
import com.faire.shipments.addresses.data.ExpandedAddress
import com.faire.shipments.brand_orders.BrandOrderConversionRates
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
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Tests for Ship with Faire rate inflation. This is a test for the rate inflation logic that was initially designed
 * for UPS US originated rates to increase the shipping cost for retailers. This was done to increase the number of
 * FedEx shipments to not fall behind on our FedEx volume commitment.
 *
 * This is the service-side equivalent of the monolith GET-path rate-inflation tests, exercised directly against
 * [ShipmentService.getShipWithFaireShippingRatesResponse] (the filtered rates RPC).
 *
 * See more details [here](https://www.notion.so/faire/FedEx-and-UPS-competitive-strategy-e3b761b44e2a493c935b2dd41a50a50a)
 */
@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = true)
internal class ShipWithFaireRateInflationTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var shipWithFaireTestHelper: ShipWithFaireTestHelper

    @Inject
    private lateinit var easyPostServiceApi: FakeEasyPostServiceApi

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var conversionRateRetriever: ConversionRateRetriever

    private val brandToken = Token.generate<BRAND>()
    private val originAddressToken = Token.generate<ADDRESS>()
    private val destinationAddressToken = Token.generate<ADDRESS>()

    @BeforeEach
    fun setup() {
        settingsMutator.writeSingleValue(
            setting = SHIP_WITH_FAIRE_ENABLED_FROM_COUNTRIES,
            value = listOf(USA, FRA),
        )
        settingsMutator.writeSingleValue(
            setting = SHIP_WITH_FAIRE_USER_FUNDED_SHIPPING_PRICING_POLICY_MARGIN_BPS,
            value = 50_00L,
        )
        settingsMutator.writeSingleValue(
            setting = EASY_POST_RATE_INFLATION,
            value = mapOf(
                EasyPostRateInflation(
                    carrierService = EasyPostCarrierService(
                        carrier = "UPS",
                    ),
                    fromAddress = EasyPostAddress(
                        country = "US",
                    ),
                ) to 4_00L,
            ),
        )
        // Carrier accounts are intentionally not overridden: TestShippingAppModule installs the
        // settings config, so SHIP_WITH_FAIRE_CARRIER_ACCOUNTS resolves to the same carrier
        // definitions the monolith inherited via prod config.
    }

    @Test
    fun `easy Post list and retail are not filled if missing currency`() {
        // This is a regression test as this case was throwing a NPE.
        easyPostServiceApi.setRawEasypostShippingRates(
            listOf(
                EasyPostRate(
                    carrier = "USPS",
                    carrier_account_id = "easypost_usps_id",
                    service = "service",
                    rate = "10.05",
                    retail_rate = "10.02",
                    list_rate = "10.03",
                    currency = "USD",
                    retail_currency = null,
                    list_currency = null,
                    id = "USPS_service",
                ),
            ),
        )

        val shippingRatesResponse = getShippingRates(CurrencyUnit.USD)
        with(shippingRatesResponse) {
            // Rate directly from easyPostRate: $10.05
            assertThat(rates.single { it.carrierName == "USPS" }.cost).isEqualToUSD(1005L)
        }

        purchaseSelectedShippingRate(
            rate = shippingRatesResponse.rates.first(),
        )
    }

    @Test
    fun `Easy Post rate is inflated for UPS US originated orders and dbShipment does not change Faire's cost`() {
        val shippingRates = listOf(
            EasyPostShippingRate(
                carrier = "UPS",
                rate = 10_00L,
                listRate = 20_00L,
                retailRate = 30_00L,
                currencyUnit = CurrencyUnit.USD,
            ),
        )
        easyPostServiceApi.setEasypostShippingRates(shippingRates)

        val shipmentTokens = createShipmentsWithSelectedRate()
        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByTokens(session, shipmentTokens).single()
            assertThat(dbShipment.easyPostShipment?.account).isEqualTo(EasyPostAccount.FAIRE)
            assertThat(dbShipment.easyPostOriginalRetailRateCents).isEqualTo(30_00L)
            assertThat(dbShipment.easyPostOriginalListRateCents).isEqualTo(20_00L)
            assertThat(dbShipment.easyPostOriginalRateCents).isEqualTo(10_00L)
            assertThat(dbShipment.easyPostInflatedRateCents).isEqualTo(10_40L)
            assertThat(dbShipment.faireCostInUsd).isEqualToUSD(10_00L)

            // Inflated rate is $10.40
            // Retailer paid shipping margin is 50% -> $10.40 * 1.5 = $15.60
            assertThat(dbShipment.coveredCostShownToBrand).isEqualToUSD(15_60L)
        }
    }

    @Test
    fun `Easy Post rate is not inflated for UPS EU originated orders and dbShipment does not change Faire's cost`() {
        val shippingRates = listOf(
            EasyPostShippingRate(
                carrier = "UPS",
                rate = 10_00L,
                listRate = 20_00L,
                retailRate = 30_00L,
                currencyUnit = CurrencyUnit.EUR,
            ),
        )
        easyPostServiceApi.setEasypostShippingRates(shippingRates)

        val shipmentTokens = createShipmentsWithSelectedRate(
            fromAddress = euFromAddress,
            currency = CurrencyUnit.EUR,
        )
        transactor.callPrimaryReadOnly { session ->
            val dbShipment = ShippingShipmentQueries.findByTokens(session, shipmentTokens).single()
            assertThat(dbShipment.easyPostShipment?.account).isEqualTo(EasyPostAccount.FAIRE)
            assertThat(dbShipment.easyPostOriginalRetailRateCents).isEqualTo(30_00L)
            assertThat(dbShipment.easyPostOriginalListRateCents).isEqualTo(20_00L)
            assertThat(dbShipment.easyPostOriginalRateCents).isEqualTo(10_00L)
            assertThat(dbShipment.easyPostInflatedRateCents).isNull()
            // 10€ = $12.50
            assertThat(dbShipment.faireCostInUsd).isEqualToUSD(12_50L)
            // (20€ - 10€) / 2 + 10€ = 15€
            assertThat(dbShipment.coveredCostShownToBrand).isEqualToEUR(15_00L)
        }
    }

    @Test
    fun `Easy Post rate is inflated for UPS US originated orders and dbShipment does not change Faire's cost for multi-parcel`() {
        val shippingRates = listOf(
            EasyPostShippingRate(
                carrier = "UPS",
                rate = 10_00L,
                listRate = 20_00L,
                retailRate = 30_00L,
                currencyUnit = CurrencyUnit.USD,
            ),
        )
        easyPostServiceApi.setEasypostShippingRates(shippingRates)

        val shipmentTokens = createShipmentsWithSelectedRate(parcelsCount = 3)
        transactor.callPrimaryReadOnly { session ->
            val dbShipments = ShippingShipmentQueries.findByTokens(session, shipmentTokens)
            assertThat(dbShipments).hasSize(3)
            for (dbShipment in dbShipments) {
                assertThat(dbShipment.easyPostShipment?.account).isEqualTo(EasyPostAccount.FAIRE)
                assertThat(dbShipment.easyPostOriginalRetailRateCents).isEqualTo(10_00L)
                assertThat(dbShipment.easyPostOriginalListRateCents).isEqualTo(6_67L)
                assertThat(dbShipment.easyPostOriginalRateCents).isEqualTo(3_33L)
                // $3.33 * 1.04 = $3.46
                assertThat(dbShipment.easyPostInflatedRateCents).isEqualTo(3_46L)
                assertThat(dbShipment.faireCostInUsd).isEqualToUSD(3_33L)
                // $10.40 / 3 = $3.46

                // Inflated rate is $10.40
                // Retailer paid shipping margin is 50% -> $10.40 * 1.5 = $15.60 / 3 = $5.19
                assertThat(dbShipment.coveredCostShownToBrand).isEqualToUSD(5_19L)
            }
        }
    }

    @Test
    fun `Easy Post rate is not inflated for UPS EU originated orders and dbShipment does not change Faire's cost for multi-parcel`() {
        val shippingRates = listOf(
            EasyPostShippingRate(
                carrier = "UPS",
                rate = 10_00L,
                listRate = 20_00L,
                retailRate = 30_00L,
                currencyUnit = CurrencyUnit.EUR,
            ),
        )
        easyPostServiceApi.setEasypostShippingRates(shippingRates)

        val shipmentTokens = createShipmentsWithSelectedRate(
            fromAddress = euFromAddress,
            currency = CurrencyUnit.EUR,
            parcelsCount = 3,
        )
        transactor.callPrimaryReadOnly { session ->
            val dbShipments = ShippingShipmentQueries.findByTokens(session, shipmentTokens)
            assertThat(dbShipments).hasSize(3)
            for (dbShipment in dbShipments) {
                assertThat(dbShipment.easyPostShipment?.account).isEqualTo(EasyPostAccount.FAIRE)
                assertThat(dbShipment.easyPostOriginalRetailRateCents).isEqualTo(10_00L)
                assertThat(dbShipment.easyPostOriginalListRateCents).isEqualTo(6_67L)
                assertThat(dbShipment.easyPostOriginalRateCents).isEqualTo(3_33L)
                assertThat(dbShipment.easyPostInflatedRateCents).isNull()
                // 10€ = $12.50
                // $12.50 / 3 = $4.16
                assertThat(dbShipment.faireCostInUsd).isEqualToUSD(4_16L)

                // 10€ / 3 parcels = 3.33€
                // Retailer paid shipping margin is 50% -> 3.33€ * 1.5 = 4.99€
                assertThat(dbShipment.coveredCostShownToBrand).isEqualToEUR(4_99L)
            }
        }
    }

    @Test
    fun `Easy Post rate is inflated for UPS US originated orders`() {
        val shippingRates = listOf(
            EasyPostShippingRate(
                carrier = "UPS",
                rate = 10_00L,
                listRate = 20_00L,
                retailRate = 30_00L,
                currencyUnit = CurrencyUnit.USD,
            ),
        )
        easyPostServiceApi.setEasypostShippingRates(shippingRates)

        val shippingRatesResponse = getShippingRates(CurrencyUnit.USD)
        with(shippingRatesResponse) {
            assertThat(rates.single { it.carrierName == "UPS" }.cost)
                .isEqualTo(shippingRates[0].inflatedExpectedShippingRate("UPS", "US"))
        }
    }

    @Test
    fun `Easy Post rate is not inflated for UPS EU originated orders`() {
        val shippingRates = listOf(
            EasyPostShippingRate(
                carrier = "UPS",
                rate = 10_00L,
                listRate = 20_00L,
                retailRate = 30_00L,
                currencyUnit = CurrencyUnit.EUR,
            ),
        )
        easyPostServiceApi.setEasypostShippingRates(shippingRates)

        val shippingRatesResponse = getShippingRates(CurrencyUnit.EUR, fromAddress = euFromAddress)
        with(shippingRatesResponse) {
            val cost = rates.single { it.carrierName == "UPS" }.cost!!
            // €10.00 * 1.5 margin = €15.00
            assertThat(cost).isEqualToEUR(15_00L)
        }
    }

    @Test
    fun `Easy Post rate is not inflated for UPS US originated orders when setting is empty`() {
        settingsMutator.writeSingleValue(
            setting = EASY_POST_RATE_INFLATION,
            value = mapOf(),
        )

        val shippingRates = listOf(
            EasyPostShippingRate(
                carrier = "UPS",
                rate = 10_00L,
                listRate = 20_00L,
                retailRate = 30_00L,
                currencyUnit = CurrencyUnit.USD,
            ),
        )
        easyPostServiceApi.setEasypostShippingRates(shippingRates)

        val shippingRatesResponse = getShippingRates(CurrencyUnit.USD)
        with(shippingRatesResponse) {
            // $10.00 * 1.5 margin = $15.00
            assertThat(rates.single { it.carrierName == "UPS" }.cost).isEqualToUSD(15_00L)
        }
    }

    @Test
    fun `Easy Post rate is not inflated for UPS US originated orders when list rate is less than inflated rate after inflation`() {
        val shippingRates = listOf(
            EasyPostShippingRate(
                carrier = "UPS",
                rate = 10_00L,
                listRate = 10_02L,
                retailRate = 30_00L,
                currencyUnit = CurrencyUnit.USD,
            ),
        )
        easyPostServiceApi.setEasypostShippingRates(shippingRates)

        val shippingRatesResponse = getShippingRates(CurrencyUnit.USD)
        with(shippingRatesResponse) {
            assertThat(rates.single { it.carrierName == "UPS" }.cost)
                // Since the list rate is less than the inflated rate, the list rate is used as the faire rate.
                // $10.02 * 1.5 margin = $15.03
                .isEqualToUSD(15_03L)
        }
    }

    @Test
    fun `Easy Post rate is not inflated for UPS US originated orders when list rate is equal to uninflated rate`() {
        val shippingRates = listOf(
            EasyPostShippingRate(
                carrier = "UPS",
                rate = 10_00L,
                listRate = 10_00L,
                retailRate = 30_00L,
                currencyUnit = CurrencyUnit.USD,
            ),
        )
        easyPostServiceApi.setEasypostShippingRates(shippingRates)

        val shippingRatesResponse = getShippingRates(CurrencyUnit.USD)
        with(shippingRatesResponse) {
            // $10.00 * 1.5 margin = $15.00
            assertThat(rates.single { it.carrierName == "UPS" }.cost).isEqualToUSD(15_00L)
        }
    }

    @Test
    fun `Easy Post rate is not inflated for UPS US originated orders when list rate is less than inflated rate before inflation`() {
        val shippingRates = listOf(
            EasyPostShippingRate(
                carrier = "UPS",
                rate = 10_02L,
                listRate = 10_00L,
                retailRate = 30_00L,
                currencyUnit = CurrencyUnit.USD,
            ),
        )
        easyPostServiceApi.setEasypostShippingRates(shippingRates)

        val shippingRatesResponse = getShippingRates(CurrencyUnit.USD)
        with(shippingRatesResponse) {
            assertThat(rates.single { it.carrierName == "UPS" }.cost)
                // Since the rate will be greater than the list rate after inflation, the faire rate is used as the list rate.
                // $10.02 * 1.5 margin = $15.03
                .isEqualToUSD(15_03L)
        }
    }

    @Test
    fun `Easy Post rate is inflated for UPS US originated orders when there is no margin`() {
        settingsMutator.writeSingleValue(SHIP_WITH_FAIRE_USER_FUNDED_SHIPPING_PRICING_POLICY_MARGIN_BPS, 0L)
        val shippingRates = listOf(
            EasyPostShippingRate(
                carrier = "UPS",
                rate = 10_00L,
                listRate = 20_00L,
                retailRate = 30_00L,
                currencyUnit = CurrencyUnit.USD,
            ),
        )
        easyPostServiceApi.setEasypostShippingRates(shippingRates)

        val expectedUpsShippingCost = moneyOf(10_40L, CurrencyUnit.USD)
        val shippingRatesResponse = getShippingRates(CurrencyUnit.USD)
        with(shippingRatesResponse) {
            assertThat(rates.single { it.carrierName == "UPS" }.cost)
                .isEqualTo(expectedUpsShippingCost)
        }
    }

    @Test
    fun `Easy Post rate is inflated for UPS US originated orders but not other carriers`() {
        val shippingRates = listOf(
            EasyPostShippingRate(
                carrier = "UPS",
                rate = 10_00L,
                listRate = 20_00L,
                retailRate = 30_00L,
                currencyUnit = CurrencyUnit.USD,
            ),
            EasyPostShippingRate(
                carrier = "FedEx",
                rate = 10_00L,
                listRate = 20_00L,
                retailRate = 30_00L,
                currencyUnit = CurrencyUnit.USD,
            ),
        )
        easyPostServiceApi.setEasypostShippingRates(shippingRates)

        val shippingRatesResponse = getShippingRates(CurrencyUnit.USD)
        with(shippingRatesResponse) {
            assertThat(rates.single { it.carrierName == "UPS" }.cost)
                .isEqualTo(shippingRates[0].inflatedExpectedShippingRate("UPS", "US"))
            // $10.00 * 1.5 margin = $15.00
            assertThat(rates.single { it.carrierName == "FedEx" }.cost).isEqualToUSD(15_00L)
        }
    }

    @Test
    fun `Easy Post rate is inflated and adjusted for UPS US originated orders but not other carriers`() {
        val shippingRates = listOf(
            EasyPostShippingRate(
                carrier = "UPS",
                rate = 10_00L,
                listRate = 20_00L,
                retailRate = 30_00L,
                currencyUnit = CurrencyUnit.USD,
            ),
            EasyPostShippingRate(
                carrier = "USPS",
                rate = 12_00L,
                listRate = 15_00L,
                retailRate = 20_00L,
                currencyUnit = CurrencyUnit.USD,
            ),
        )
        easyPostServiceApi.setEasypostShippingRates(shippingRates)

        val expectedUpsShippingCost = moneyOf(11_84L, CurrencyUnit.USD)
        val shippingRatesResponse = getShippingRates(CurrencyUnit.USD)
        // UPS cost is originally calculated to be higher than USPS cost using either the margin or volume pricing policies.
        // We don't take margin on USPS so its cost is $12. This is lower than the UPS cost despite a higher rate.
        // Then the UPS cost is adjusted to be $10.40 + (0.9 * ($12 - $10.40)) = $11.84
        with(shippingRatesResponse) {
            assertThat(rates.single { it.carrierName == "UPS" }.cost)
                .isEqualTo(expectedUpsShippingCost)
            // USPS is never marked up, so cost is the raw rate: $12.00
            assertThat(rates.single { it.carrierName == "USPS" }.cost).isEqualToUSD(12_00L)
        }
    }

    // From-address for US-originated orders (the US brand). Mirrors the monolith scenario.
    private val usFromAddress = ExpandedAddress(
        address = AddressFixtures.USA_ADDRESS_NEW_YORK,
        company = "Test",
        email = null,
        phoneNumber = null,
    )

    // From-address for EU-originated orders (the EU brand); shipping to the US retailer is cross-border.
    private val euFromAddress = ExpandedAddress(
        address = AddressFixtures.FRANCE_ADDRESS_PARIS,
        company = "Test",
        email = null,
        phoneNumber = null,
    )

    // Destination address: the US retailer, as in the monolith scenario.
    private val retailerToAddress = ExpandedAddress(
        address = AddressFixtures.USA_ADDRESS_BOSTON,
        company = "Test",
        email = null,
        phoneNumber = null,
    )

    private val regularParcel = Parcel(
        dimension = Dimension(length = 12.0, width = 12.0, height = 12.0, unit = DistanceUnit.INCHES),
        weight = Weight(weightValue = 50.0, weightUnit = MassUnit.POUNDS),
    )

    private fun getShippingRates(
        currency: CurrencyUnit,
        fromAddress: ExpandedAddress = usFromAddress,
        toAddress: ExpandedAddress = retailerToAddress,
        parcelsCount: Int = 1,
    ): GetShipWithFaireShippingRatesResponse =
        shipWithFaireTestHelper.getShipWithFaireShippingRates(
            brandToken = brandToken,
            parcels = List(parcelsCount) { regularParcel },
            fromAddress = fromAddress,
            toAddress = toAddress,
            currency = currency,
        )

    private fun createShipmentsWithSelectedRate(
        fromAddress: ExpandedAddress = usFromAddress,
        currency: CurrencyUnit = CurrencyUnit.USD,
        parcelsCount: Int = 1,
    ): List<Token<SHIPMENT>> {
        val shippingRatesResponse = getShippingRates(
            currency = currency,
            fromAddress = fromAddress,
            parcelsCount = parcelsCount,
        )
        return purchaseSelectedShippingRate(
            rate = shippingRatesResponse.rates.first(),
            currency = currency,
        )
    }

    private fun purchaseSelectedShippingRate(
        rate: ShippingRate,
        currency: CurrencyUnit = CurrencyUnit.USD,
    ): List<Token<SHIPMENT>> {
        val buyResult = shipWithFaireTestHelper.buyShipWithFaireShippingRate(
            brandToken = brandToken,
            rate = rate,
            originAddressToken = originAddressToken,
            destinationAddressToken = destinationAddressToken,
            brandCurrency = currency,
            retailerCurrency = CurrencyUnit.USD,
            conversionRates = conversionRates(currency),
        )
        return buyResult.shipmentEvents.map { it.token }
    }

    private fun conversionRates(currency: CurrencyUnit): BrandOrderConversionRates {
        val brandToUsdRate = requireNotNull(
            conversionRateRetriever.getCurrencyConversionRate(currency, CurrencyUnit.USD),
        ) {
            "Missing conversion rate from $currency to ${CurrencyUnit.USD}"
        }
        return BrandOrderConversionRates(
            brandToUsd = brandToUsdRate,
            brandToRetailer = brandToUsdRate,
        )
    }

    private fun EasyPostShippingRate.inflatedExpectedShippingRate(carrier: String, fromCountry: String): FaireMoney {
        val easyPostRateInflation = settings.get(EASY_POST_RATE_INFLATION)
        val shipmentRateInflationKey = EasyPostRateInflation(
            carrierService = EasyPostCarrierService(
                carrier = carrier,
            ),
            fromAddress = EasyPostAddress(
                country = fromCountry,
            ),
        )

        // Formula: rate * (1 + inflation)
        val newRate = rate * (1 + easyPostRateInflation.getValue(shipmentRateInflationKey).bpsToRate())
        // Margin is 50% of rate
        val newRateWithMargin = (newRate * 1.5).toLong()
        return moneyOf(newRateWithMargin, currencyUnit)
    }

    private val DbShippingShipment.faireCostInUsd: FaireMoney?
        get() = faireCostCents?.let { moneyOf(it, CurrencyUnit.USD) }

    private val DbShippingShipment.coveredCostShownToBrand: FaireMoney
        get() = moneyOf(coveredCostShownBrandMinor, brandCurrency!!)
}
