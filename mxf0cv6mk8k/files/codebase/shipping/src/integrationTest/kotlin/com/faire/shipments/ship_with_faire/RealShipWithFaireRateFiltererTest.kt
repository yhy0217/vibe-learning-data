package com.faire.shipments.ship_with_faire

import com.faire.address.Country.AUS
import com.faire.address.Country.CHN
import com.faire.address.Country.HKG
import com.faire.address.Country.USA
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toJodaCurrencyUnit
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.time.Clock
import com.faire.proto.currency.CurrencyUnit.CNY
import com.faire.proto.currency.CurrencyUnit.EUR
import com.faire.proto.currency.CurrencyUnit.HKD
import com.faire.proto.currency.CurrencyUnit.INR
import com.faire.proto.currency.CurrencyUnit.USD
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ShipWithFaireAvailabilityServicesOverride.CarrierServiceOverride
import com.faire.proto.data.ShipmentPricingPolicyType.USER_FUNDED_SHIPPING_PRICING_POLICY
import com.faire.proto.data.ShippingApiVendor.SHIPPING_API_VENDOR_UNKNOWN
import com.faire.proto.shipping.CarrierInfo
import com.faire.proto.shipping.CarrierService
import com.faire.settings.SettingsMutator
import com.faire.settings.ShipWithFaireSetting.SHIP_WITH_FAIRE_PRICE_GUARDRAIL_BPS
import com.faire.settings.ShipWithFaireSetting.SHIP_WITH_FAIRE_PRICE_GUARDRAIL_USD_CENTS
import com.faire.settings.configurations.data.ShipWithFaireCarrierInfos.DHL
import com.faire.settings.configurations.data.ShipWithFaireCarrierInfos.DPDUK
import com.faire.settings.configurations.data.ShipWithFaireCarrierInfos.FEDEX
import com.faire.settings.configurations.data.ShipWithFaireCarrierInfos.HERMES
import com.faire.settings.configurations.data.ShipWithFaireCarrierInfos.UPS
import com.faire.settings.configurations.data.ShipWithFaireCarrierInfos.USPS
import com.faire.shipments.shipping_rates.data.CarrierServiceFilterData
import com.faire.shipments.shipping_rates.data.ShippingRateResultData.ShippingRateData
import com.faire.shipping.TestShippingAppModule
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.inject.ReusableTestModule
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

