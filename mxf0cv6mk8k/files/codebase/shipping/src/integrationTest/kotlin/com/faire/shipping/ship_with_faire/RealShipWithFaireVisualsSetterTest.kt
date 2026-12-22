package com.faire.shipping.ship_with_faire

import com.faire.address.AddressFixtures
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ShipmentPricingPolicyType.USER_FUNDED_SHIPPING_PRICING_POLICY
import com.faire.proto.data.ShippingApiVendor
import com.faire.proto.data.ShippingRate
import com.faire.settings.configurations.data.ShipWithFaireCarrierInfos
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.addresses.data.ExpandedAddress
import com.faire.shipments.addresses.data.ValidatedAddresses
import com.faire.shipments.ship_with_faire.ShipWithFaireVisualsSetter
import com.faire.shipments.shipping_rates.data.ShippingRateResultData
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingBrandSeeder
import com.faire.shipping.backend_views.ShippingBrandShippingCarrierSeeder
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class RealShipWithFaireVisualsSetterTest {

    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var shipWithFaireVisualsSetter: ShipWithFaireVisualsSetter

    @Inject
    private lateinit var shippingBrandSeeder: ShippingBrandSeeder

    @Inject
    private lateinit var shippingBrandShippingCarrierSeeder: ShippingBrandShippingCarrierSeeder

    @Test
    fun `setVisuals should add initialViewState as VISIBLE for first rate and preferred carriers`() {
        val brandToken: Token<BRAND> = shippingBrandSeeder.create()
        shippingBrandShippingCarrierSeeder.create(brandToken = brandToken, shipmentCarrier = ShipmentCarrier.USPS)

        val rates = shippingRateList()
        val validatedAddresses = createValidatedAddresses()

        val ratesWithVisuals = shipWithFaireVisualsSetter.setVisuals(
            rates = rates,
            validatedAddresses = validatedAddresses,
            brandToken = brandToken,
            shipmentPricingPolicyType = USER_FUNDED_SHIPPING_PRICING_POLICY,
        )

        for ((index, rate) in ratesWithVisuals.withIndex()) {
            if (index == 0 || rate.carrierName == ShipWithFaireCarrierInfos.USPS.carrierName) {
                assertThat(rate.initialViewState).isEqualTo(ShippingRate.ViewState.VISIBLE)
            } else {
                assertThat(rate.initialViewState).isEqualTo(ShippingRate.ViewState.COLLAPSED)
            }
        }
    }

    private fun createValidatedAddresses(): ValidatedAddresses {
        return ValidatedAddresses(
            fromAddress = ExpandedAddress(
                address = AddressFixtures.USA_ADDRESS_OAKLAND,
                company = "brand",
                email = "brand@faire.com",
                phoneNumber = "123-456-7890",
            ),
            toAddress = ExpandedAddress(
                address = AddressFixtures.UK_ADDRESS,
                company = "retailer",
                email = "retailer@faire.com",
                phoneNumber = "123-456-7890",
            ),
        )
    }

    private fun shippingRateList(): List<ShippingRateResultData.ShippingRateData> {
        return listOf(
            createShippingRate(moneyOf(1_23L, CurrencyUnit.USD), ShipWithFaireCarrierInfos.UPS.carrierName!!),
            createShippingRate(moneyOf(2_34L, CurrencyUnit.USD), ShipWithFaireCarrierInfos.UPS.carrierName!!),
            createShippingRate(moneyOf(3_45L, CurrencyUnit.USD), ShipWithFaireCarrierInfos.UPS.carrierName!!),
            createShippingRate(moneyOf(4_56L, CurrencyUnit.USD), ShipWithFaireCarrierInfos.USPS.carrierName!!),
            createShippingRate(moneyOf(5_67L, CurrencyUnit.USD), ShipWithFaireCarrierInfos.USPS.carrierName!!),
            createShippingRate(moneyOf(6_78L, CurrencyUnit.USD), ShipWithFaireCarrierInfos.FEDEX.carrierName!!),
            createShippingRate(moneyOf(7_89L, CurrencyUnit.USD), ShipWithFaireCarrierInfos.FEDEX.carrierName!!),
        )
    }

    private fun createShippingRate(cost: FaireMoney, carrierName: String): ShippingRateResultData.ShippingRateData {
        return ShippingRateResultData.ShippingRateData(
            faireNonAdjustedCost = cost,
            faireNonAdjustedUnInflatedCost = cost,
            faireAdjustedCostWithUserFundedShippingPricingPolicy = cost,
            carrierName = carrierName,
            serviceName = "any",
            apiVendor = ShippingApiVendor.SHIPPING_API_VENDOR_UNKNOWN,
            carrierAccountId = "id",
        )
    }
}
