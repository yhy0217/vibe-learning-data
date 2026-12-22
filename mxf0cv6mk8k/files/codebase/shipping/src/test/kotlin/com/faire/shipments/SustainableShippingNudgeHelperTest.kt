package com.faire.shipments

import com.faire.address.AddressFixtures
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.localization.NoopStringTranslator
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.Address
import com.faire.proto.data.ShipmentPricingPolicyType
import com.faire.proto.data.ShippingApiVendor
import com.faire.proto.data.ShippingRate
import com.faire.shipments.addresses.data.ExpandedAddress
import com.faire.shipments.addresses.data.ValidatedAddresses
import com.faire.shipments.service.SustainableShippingNudgeHelper
import com.faire.shipments.shipping_rates.data.ShippingRateResultData
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class SustainableShippingNudgeHelperTest {
    private lateinit var sustainableShippingNudgeHelper: SustainableShippingNudgeHelper

    @BeforeEach
    fun setup() {
        sustainableShippingNudgeHelper = SustainableShippingNudgeHelper(NoopStringTranslator())
    }

    @Test
    fun `shouldAddRecommendedTag is true for the cheapest option, tie-breaking by delivery days and service name`() {
        val ratesByPrice = listOf(
            ShippingRateResultData.ShippingRateData(
                faireNonAdjustedCost = moneyOf(1_01L, CurrencyUnit.USD),
                faireNonAdjustedUnInflatedCost = moneyOf(1_01L, CurrencyUnit.USD),
                faireAdjustedCostWithUserFundedShippingPricingPolicy = moneyOf(1_01L, CurrencyUnit.USD),
                apiVendor = ShippingApiVendor.EASYPOST,
                serviceName = "USPS 2",
                carrierName = "USPS",
                carrierAccountId = "random account id",
            ),
            ShippingRateResultData.ShippingRateData(
                faireNonAdjustedCost = moneyOf(1_00L, CurrencyUnit.USD),
                faireNonAdjustedUnInflatedCost = moneyOf(1_00L, CurrencyUnit.USD),
                faireAdjustedCostWithUserFundedShippingPricingPolicy = moneyOf(1_00L, CurrencyUnit.USD),
                apiVendor = ShippingApiVendor.EASYPOST,
                serviceName = "USPS",
                carrierName = "USPS",
                carrierAccountId = "random account id",
            ), // tie-break by price
        )
        val ratesByDeliveryDays = listOf(
            ShippingRateResultData.ShippingRateData(
                faireNonAdjustedCost = moneyOf(1_00L, CurrencyUnit.USD),
                faireNonAdjustedUnInflatedCost = moneyOf(1_00L, CurrencyUnit.USD),
                faireAdjustedCostWithUserFundedShippingPricingPolicy = moneyOf(1_00L, CurrencyUnit.USD),
                apiVendor = ShippingApiVendor.EASYPOST,
                serviceName = "USPS 2",
                carrierName = "USPS",
                carrierAccountId = "random account id",
            ),
            ShippingRateResultData.ShippingRateData(
                faireNonAdjustedCost = moneyOf(1_00L, CurrencyUnit.USD),
                faireNonAdjustedUnInflatedCost = moneyOf(1_00L, CurrencyUnit.USD),
                faireAdjustedCostWithUserFundedShippingPricingPolicy = moneyOf(1_00L, CurrencyUnit.USD),
                apiVendor = ShippingApiVendor.EASYPOST,
                serviceName = "USPS",
                carrierName = "USPS",
                carrierAccountId = "random account id",
                deliveryDays = 1,
            ), // tie-break by delivery day
        )
        val ratesByServiceName = listOf(
            ShippingRateResultData.ShippingRateData(
                faireNonAdjustedCost = moneyOf(1_00L, CurrencyUnit.USD),
                faireNonAdjustedUnInflatedCost = moneyOf(1_00L, CurrencyUnit.USD),
                faireAdjustedCostWithUserFundedShippingPricingPolicy = moneyOf(1_00L, CurrencyUnit.USD),
                apiVendor = ShippingApiVendor.EASYPOST,
                serviceName = "USPS 2",
                carrierName = "USPS",
                carrierAccountId = "random account id",
            ),
            ShippingRateResultData.ShippingRateData(
                faireNonAdjustedCost = moneyOf(1_00L, CurrencyUnit.USD),
                faireNonAdjustedUnInflatedCost = moneyOf(1_00L, CurrencyUnit.USD),
                faireAdjustedCostWithUserFundedShippingPricingPolicy = moneyOf(1_00L, CurrencyUnit.USD),
                apiVendor = ShippingApiVendor.EASYPOST,
                serviceName = "USPS",
                carrierName = "USPS",
                carrierAccountId = "random account id",
            ), // tie-break by service name
        )

        for (rates in listOf(ratesByPrice, ratesByDeliveryDays, ratesByServiceName)) {
            val sortedRatesForRecommendedTag = sustainableShippingNudgeHelper.sortedRatesForRecommendedTag(
                rates = rates,
                shipmentPricingPolicyType = ShipmentPricingPolicyType.USER_FUNDED_SHIPPING_PRICING_POLICY,
            )
            val recommendedTag = sustainableShippingNudgeHelper.maybeGetRecommendedTag(
                currentRate = rates[1],
                sortedRatesForRecommendedTag = sortedRatesForRecommendedTag,
            )
            val nullTag = sustainableShippingNudgeHelper.maybeGetRecommendedTag(
                currentRate = rates[0],
                sortedRatesForRecommendedTag = sortedRatesForRecommendedTag,
            )
            assertThat(sortedRatesForRecommendedTag).isEqualTo(listOf(rates[1], rates[0]))
            assertThat(recommendedTag).isNotNull()
            assertThat(nullTag).isNull()
        }
    }

    @Test
    fun `when every rate qualifies for lower emission, lower emission tag is dropped`() {
        val validatedAddresses = createValidatedAddresses(
            AddressFixtures.ITALY_ADDRESS_MILAN,
            AddressFixtures.SPAIN_ADDRESS,
        )
        val rates = listOf(
            ShippingRateResultData.ShippingRateData(
                faireNonAdjustedCost = moneyOf(1_00L, CurrencyUnit.USD),
                faireNonAdjustedUnInflatedCost = moneyOf(1_00L, CurrencyUnit.USD),
                faireAdjustedCostWithUserFundedShippingPricingPolicy = moneyOf(1_00L, CurrencyUnit.USD),
                apiVendor = ShippingApiVendor.EASYPOST,
                serviceName = "Ground",
                carrierName = "USPS",
                carrierAccountId = "random account id",
            ),
            ShippingRateResultData.ShippingRateData(
                faireNonAdjustedCost = moneyOf(1_00L, CurrencyUnit.USD),
                faireNonAdjustedUnInflatedCost = moneyOf(1_00L, CurrencyUnit.USD),
                faireAdjustedCostWithUserFundedShippingPricingPolicy = moneyOf(1_00L, CurrencyUnit.USD),
                apiVendor = ShippingApiVendor.EASYPOST,
                serviceName = "Ground 2",
                carrierName = "FEDEX",
                carrierAccountId = "random account id",
                deliveryDays = 1,
            ),
            ShippingRateResultData.ShippingRateData(
                faireNonAdjustedCost = moneyOf(1_00L, CurrencyUnit.USD),
                faireNonAdjustedUnInflatedCost = moneyOf(1_00L, CurrencyUnit.USD),
                faireAdjustedCostWithUserFundedShippingPricingPolicy = moneyOf(1_00L, CurrencyUnit.USD),
                apiVendor = ShippingApiVendor.EASYPOST,
                serviceName = "AGround",
                carrierName = "UPS",
                carrierAccountId = "random account id",
                deliveryDays = 1,
            ),
        )

        val tags = sustainableShippingNudgeHelper.getTagsForRates(
            rates = rates,
            validatedAddresses = validatedAddresses,
            brandToken = Token.Companion.ofCustomer("1234567", TokenType.BRAND),
            shipmentPricingPolicyType = ShipmentPricingPolicyType.USER_FUNDED_SHIPPING_PRICING_POLICY,
        )

        for (tag in tags) {
            assertThat(
                tag.singleOrNull { lineItem ->
                    lineItem.style == ShippingRate.LineItem.LineItemStyle.LOW_EMISSION
                },
            ).isNull()
        }
    }

    @Test
    fun `shouldAddLowerEmissionTag is true for the cheapest option from each carrier, tie-breaking by delivery days and service name`() {
        val validatedAddresses = createValidatedAddresses(
            AddressFixtures.ITALY_ADDRESS_MILAN,
            AddressFixtures.SPAIN_ADDRESS,
        )
        val rates = listOf(
            // Cheapest but slowest option
            ShippingRateResultData.ShippingRateData(
                faireNonAdjustedCost = moneyOf(50L, CurrencyUnit.USD),
                faireNonAdjustedUnInflatedCost = moneyOf(50L, CurrencyUnit.USD),
                faireAdjustedCostWithUserFundedShippingPricingPolicy = moneyOf(50L, CurrencyUnit.USD),
                apiVendor = ShippingApiVendor.EASYPOST,
                serviceName = "SurePostUnder1Lb",
                carrierName = "UPSSurePost",
                carrierAccountId = "random account id",
                deliveryDays = 10,
            ),
            ShippingRateResultData.ShippingRateData(
                faireNonAdjustedCost = moneyOf(1_00L, CurrencyUnit.USD),
                faireNonAdjustedUnInflatedCost = moneyOf(1_00L, CurrencyUnit.USD),
                faireAdjustedCostWithUserFundedShippingPricingPolicy = moneyOf(1_00L, CurrencyUnit.USD),
                apiVendor = ShippingApiVendor.EASYPOST,
                serviceName = "Ground",
                carrierName = "USPS",
                carrierAccountId = "random account id",
                deliveryDays = 1,
            ),
            ShippingRateResultData.ShippingRateData(
                faireNonAdjustedCost = moneyOf(1_50L, CurrencyUnit.USD),
                faireNonAdjustedUnInflatedCost = moneyOf(1_50L, CurrencyUnit.USD),
                faireAdjustedCostWithUserFundedShippingPricingPolicy = moneyOf(1_50L, CurrencyUnit.USD),
                apiVendor = ShippingApiVendor.EASYPOST,
                serviceName = "Priority",
                carrierName = "USPS",
                carrierAccountId = "random account id",
                deliveryDays = 1,
            ),
            ShippingRateResultData.ShippingRateData(
                faireNonAdjustedCost = moneyOf(1_00L, CurrencyUnit.USD),
                faireNonAdjustedUnInflatedCost = moneyOf(1_00L, CurrencyUnit.USD),
                faireAdjustedCostWithUserFundedShippingPricingPolicy = moneyOf(1_00L, CurrencyUnit.USD),
                apiVendor = ShippingApiVendor.EASYPOST,
                serviceName = "FEDEX_EXPRESS_SAVER",
                carrierName = "FEDEX",
                carrierAccountId = "random account id",
                deliveryDays = 1,
            ),
            ShippingRateResultData.ShippingRateData(
                faireNonAdjustedCost = moneyOf(1_50L, CurrencyUnit.USD),
                faireNonAdjustedUnInflatedCost = moneyOf(1_50L, CurrencyUnit.USD),
                faireAdjustedCostWithUserFundedShippingPricingPolicy = moneyOf(1_50L, CurrencyUnit.USD),
                apiVendor = ShippingApiVendor.EASYPOST,
                serviceName = "FEDEX_GROUND",
                carrierName = "FEDEX",
                carrierAccountId = "random account id",
                deliveryDays = 2,
            ),
            ShippingRateResultData.ShippingRateData(
                faireNonAdjustedCost = moneyOf(1_00L, CurrencyUnit.USD),
                faireNonAdjustedUnInflatedCost = moneyOf(1_00L, CurrencyUnit.USD),
                faireAdjustedCostWithUserFundedShippingPricingPolicy = moneyOf(1_00L, CurrencyUnit.USD),
                apiVendor = ShippingApiVendor.EASYPOST,
                serviceName = "Ground",
                carrierName = "UPS",
                carrierAccountId = "random account id",
                deliveryDays = 1,
            ),
        )

        val minPriceByGroundCarrier = sustainableShippingNudgeHelper.minRateByGroundCarrier(
            validatedAddresses = validatedAddresses,
            rates = rates,
            shipmentPricingPolicyType = ShipmentPricingPolicyType.USER_FUNDED_SHIPPING_PRICING_POLICY,
        )

        assertThat(minPriceByGroundCarrier).isEqualTo(
            mapOf(
                "UPSSurePost" to rates[0],
                "USPS" to rates[1],
                "FEDEX" to rates[3],
                "UPS" to rates[5],
            ),
        )

        for ((index, rate) in rates.withIndex()) {
            val lowerEmissionTag = sustainableShippingNudgeHelper.maybeGetLowerEmissionTag(
                currentRate = rate,
                minPriceByGroundCarrier = minPriceByGroundCarrier,
            )
            if (index == 0 || index % 2 == 1) {
                assertThat(lowerEmissionTag).isNotNull()
            } else {
                assertThat(lowerEmissionTag).isNull()
            }
        }
    }

    @Test
    fun `if shipment has ground in service name, it is considered ground`() {
        val carrierNameToServiceName = listOf(
            ("USPS" to "Random name with ground in the middle"),
            ("UPS" to "Random name with __GROUND in the middle"),
            ("FEDEX" to "Random name with ____***-ground in the middle"),
            ("DHLExpress" to "Random name with the wordgroundin the middle"),
        )
        for ((carrierName, serviceName) in carrierNameToServiceName) {
            assertThat(
                sustainableShippingNudgeHelper.getTransportType(
                    validatedAddresses = createValidatedAddresses(
                        AddressFixtures.ITALY_ADDRESS_MILAN,
                        AddressFixtures.SPAIN_ADDRESS,
                    ),
                    carrierName = carrierName,
                    serviceName = serviceName,
                ),
            ).isEqualTo(SustainableShippingNudgeHelper.TransportType.GROUND)

            assertThat(
                sustainableShippingNudgeHelper.getTransportType(
                    validatedAddresses = createValidatedAddresses(
                        AddressFixtures.ITALY_ADDRESS_MILAN,
                        AddressFixtures.SPAIN_ADDRESS,
                    ),
                    carrierName = carrierName,
                    serviceName = "random service name",
                ),
            ).isEqualTo(SustainableShippingNudgeHelper.TransportType.UNKNOWN)
        }
    }

    @Test
    fun `ground heuristic works when using SustainableShippingNudgeHelper`() {
        val carrierNameToServiceName = listOf(
            ("USPS" to "ParcelSelect"),
            ("UPS" to "UPSStandard"),
            ("FEDEX" to "FEDEX_EXPRESS_SAVER"),
            ("DHLExpress" to "EconomySelectNonDoc"),
        )
        for ((carrierName, serviceName) in carrierNameToServiceName) {
            assertThat(
                sustainableShippingNudgeHelper.getTransportType(
                    validatedAddresses = createValidatedAddresses(
                        AddressFixtures.ITALY_ADDRESS_MILAN,
                        AddressFixtures.SPAIN_ADDRESS,
                    ),
                    carrierName = carrierName,
                    serviceName = serviceName,
                ),
            ).isEqualTo(SustainableShippingNudgeHelper.TransportType.GROUND)
        }

        // if distance is greater than threshold for the carrier, then it's considered air
        assertThat(
            sustainableShippingNudgeHelper.getTransportType(
                validatedAddresses = createValidatedAddresses(
                    AddressFixtures.ITALY_ADDRESS_MILAN,
                    AddressFixtures.SPAIN_ADDRESS,
                ),
                carrierName = "USPS",
                serviceName = "Priority",
            ),
        ).isEqualTo(SustainableShippingNudgeHelper.TransportType.AIR)

        // if distance is below threshold for the carrier, it's considered ground
        assertThat(
            sustainableShippingNudgeHelper.getTransportType(
                validatedAddresses = createValidatedAddresses(
                    AddressFixtures.FRANCE_ADDRESS_PARIS,
                    AddressFixtures.FRANCE_ADDRESS_PARIS,
                ),
                carrierName = "USPS",
                serviceName = "Priority", // this is an "air" service but the distance is below the threshold
            ),
        ).isEqualTo(SustainableShippingNudgeHelper.TransportType.GROUND)
    }

    @Test
    fun `testing USPS edge case when shipment from same continent and below threshold distance`() {
        // USPS is an edge case. When the distance is short, it's considered ground
        assertThat(
            sustainableShippingNudgeHelper.getTransportType(
                validatedAddresses = createValidatedAddresses(
                    AddressFixtures.FRANCE_ADDRESS_PARIS,
                    AddressFixtures.FRANCE_ADDRESS_MARSEILLE,
                ),
                carrierName = "USPS",
                serviceName = "Priority",
            ),
        ).isEqualTo(SustainableShippingNudgeHelper.TransportType.GROUND)

        // if we increase the distance, it will be air
        assertThat(
            sustainableShippingNudgeHelper.getTransportType(
                validatedAddresses = createValidatedAddresses(
                    AddressFixtures.ITALY_ADDRESS_MILAN,
                    AddressFixtures.SPAIN_ADDRESS,
                ),
                carrierName = "USPS",
                serviceName = "Priority",
            ),
        ).isEqualTo(SustainableShippingNudgeHelper.TransportType.AIR)
    }

    @Test
    fun `air heuristic works when using SustainableShippingNudgeHelper`() {
        val carrierNameToServiceName = listOf(
            ("USPS" to "Priority"),
            ("UPS" to "UPSSaver"),
            ("FEDEX" to "INTERNATIONAL_PRIORITY"),
            ("DHLExpress" to "ExpressWorldwideNonDoc"),
        )
        for ((carrierName, serviceName) in carrierNameToServiceName) {
            assertThat(
                sustainableShippingNudgeHelper.getTransportType(
                    // distance is over THRESHOLD_DISTANCE_KM = 804.672km
                    validatedAddresses = createValidatedAddresses(
                        AddressFixtures.ITALY_ADDRESS_MILAN,
                        AddressFixtures.SPAIN_ADDRESS,
                    ),
                    carrierName = carrierName,
                    serviceName = serviceName,
                ),
            ).isEqualTo(SustainableShippingNudgeHelper.TransportType.AIR)

            assertThat(
                sustainableShippingNudgeHelper.getTransportType(
                    // distance is over THRESHOLD_DISTANCE_KM = 804.672km
                    validatedAddresses = createValidatedAddresses(
                        AddressFixtures.USA_ADDRESS_UTAH,
                        AddressFixtures.USA_ADDRESS_OAKLAND,
                    ),
                    carrierName = carrierName,
                    serviceName = serviceName,
                ),
            ).isEqualTo(SustainableShippingNudgeHelper.TransportType.AIR)

            assertThat(
                sustainableShippingNudgeHelper.getTransportType(
                    // distance is over THRESHOLD_DISTANCE_KM = 804.672km
                    validatedAddresses = createValidatedAddresses(
                        AddressFixtures.USA_ADDRESS_UTAH,
                        AddressFixtures.USA_ADDRESS_OAKLAND,
                    ),
                    carrierName = carrierName,
                    serviceName = serviceName + " random string to make it different",
                ),
            ).isEqualTo(SustainableShippingNudgeHelper.TransportType.UNKNOWN)
        }
    }

    @Test
    fun `if shipment has air in service name, it is considered air`() {
        val carrierNameToServiceName = listOf(
            "USPS" to (
                "Random name with aIr in the middle" to SustainableShippingNudgeHelper.TransportType.AIR
                ),
            "UPS" to (
                "Random name with __AIR in the middle" to SustainableShippingNudgeHelper.TransportType.AIR
                ),
            "FEDEX" to (
                "Random name with ____***-air in the middle" to SustainableShippingNudgeHelper.TransportType.AIR
                ),
            "DHLExpress" to (
                "Random name without the word in the middle" to SustainableShippingNudgeHelper.TransportType.UNKNOWN
                ),
        )
        for ((carrierName, mapValue) in carrierNameToServiceName) {
            val serviceName = mapValue.first
            val valueExpected = mapValue.second
            assertThat(
                sustainableShippingNudgeHelper.getTransportType(
                    validatedAddresses = createValidatedAddresses(
                        AddressFixtures.ITALY_ADDRESS_MILAN,
                        AddressFixtures.SPAIN_ADDRESS,
                    ),
                    carrierName = carrierName,
                    serviceName = serviceName,
                ),
            ).isEqualTo(valueExpected)
        }

        // service names without air are not considered air for this case
        for ((carrierName, _) in carrierNameToServiceName) {
            assertThat(
                sustainableShippingNudgeHelper.getTransportType(
                    validatedAddresses = createValidatedAddresses(
                        AddressFixtures.ITALY_ADDRESS_MILAN,
                        AddressFixtures.SPAIN_ADDRESS,
                    ),
                    carrierName = carrierName,
                    serviceName = "random service name",
                ),
            ).isEqualTo(SustainableShippingNudgeHelper.TransportType.UNKNOWN)
        }
    }

    @Test
    fun `shipment from different continents is considered air`() {
        val carrierNameToServiceName = listOf(
            ("USPS" to "USPS"),
            ("UPS" to "USPS"),
            ("FEDEX" to "FEDEX"),
            ("DHLExpress" to "DHL"),
        )
        for ((carrierName, serviceName) in carrierNameToServiceName) {
            assertThat(
                sustainableShippingNudgeHelper.getTransportType(
                    validatedAddresses = createValidatedAddresses(
                        AddressFixtures.ITALY_ADDRESS_MILAN,
                        AddressFixtures.USA_ADDRESS,
                    ),
                    carrierName = carrierName,
                    serviceName = serviceName,
                ),
            ).isEqualTo(SustainableShippingNudgeHelper.TransportType.AIR)
        }

        for ((carrierName, serviceName) in carrierNameToServiceName) {
            assertThat(
                sustainableShippingNudgeHelper.getTransportType(
                    validatedAddresses = createValidatedAddresses(
                        AddressFixtures.ITALY_ADDRESS_MILAN,
                        AddressFixtures.ITALY_ADDRESS_MILAN,
                    ),
                    carrierName = carrierName,
                    serviceName = serviceName,
                ),
            ).isEqualTo(SustainableShippingNudgeHelper.TransportType.UNKNOWN)
        }
    }

    private fun createValidatedAddresses(fromAddress: Address, toAddress: Address): ValidatedAddresses {
        return ValidatedAddresses(
            fromAddress = ExpandedAddress(
                address = fromAddress,
                company = "brand",
                email = "brand@faire.com",
                phoneNumber = "123-456-7890",
            ),
            toAddress = ExpandedAddress(
                address = toAddress,
                company = "retailer",
                email = "retailer@faire.com",
                phoneNumber = "123-456-7890",
            ),
        )
    }
}