// `serviceId` from ShipWithFaireCarrierInfos
private const val FEDEX_GROUND = "FEDEX_GROUND"
private const val FEDEX_EXPRESS_SAVER = "FEDEX_EXPRESS_SAVER"
private const val FEDEX_2_DAY = "FEDEX_2_DAY"
private const val UPS_GROUND = "Ground"
private const val UPS_SAVER = "UPSSaver"
private const val UPS_3_DAY_SELECT = "3DaySelect"
private const val UPS_NEXT_DAY_AIR = "NextDayAir"
private const val UPS_2ND_DAY_AIR = "2ndDayAir"
private const val USPS_PRIORITY = "Priority"
private const val USPS_GROUND_ADVANTAGE = "GroundAdvantage"
private const val DHL_EXPRESS_WORLDWIDE = "ExpressWorldwide"
private const val DHL_EUROPACK = "EuroPack"
private const val DHL_EUROPACK_NON_DOC = "EuropackNonDoc"

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class RealShipWithFaireRateFiltererTest {

    @MiskTestModule
    private val module = TestShipWithFaireRateFiltererModule()

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var shipWithFaireRateFilterer: ShipWithFaireRateFilterer

    @Inject
    private lateinit var shipWithFaireAvailabilityServicesOverrideService: FakeShipWithFaireAvailabilityServicesOverrideService

    private val brandToken = "b_test_brand_token".toToken<BRAND>()
    private lateinit var currencyConversionDateTime: DateTime
    private lateinit var availableCarriers: List<CarrierInfo>
    private lateinit var guardrailTestRates: List<ShippingRateData>

    @BeforeEach
    fun setup() {
        currencyConversionDateTime = clock.currentDateTime()
        availableCarriers = listOf(DHL, USPS, FEDEX, UPS, HERMES, DPDUK)
        guardrailTestRates = listOf(
            createShippingRate(
                carrierName = UPS.carrierName,
                serviceName = UPS_GROUND,
                cost = moneyOf(100_00L, USD),
            ),
            createShippingRate(
                carrierName = UPS.carrierName,
                serviceName = UPS_SAVER,
                cost = moneyOf(150_00L, USD),
            ),
            createShippingRate(
                carrierName = FEDEX.carrierName,
                serviceName = FEDEX_GROUND,
                cost = moneyOf(105_00L, USD),
            ),
            createShippingRate(
                carrierName = FEDEX.carrierName,
                serviceName = FEDEX_EXPRESS_SAVER,
                cost = moneyOf(110_00L, USD),
            ),
            createShippingRate(
                carrierName = USPS.carrierName,
                serviceName = USPS_PRIORITY,
                cost = moneyOf(150_00L, USD),
            ),
        )
    }

    @Test
    fun `do not filter out rates due to cost difference when guardrails are null`() {
        // Given
        settingsMutator.writeSingleValue(SHIP_WITH_FAIRE_PRICE_GUARDRAIL_USD_CENTS, null)
        settingsMutator.writeSingleValue(SHIP_WITH_FAIRE_PRICE_GUARDRAIL_BPS, null)

        // When
        val filteredRates = shipWithFaireRateFilterer.filter(
            brandToken = brandToken,
            rates = guardrailTestRates,
            availableCarriers = availableCarriers,
            carrierMessages = listOf(),
            currencyConversionDateTime = currencyConversionDateTime,
            shipmentPricingPolicyType = USER_FUNDED_SHIPPING_PRICING_POLICY,
            carrierServiceFilterData = createDefaultCarrierServiceFilterData(),
        )

        // Then
        assertThat(filteredRates).hasSize(guardrailTestRates.size)
    }

    @Test
    fun `filter out rates exceeding the absolute price guardrail but leaves out at least one service per carrier`() {
        // Given
        settingsMutator.writeSingleValue(SHIP_WITH_FAIRE_PRICE_GUARDRAIL_USD_CENTS, 40_00L)
        settingsMutator.writeSingleValue(SHIP_WITH_FAIRE_PRICE_GUARDRAIL_BPS, null)

        // When
        val filteredRates = shipWithFaireRateFilterer.filter(
            brandToken = brandToken,
            rates = guardrailTestRates,
            availableCarriers = availableCarriers,
            carrierMessages = listOf(),
            currencyConversionDateTime = currencyConversionDateTime,
            shipmentPricingPolicyType = USER_FUNDED_SHIPPING_PRICING_POLICY,
            carrierServiceFilterData = createDefaultCarrierServiceFilterData(),
        )
        val serviceNames = filteredRates.map { it.serviceName }

        // Then
        assertThat(filteredRates).hasSize(4)
        assertThat(serviceNames).contains(UPS_GROUND) // cheapest
        assertThat(serviceNames).doesNotContain(UPS_SAVER) // over the guardrail threshold
        assertThat(serviceNames).contains(FEDEX_GROUND) // under the guardrail threshold
        assertThat(serviceNames).contains(FEDEX_EXPRESS_SAVER) // under the guardrail threshold
        assertThat(serviceNames).contains(USPS_PRIORITY) // over the guardrail threshold (at least one service per carrier)
    }

    @Test
    fun `filter out rates exceeding the relative price guardrail but leaves out at least 1 service per carrier`() {
        // Given
        settingsMutator.writeSingleValue(SHIP_WITH_FAIRE_PRICE_GUARDRAIL_USD_CENTS, null)
        settingsMutator.writeSingleValue(SHIP_WITH_FAIRE_PRICE_GUARDRAIL_BPS, 25_00L)

        // When
        val filteredRates = shipWithFaireRateFilterer.filter(
            brandToken = brandToken,
            rates = guardrailTestRates,
            availableCarriers = availableCarriers,
            carrierMessages = listOf(),
            currencyConversionDateTime = currencyConversionDateTime,
            shipmentPricingPolicyType = USER_FUNDED_SHIPPING_PRICING_POLICY,
            carrierServiceFilterData = createDefaultCarrierServiceFilterData(),
        )
        val serviceNames = filteredRates.map { it.serviceName }

        // Then
        assertThat(filteredRates).hasSize(4)
        assertThat(serviceNames).contains(UPS_GROUND) // cheapest
        assertThat(serviceNames).doesNotContain(UPS_SAVER) // over the guardrail threshold
        assertThat(serviceNames).contains(FEDEX_GROUND) // under the guardrail threshold
        assertThat(serviceNames).contains(FEDEX_EXPRESS_SAVER) // under the guardrail threshold
        assertThat(serviceNames).contains(USPS_PRIORITY) // over the guardrail threshold (at least one service per carrier)
    }

    @Test
    fun `price guardrails work with different currencies`() {
        // Given
        settingsMutator.writeSingleValue(SHIP_WITH_FAIRE_PRICE_GUARDRAIL_USD_CENTS, 40_00L)
        settingsMutator.writeSingleValue(SHIP_WITH_FAIRE_PRICE_GUARDRAIL_BPS, 25_00L)

        val rates = listOf(
            createShippingRate(
                carrierName = UPS.carrierName,
                serviceName = UPS_GROUND,
                cost = moneyOf(100_00L, EUR),
            ),
            createShippingRate(
                carrierName = FEDEX.carrierName,
                serviceName = FEDEX_GROUND,
                cost = moneyOf(150_00L, EUR),
            ),
        )

        // Then
        assertThatCode {
            shipWithFaireRateFilterer.filter(
                brandToken = brandToken,
                rates = rates,
                availableCarriers = availableCarriers,
                carrierMessages = listOf(),
                currencyConversionDateTime = currencyConversionDateTime,
                shipmentPricingPolicyType = USER_FUNDED_SHIPPING_PRICING_POLICY,
                carrierServiceFilterData = createDefaultCarrierServiceFilterData(),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `price guardrails work on an empty list`() {
        // Given
        settingsMutator.writeSingleValue(SHIP_WITH_FAIRE_PRICE_GUARDRAIL_USD_CENTS, 40_00L)
        settingsMutator.writeSingleValue(SHIP_WITH_FAIRE_PRICE_GUARDRAIL_BPS, 25_00L)
        val rates = listOf<ShippingRateData>()

        // Then
        assertThatCode {
            shipWithFaireRateFilterer.filter(
                brandToken = brandToken,
                rates = rates,
                availableCarriers = availableCarriers,
                carrierMessages = listOf(),
                currencyConversionDateTime = currencyConversionDateTime,
                shipmentPricingPolicyType = USER_FUNDED_SHIPPING_PRICING_POLICY,
                carrierServiceFilterData = createDefaultCarrierServiceFilterData(),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `have multiple rates per carrier`() {
        // Given
        val rates = listOf(
            createShippingRate(
                carrierName = FEDEX.carrierName,
                serviceName = FEDEX_GROUND,
            ),
            createShippingRate(
                carrierName = FEDEX.carrierName,
                serviceName = FEDEX_EXPRESS_SAVER,
            ),
            createShippingRate(
                carrierName = UPS.carrierName,
                serviceName = UPS_GROUND,
            ),
            createShippingRate(
                carrierName = UPS.carrierName,
                serviceName = UPS_SAVER,
            ),
        )

        // When
        val filteredRates = shipWithFaireRateFilterer.filter(
            brandToken = brandToken,
            rates = rates,
            availableCarriers = availableCarriers,
            carrierMessages = listOf(),
            currencyConversionDateTime = currencyConversionDateTime,
            shipmentPricingPolicyType = USER_FUNDED_SHIPPING_PRICING_POLICY,
            carrierServiceFilterData = createDefaultCarrierServiceFilterData(),
        )

        // Then
        assertThat(filteredRates).hasSize(rates.size)
    }

    @Test
    fun `filterSupportedCurrencies should filter out rates with unsupported currencies`() {
        // Given
        val rates = listOf(
            createShippingRate(
                carrierName = FEDEX.carrierName,
                serviceName = FEDEX_GROUND,
                cost = moneyOf(10, CNY),
            ),
            createShippingRate(
                carrierName = FEDEX.carrierName,
                serviceName = FEDEX_EXPRESS_SAVER,
                cost = moneyOf(10, INR),
            ),
            createShippingRate(
                carrierName = UPS.carrierName,
                serviceName = UPS_GROUND,
                cost = moneyOf(10, HKD),
            ),
            createShippingRate(
                carrierName = UPS.carrierName,
                serviceName = UPS_SAVER,
                cost = moneyOf(10, USD), // only supported currency of the list
            ),
        )

        // When
        val filteredRates = shipWithFaireRateFilterer.filterSupportedCurrencies(
            rates = rates,
        )

        // Then
        assertThat(filteredRates).hasSize(1)
        assertThat(filteredRates.first().faireNonAdjustedCost.currency).isEqualTo(USD.toJodaCurrencyUnit().code)
    }

    @Test
    fun `should filter out FedEx FICP service when shipping from ANZ to USA`() {
        // Given
        val fedexCarrierWithFicp = CarrierInfo(
            carrierName = "FedEx",
            availableServices = listOf(
                CarrierService(
                    carrierName = "FedEx",
                    serviceId = "FEDEX_INTERNATIONAL_CONNECT_PLUS",
                    buyable = true,
                ),
            ),
        )
        val rates = listOf(
            createShippingRate(
                carrierName = "FedEx",
                serviceName = "FEDEX_INTERNATIONAL_CONNECT_PLUS",
            ),
        )
        val carrierServiceFilterData = CarrierServiceFilterData(
            shipsFromCountry = AUS,
            shipsToCountry = USA,
            productOriginCountries = setOf(CHN, HKG),
        )

        // When
        val filteredRates = shipWithFaireRateFilterer.filter(
            brandToken = brandToken,
            rates = rates,
            availableCarriers = listOf(fedexCarrierWithFicp),
            carrierMessages = listOf(),
            currencyConversionDateTime = currencyConversionDateTime,
            shipmentPricingPolicyType = USER_FUNDED_SHIPPING_PRICING_POLICY,
            carrierServiceFilterData = carrierServiceFilterData,
        )

        // Then
        assertThat(filteredRates).isEmpty()
    }

    @Test
    fun `should allow FedEx FICP service when not shipping from ANZ to USA`() {
        // Given
        val fedexCarrierWithFicp = CarrierInfo(
            carrierName = "FedEx",
            availableServices = listOf(
                CarrierService(
                    carrierName = "FedEx",
                    serviceId = "FEDEX_INTERNATIONAL_CONNECT_PLUS",
                    buyable = true,
                ),
            ),
        )
        val rates = listOf(
            createShippingRate(
                carrierName = "FedEx",
                serviceName = "FEDEX_INTERNATIONAL_CONNECT_PLUS",
            ),
        )
        val carrierServiceFilterData = CarrierServiceFilterData(
            shipsFromCountry = USA,
            shipsToCountry = USA,
            productOriginCountries = setOf(CHN, HKG),
        )

        // When
        val filteredRates = shipWithFaireRateFilterer.filter(
            brandToken = brandToken,
            rates = rates,
            availableCarriers = listOf(fedexCarrierWithFicp),
            carrierMessages = listOf(),
            currencyConversionDateTime = currencyConversionDateTime,
            shipmentPricingPolicyType = USER_FUNDED_SHIPPING_PRICING_POLICY,
            carrierServiceFilterData = carrierServiceFilterData,
        )

        // Then
        assertThat(filteredRates).hasSize(1)
        assertThat(filteredRates.first().serviceName).isEqualTo("FEDEX_INTERNATIONAL_CONNECT_PLUS")
    }

    @Test
    fun `food and beverage filtering for domestic orders - UPS should be allowed`() {
        // Given
        val domesticRates = listOf(
            createShippingRate(
                carrierName = FEDEX.carrierName,
                serviceName = FEDEX_GROUND,
                cost = moneyOf(100_00L, USD),
            ),
            createShippingRate(
                carrierName = UPS.carrierName,
                serviceName = UPS_GROUND,
                cost = moneyOf(105_00L, USD),
            ),
            createShippingRate(
                carrierName = USPS.carrierName,
                serviceName = USPS_PRIORITY,
                cost = moneyOf(110_00L, USD),
            ),
        )

        // Test with food & beverage products (domestic USA -> USA)
        val foodAndBeverageCarrierServiceFilterData = CarrierServiceFilterData(
            shipsFromCountry = USA,
            shipsToCountry = USA,
            productOriginCountries = setOf(USA),
            brandOrderContainsFoodAndBeverageProducts = true,
        )

        // When
        val filteredRatesWithFood = shipWithFaireRateFilterer.filter(
            brandToken = brandToken,
            rates = domesticRates,
            availableCarriers = availableCarriers,
            carrierMessages = listOf(),
            currencyConversionDateTime = currencyConversionDateTime,
            shipmentPricingPolicyType = USER_FUNDED_SHIPPING_PRICING_POLICY,
            carrierServiceFilterData = foodAndBeverageCarrierServiceFilterData,
        )

        // Test without food & beverage products (domestic)
        val regularCarrierServiceFilterData = CarrierServiceFilterData(
            shipsFromCountry = USA,
            shipsToCountry = USA,
            productOriginCountries = setOf(USA),
        )

        val filteredRatesWithoutFood = shipWithFaireRateFilterer.filter(
            brandToken = brandToken,
            rates = domesticRates,
            availableCarriers = availableCarriers,
            carrierMessages = listOf(),
            currencyConversionDateTime = currencyConversionDateTime,
            shipmentPricingPolicyType = USER_FUNDED_SHIPPING_PRICING_POLICY,
            carrierServiceFilterData = regularCarrierServiceFilterData,
        )

        // Then
        // For domestic USA->USA orders, UPS should be allowed for both F&B and regular products
        assertThat(filteredRatesWithFood).hasSameSizeAs(filteredRatesWithoutFood)
        assertThat(filteredRatesWithFood.map { it.serviceName }).contains(UPS_GROUND)
        assertThat(filteredRatesWithFood.map { it.serviceName }).contains(FEDEX_GROUND, USPS_PRIORITY)
        assertThat(filteredRatesWithoutFood.map { it.serviceName }).contains(UPS_GROUND, FEDEX_GROUND, USPS_PRIORITY)
    }

    @Test
    fun `food and beverage filtering for international orders - UPS should be filtered out when shipping from non-USA to USA`() {
        // Given
        val internationalRates = listOf(
            createShippingRate(
                carrierName = FEDEX.carrierName,
                serviceName = "INTERNATIONAL_PRIORITY",
                cost = moneyOf(200_00L, USD),
            ),
            createShippingRate(
                carrierName = DHL.carrierName,
                serviceName = "ExpressWorldwide",
                cost = moneyOf(250_00L, USD),
            ),
            createShippingRate(
                carrierName = UPS.carrierName,
                serviceName = "UPSStandard",
                cost = moneyOf(225_00L, USD),
            ),
        )

        // Test with food & beverage products (international AUS -> USA, the restricted case)
        val foodAndBeverageInternationalFilterData = CarrierServiceFilterData(
            shipsFromCountry = AUS,
            shipsToCountry = USA,
            productOriginCountries = setOf(AUS),
            brandOrderContainsFoodAndBeverageProducts = true,
        )

        // When
        val filteredInternationalRatesWithFood = shipWithFaireRateFilterer.filter(
            brandToken = brandToken,
            rates = internationalRates,
            availableCarriers = availableCarriers,
            carrierMessages = listOf(),
            currencyConversionDateTime = currencyConversionDateTime,
            shipmentPricingPolicyType = USER_FUNDED_SHIPPING_PRICING_POLICY,
            carrierServiceFilterData = foodAndBeverageInternationalFilterData,
        )

        // Test without food & beverage products (international AUS -> USA)
        val regularInternationalFilterData = CarrierServiceFilterData(
            shipsFromCountry = AUS,
            shipsToCountry = USA,
            productOriginCountries = setOf(AUS),
        )

        val filteredInternationalRatesWithoutFood = shipWithFaireRateFilterer.filter(
            brandToken = brandToken,
            rates = internationalRates,
            availableCarriers = availableCarriers,
            carrierMessages = listOf(),
            currencyConversionDateTime = currencyConversionDateTime,
            shipmentPricingPolicyType = USER_FUNDED_SHIPPING_PRICING_POLICY,
            carrierServiceFilterData = regularInternationalFilterData,
        )

        // Then
        // For F&B products shipping from non-USA to USA (AUS -> USA), UPS should be filtered out
        assertThat(filteredInternationalRatesWithFood.map { it.serviceName })
            .contains("INTERNATIONAL_PRIORITY", "ExpressWorldwide")
            .doesNotContain("UPSStandard")

        // For regular products, all carriers should be available
        assertThat(filteredInternationalRatesWithoutFood.map { it.serviceName })
            .contains("INTERNATIONAL_PRIORITY", "ExpressWorldwide", "UPSStandard")

        // F&B should have fewer rates than regular products
        assertThat(filteredInternationalRatesWithFood).hasSizeLessThan(filteredInternationalRatesWithoutFood.size)
    }

    @Test
    fun `food and beverage filtering for international orders - UPS should be allowed when shipping from USA to non-USA`() {
        // Given
        val internationalRates = listOf(
            createShippingRate(
                carrierName = FEDEX.carrierName,
                serviceName = "INTERNATIONAL_PRIORITY",
                cost = moneyOf(200_00L, USD),
            ),
            createShippingRate(
                carrierName = UPS.carrierName,
                serviceName = "UPSStandard",
                cost = moneyOf(225_00L, USD),
            ),
        )

        // Test with food & beverage products (USA -> AUS, should be allowed)
        val foodAndBeverageInternationalFilterData = CarrierServiceFilterData(
            shipsFromCountry = USA,
            shipsToCountry = AUS,
            productOriginCountries = setOf(USA),
            brandOrderContainsFoodAndBeverageProducts = true,
        )

        // When
        val filteredInternationalRatesWithFood = shipWithFaireRateFilterer.filter(
            brandToken = brandToken,
            rates = internationalRates,
            availableCarriers = availableCarriers,
            carrierMessages = listOf(),
            currencyConversionDateTime = currencyConversionDateTime,
            shipmentPricingPolicyType = USER_FUNDED_SHIPPING_PRICING_POLICY,
            carrierServiceFilterData = foodAndBeverageInternationalFilterData,
        )

        // Then
        // For F&B products shipping from USA to non-USA (USA -> AUS), UPS should be allowed
        assertThat(filteredInternationalRatesWithFood.map { it.serviceName })
            .contains("INTERNATIONAL_PRIORITY", "UPSStandard")
    }

    @Test
    fun `should allow UPSDAPPLATFORM rates when CarrierInfo uses UPSDAPPLATFORM carrier name`() {
        val upsDapCarrierInfo = CarrierInfo(
            carrierName = "UPSDAPPLATFORM",
            availableServices = listOf(
                CarrierService(
                    carrierName = "UPSDAPPLATFORM",
                    serviceId = UPS_GROUND,
                    buyable = true,
                ),
                CarrierService(
                    carrierName = "UPSDAPPLATFORM",
                    serviceId = UPS_SAVER,
                    buyable = true,
                ),
            ),
        )
        val rates = listOf(
            createShippingRate(
                carrierName = "UPSDAPPLATFORM",
                serviceName = UPS_GROUND,
                cost = moneyOf(24_31L, USD),
            ),
            createShippingRate(
                carrierName = "UPSDAPPLATFORM",
                serviceName = UPS_SAVER,
                cost = moneyOf(53_42L, USD),
            ),
        )

        val filteredRates = shipWithFaireRateFilterer.filter(
            brandToken = brandToken,
            rates = rates,
            availableCarriers = listOf(upsDapCarrierInfo),
            carrierMessages = listOf(),
            currencyConversionDateTime = currencyConversionDateTime,
            shipmentPricingPolicyType = USER_FUNDED_SHIPPING_PRICING_POLICY,
            carrierServiceFilterData = createDefaultCarrierServiceFilterData(),
        )

        assertThat(filteredRates).hasSize(2)
        assertThat(filteredRates.map { it.serviceName })
            .containsExactlyInAnyOrder(UPS_GROUND, UPS_SAVER)
    }

    @Test
    fun `should filter out UPSDAPPLATFORM rates when CarrierInfo uses UPS carrier name`() {
        val rates = listOf(
            createShippingRate(
                carrierName = "UPSDAPPLATFORM",
                serviceName = UPS_GROUND,
                cost = moneyOf(24_31L, USD),
            ),
        )

        val filteredRates = shipWithFaireRateFilterer.filter(
            brandToken = brandToken,
            rates = rates,
            availableCarriers = availableCarriers,
            carrierMessages = listOf(),
            currencyConversionDateTime = currencyConversionDateTime,
            shipmentPricingPolicyType = USER_FUNDED_SHIPPING_PRICING_POLICY,
            carrierServiceFilterData = createDefaultCarrierServiceFilterData(),
        )

        assertThat(filteredRates).isEmpty()
    }

    @Test
    fun `should filter out non-buyable rates`() {
        // Given
        val rates = listOf(
            createShippingRate(
                carrierName = UPS.carrierName,
                serviceName = UPS_GROUND,
                cost = moneyOf(105_00L, USD),
            ),
            createShippingRate(
                carrierName = UPS.carrierName,
                serviceName = UPS_3_DAY_SELECT,
                cost = moneyOf(150_00L, USD),
            ),
            createShippingRate(
                carrierName = UPS.carrierName,
                serviceName = UPS_NEXT_DAY_AIR,
                cost = moneyOf(150_00L, USD),
            ),
        )

        val filterData = CarrierServiceFilterData(
            shipsFromCountry = USA,
            shipsToCountry = USA,
            productOriginCountries = setOf(USA),
        )

        // When
        val filteredRates = shipWithFaireRateFilterer.filter(
            brandToken = brandToken,
            rates = rates,
            availableCarriers = availableCarriers,
            carrierMessages = listOf(),
            currencyConversionDateTime = currencyConversionDateTime,
            shipmentPricingPolicyType = USER_FUNDED_SHIPPING_PRICING_POLICY,
            carrierServiceFilterData = filterData,
        )

        // Then
        assertThat(filteredRates.map { it.serviceName })
            .containsExactlyInAnyOrder(UPS_GROUND)
    }

    @Test
    fun `should filter out DHL EuroPack rates since they are not buyable`() {
        // Given
        val rates = listOf(
            createShippingRate(
                carrierName = DHL.carrierName,
                serviceName = DHL_EXPRESS_WORLDWIDE,
                cost = moneyOf(105_00L, USD),
            ),
            createShippingRate(
                carrierName = DHL.carrierName,
                serviceName = DHL_EUROPACK,
                cost = moneyOf(150_00L, USD),
            ),
            createShippingRate(
                carrierName = DHL.carrierName,
                serviceName = DHL_EUROPACK_NON_DOC,
                cost = moneyOf(150_00L, USD),
            ),
        )

        // When
        val filteredRates = shipWithFaireRateFilterer.filter(
            brandToken = brandToken,
            rates = rates,
            availableCarriers = availableCarriers,
            carrierMessages = listOf(),
            currencyConversionDateTime = currencyConversionDateTime,
            shipmentPricingPolicyType = USER_FUNDED_SHIPPING_PRICING_POLICY,
            carrierServiceFilterData = createDefaultCarrierServiceFilterData(),
        )

        // Then
        assertThat(filteredRates.map { it.serviceName })
            .containsExactlyInAnyOrder(DHL_EXPRESS_WORLDWIDE)
    }

    @Test
    fun `DHL Express rates are retained with other available carriers`() {
        val rates = listOf(
            createShippingRate(
                carrierName = DHL.carrierName,
                serviceName = DHL_EXPRESS_WORLDWIDE,
                cost = moneyOf(7_00L, EUR),
            ),
            createShippingRate(
                carrierName = UPS.carrierName,
                serviceName = UPS_GROUND,
                cost = moneyOf(8_00L, EUR),
            ),
        )

        val filteredRates = shipWithFaireRateFilterer.filter(
            brandToken = brandToken,
            rates = rates,
            availableCarriers = listOf(DHL, UPS),
            carrierMessages = listOf(),
            currencyConversionDateTime = currencyConversionDateTime,
            shipmentPricingPolicyType = USER_FUNDED_SHIPPING_PRICING_POLICY,
            carrierServiceFilterData = createDefaultCarrierServiceFilterData(),
        )

        assertThat(filteredRates.map { it.carrierName })
            .containsExactlyInAnyOrder(DHL.carrierName, UPS.carrierName)
    }

    @Test
    fun `DHL Express rates are retained when no other carriers have rates`() {
        val rates = listOf(
            createShippingRate(
                carrierName = DHL.carrierName,
                serviceName = DHL_EXPRESS_WORLDWIDE,
                cost = moneyOf(7_00L, EUR),
            ),
        )

        val filteredRates = shipWithFaireRateFilterer.filter(
            brandToken = brandToken,
            rates = rates,
            availableCarriers = listOf(DHL),
            carrierMessages = listOf(),
            currencyConversionDateTime = currencyConversionDateTime,
            shipmentPricingPolicyType = USER_FUNDED_SHIPPING_PRICING_POLICY,
            carrierServiceFilterData = createDefaultCarrierServiceFilterData(),
        )

        with(filteredRates.single()) {
            assertThat(carrierName).isEqualTo(DHL.carrierName)
            assertThat(serviceName).isEqualTo(DHL_EXPRESS_WORLDWIDE)
        }
    }

    @Test
    fun `FedEx 2 Day with EasyPost casing should skip price guardrail when override is enabled`() {
        // Given: a BPS guardrail tight enough to filter FedEx 2 Day
        settingsMutator.writeSingleValue(SHIP_WITH_FAIRE_PRICE_GUARDRAIL_USD_CENTS, null)
        settingsMutator.writeSingleValue(SHIP_WITH_FAIRE_PRICE_GUARDRAIL_BPS, 100_00L) // 100% = 2x cheapest

        // Enable the FEDEX_2ND_DAY override for this brand
        shipWithFaireAvailabilityServicesOverrideService.createAllowedCarrierServiceOverride(
            brandToken = brandToken,
            carrierServiceOverride = CarrierServiceOverride.FEDEX_2ND_DAY,
        )

        // EasyPost returns carrier name "FedEx" (mixed case), not "FEDEX"
        val easyPostFedExCarrierName = "FedEx"

        val rates = listOf(
            createShippingRate(
                carrierName = easyPostFedExCarrierName,
                serviceName = FEDEX_GROUND,
                cost = moneyOf(10_00L, USD),
            ),
            createShippingRate(
                carrierName = easyPostFedExCarrierName,
                serviceName = FEDEX_2_DAY,
                cost = moneyOf(35_00L, USD), // exceeds 2x cheapest ($20), but override should bypass
            ),
        )

        val fedexCarrierInfo = CarrierInfo(
            carrierName = easyPostFedExCarrierName,
            availableServices = listOf(
                CarrierService(
                    carrierName = easyPostFedExCarrierName,
                    serviceId = FEDEX_GROUND,
                    buyable = true,
                ),
                CarrierService(
                    carrierName = easyPostFedExCarrierName,
                    serviceId = FEDEX_2_DAY,
                    buyable = true,
                ),
            ),
        )

        // When
        val filteredRates = shipWithFaireRateFilterer.filter(
            brandToken = brandToken,
            rates = rates,
            availableCarriers = listOf(fedexCarrierInfo),
            carrierMessages = listOf(),
            currencyConversionDateTime = currencyConversionDateTime,
            shipmentPricingPolicyType = USER_FUNDED_SHIPPING_PRICING_POLICY,
            carrierServiceFilterData = createDefaultCarrierServiceFilterData(),
        )

        // Then: FEDEX_2_DAY should survive despite exceeding the guardrail
        val serviceNames = filteredRates.map { it.serviceName }
        assertThat(serviceNames).containsExactlyInAnyOrder(FEDEX_GROUND, FEDEX_2_DAY)
    }

    @Test
    fun `UPS 2ndDayAir survives when brand has UPS_2ND_DAY override`() {
        val overrideBrandToken = Token.generate<BRAND>()

        settingsMutator.writeSingleValue(SHIP_WITH_FAIRE_PRICE_GUARDRAIL_USD_CENTS, 5_00L)
        settingsMutator.writeSingleValue(SHIP_WITH_FAIRE_PRICE_GUARDRAIL_BPS, 10_00L)

        shipWithFaireAvailabilityServicesOverrideService.updateAllowedCarrierServiceOverride(
            brandToken = overrideBrandToken,
            carrierServiceOverrides = listOf(CarrierServiceOverride.UPS_2ND_DAY),
        )

        val rates = listOf(
            createShippingRate(
                carrierName = UPS.carrierName,
                serviceName = UPS_GROUND,
                cost = moneyOf(10_00L, USD),
            ),
            createShippingRate(
                carrierName = UPS.carrierName,
                serviceName = UPS_2ND_DAY_AIR,
                cost = moneyOf(40_00L, USD),
            ),
        )

        val filteredRates = shipWithFaireRateFilterer.filter(
            brandToken = overrideBrandToken,
            rates = rates,
            availableCarriers = listOf(UPS),
            carrierMessages = listOf(),
            currencyConversionDateTime = currencyConversionDateTime,
            shipmentPricingPolicyType = USER_FUNDED_SHIPPING_PRICING_POLICY,
            carrierServiceFilterData = createDefaultCarrierServiceFilterData(),
        )

        assertThat(filteredRates.map { it.serviceName })
            .containsExactlyInAnyOrder(UPS_GROUND, UPS_2ND_DAY_AIR)
    }

    @Test
    fun `UPS 2ndDayAir is filtered out when brand has no UPS_2ND_DAY override`() {
        val noOverrideBrandToken = Token.generate<BRAND>()

        settingsMutator.writeSingleValue(SHIP_WITH_FAIRE_PRICE_GUARDRAIL_USD_CENTS, 5_00L)
        settingsMutator.writeSingleValue(SHIP_WITH_FAIRE_PRICE_GUARDRAIL_BPS, 10_00L)

        val rates = listOf(
            createShippingRate(
                carrierName = UPS.carrierName,
                serviceName = UPS_GROUND,
                cost = moneyOf(10_00L, USD),
            ),
            createShippingRate(
                carrierName = UPS.carrierName,
                serviceName = UPS_2ND_DAY_AIR,
                cost = moneyOf(40_00L, USD),
            ),
        )

        val filteredRates = shipWithFaireRateFilterer.filter(
            brandToken = noOverrideBrandToken,
            rates = rates,
            availableCarriers = listOf(UPS),
            carrierMessages = listOf(),
            currencyConversionDateTime = currencyConversionDateTime,
            shipmentPricingPolicyType = USER_FUNDED_SHIPPING_PRICING_POLICY,
            carrierServiceFilterData = createDefaultCarrierServiceFilterData(),
        )

        val serviceNames = filteredRates.map { it.serviceName }
        assertThat(serviceNames).contains(UPS_GROUND)
        assertThat(serviceNames).doesNotContain(UPS_2ND_DAY_AIR)
    }

    @Test
    fun `FEDEX_2_DAY survives when brand has FEDEX_2ND_DAY override`() {
        val overrideBrandToken = Token.generate<BRAND>()

        settingsMutator.writeSingleValue(SHIP_WITH_FAIRE_PRICE_GUARDRAIL_USD_CENTS, 5_00L)
        settingsMutator.writeSingleValue(SHIP_WITH_FAIRE_PRICE_GUARDRAIL_BPS, 10_00L)

        shipWithFaireAvailabilityServicesOverrideService.updateAllowedCarrierServiceOverride(
            brandToken = overrideBrandToken,
            carrierServiceOverrides = listOf(CarrierServiceOverride.FEDEX_2ND_DAY),
        )

        val rates = listOf(
            createShippingRate(
                carrierName = FEDEX.carrierName,
                serviceName = FEDEX_GROUND,
                cost = moneyOf(10_00L, USD),
            ),
            createShippingRate(
                carrierName = FEDEX.carrierName,
                serviceName = FEDEX_2_DAY,
                cost = moneyOf(40_00L, USD),
            ),
        )

        val filteredRates = shipWithFaireRateFilterer.filter(
            brandToken = overrideBrandToken,
            rates = rates,
            availableCarriers = listOf(FEDEX),
            carrierMessages = listOf(),
            currencyConversionDateTime = currencyConversionDateTime,
            shipmentPricingPolicyType = USER_FUNDED_SHIPPING_PRICING_POLICY,
            carrierServiceFilterData = createDefaultCarrierServiceFilterData(),
        )

        assertThat(filteredRates.map { it.serviceName })
            .containsExactlyInAnyOrder(FEDEX_GROUND, FEDEX_2_DAY)
    }

    @Test
    fun `when USPS prices go past guardrail but expedited shipping is enabled, USPS Priority is still available`() {
        // Given: USPS Priority override data exists
        val overrideBrandToken = Token.generate<BRAND>()

        // Add USPS Priority to override data (simulating DynamoDB entry)
        shipWithFaireAvailabilityServicesOverrideService.updateAllowedCarrierServiceOverride(
            brandToken = overrideBrandToken,
            carrierServiceOverrides = listOf(CarrierServiceOverride.USPS_PRIORITY),
        )

        // Set tight guardrails to exclude USPS Priority normally
        settingsMutator.writeSingleValue(SHIP_WITH_FAIRE_PRICE_GUARDRAIL_USD_CENTS, 2_00L) // $2 absolute
        settingsMutator.writeSingleValue(SHIP_WITH_FAIRE_PRICE_GUARDRAIL_BPS, 10_00L) // 10% relative

        // When: Filter rates
        val serviceNames = filterOverrideTestRates(overrideBrandToken).map { it.serviceName }

        // Then: USPS Priority bypasses price guardrails because it's in override data
        assertThat(serviceNames).contains(USPS_PRIORITY)
        assertThat(serviceNames).contains(USPS_GROUND_ADVANTAGE) // Cheapest rate always included
        // UPS and FedEx expedited services should be filtered out due to guardrails and no override data
        assertThat(serviceNames).doesNotContain(UPS_2ND_DAY_AIR, FEDEX_2_DAY)
    }

    @Test
    fun `when UPS and FedEx options are available but brand has no override values, expedited services are filtered out`() {
        // Given: No override data for this brand (a fresh brand token has none)
        settingsMutator.writeSingleValue(SHIP_WITH_FAIRE_PRICE_GUARDRAIL_USD_CENTS, 10_00L) // $10 absolute
        settingsMutator.writeSingleValue(SHIP_WITH_FAIRE_PRICE_GUARDRAIL_BPS, 100_00L) // 100% relative

        // When: Filter rates
        val serviceNames = filterOverrideTestRates(Token.generate<BRAND>()).map { it.serviceName }

        // Then: Expedited UPS and FedEx services are not available due to lack of override data
        assertThat(serviceNames).contains(USPS_GROUND_ADVANTAGE, USPS_PRIORITY, UPS_GROUND, FEDEX_GROUND)
        assertThat(serviceNames).doesNotContain(UPS_2ND_DAY_AIR, FEDEX_2_DAY)
    }

    @Test
    fun `when brand has UPS and FedEx override data, expedited services are available despite price guardrails`() {
        // Given: Brand has UPS/FedEx override data
        val overrideBrandToken = Token.generate<BRAND>()

        // Add UPS and FedEx expedited services to override data
        shipWithFaireAvailabilityServicesOverrideService.updateAllowedCarrierServiceOverride(
            brandToken = overrideBrandToken,
            carrierServiceOverrides = listOf(CarrierServiceOverride.UPS_2ND_DAY, CarrierServiceOverride.FEDEX_2ND_DAY),
        )

        // Set tight guardrails that would normally exclude expedited services
        settingsMutator.writeSingleValue(SHIP_WITH_FAIRE_PRICE_GUARDRAIL_USD_CENTS, 2_00L) // $2 absolute
        settingsMutator.writeSingleValue(SHIP_WITH_FAIRE_PRICE_GUARDRAIL_BPS, 10_00L) // 10% relative

        // When: Filter rates
        val serviceNames = filterOverrideTestRates(overrideBrandToken).map { it.serviceName }

        // Then: All expedited services bypass price guardrails due to override data
        assertThat(serviceNames).contains(UPS_2ND_DAY_AIR, FEDEX_2_DAY)
        assertThat(serviceNames).contains(USPS_GROUND_ADVANTAGE) // Cheapest rate always included
        // USPS Priority should be filtered out as it's not in override data and exceeds guardrails
        assertThat(serviceNames).doesNotContain(USPS_PRIORITY)
    }

    @Test
    fun `overwritten expedited services will be available while non-overwritten services are not`() {
        // Given: Selective override data
        val overrideBrandToken = Token.generate<BRAND>()

        // Brand has access to USPS Priority and UPS 2nd Day Air, but not FedEx 2 Day
        shipWithFaireAvailabilityServicesOverrideService.updateAllowedCarrierServiceOverride(
            brandToken = overrideBrandToken,
            carrierServiceOverrides = listOf(CarrierServiceOverride.UPS_2ND_DAY, CarrierServiceOverride.USPS_PRIORITY),
        )

        // Moderate guardrails
        settingsMutator.writeSingleValue(SHIP_WITH_FAIRE_PRICE_GUARDRAIL_USD_CENTS, 5_00L) // $5 absolute
        settingsMutator.writeSingleValue(SHIP_WITH_FAIRE_PRICE_GUARDRAIL_BPS, 50_00L) // 50% relative

        // When: Filter rates through complete flow
        val serviceNames = filterOverrideTestRates(overrideBrandToken).map { it.serviceName }

        // Then: Expected services are available based on override data and guardrails
        assertThat(serviceNames).contains(
            USPS_GROUND_ADVANTAGE, // Cheapest
            USPS_PRIORITY, // In override data, bypasses guardrails
            UPS_GROUND, // Under guardrails
            UPS_2ND_DAY_AIR, // In override data, bypasses guardrails
            FEDEX_GROUND, // Under guardrails
        )
        assertThat(serviceNames).doesNotContain(
            FEDEX_2_DAY, // Not in override data and exceeds guardrails
        )
    }

    private fun filterOverrideTestRates(overrideBrandToken: Token<BRAND>): List<ShippingRateData> {
        val rates = listOf(
            createShippingRate(USPS.carrierName, USPS_GROUND_ADVANTAGE, moneyOf(5_00L, USD)),
            createShippingRate(USPS.carrierName, USPS_PRIORITY, moneyOf(8_00L, USD)),
            createShippingRate(UPS.carrierName, UPS_GROUND, moneyOf(7_00L, USD)),
            createShippingRate(UPS.carrierName, UPS_2ND_DAY_AIR, moneyOf(15_00L, USD)),
            createShippingRate(FEDEX.carrierName, FEDEX_GROUND, moneyOf(6_50L, USD)),
            createShippingRate(FEDEX.carrierName, FEDEX_2_DAY, moneyOf(12_00L, USD)),
        )
        return shipWithFaireRateFilterer.filter(
            brandToken = overrideBrandToken,
            rates = rates,
            availableCarriers = listOf(USPS, UPS, FEDEX),
            carrierMessages = listOf(),
            currencyConversionDateTime = currencyConversionDateTime,
            shipmentPricingPolicyType = USER_FUNDED_SHIPPING_PRICING_POLICY,
            carrierServiceFilterData = createDefaultCarrierServiceFilterData(),
        )
    }

    private fun createShippingRate(
        carrierName: String?,
        serviceName: String? = null,
        cost: FaireMoney? = null,
    ): ShippingRateData {
        return ShippingRateData(
            carrierName = carrierName!!,
            serviceName = serviceName ?: "any service",
            faireNonAdjustedCost = cost ?: moneyOf(10_00L, USD),
            faireAdjustedCostWithUserFundedShippingPricingPolicy = cost ?: moneyOf(10_00L, USD),
            faireNonAdjustedUnInflatedCost = cost ?: moneyOf(10_00L, USD),
            // fields below are not used for tested filtering
            apiVendor = SHIPPING_API_VENDOR_UNKNOWN,
            carrierAccountId = "id",
        )
    }

    private fun createDefaultCarrierServiceFilterData(): CarrierServiceFilterData {
        return CarrierServiceFilterData(
            shipsFromCountry = USA,
            shipsToCountry = USA,
            productOriginCountries = setOf(USA),
        )
    }
}

private class TestShipWithFaireRateFiltererModule : ReusableTestModule() {
    override fun configure() {
        install(Modules.override(TestShippingAppModule()).with(TestShipWithFaireRateFiltererOverridesModule))
    }
}

private object TestShipWithFaireRateFiltererOverridesModule : KAbstractModule() {
    override fun configure() {
        bind<ShipWithFaireAvailabilityServicesOverrideService>().to<FakeShipWithFaireAvailabilityServicesOverrideService>()
    }
}
