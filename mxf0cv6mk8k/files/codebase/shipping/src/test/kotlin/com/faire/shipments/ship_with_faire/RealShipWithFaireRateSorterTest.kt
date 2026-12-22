package com.faire.shipments.ship_with_faire

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.minus
import com.faire.core.money.moneyOf
import com.faire.proto.currency.CurrencyUnit.USD
import com.faire.proto.data.ShipmentPricingPolicyType.USER_FUNDED_SHIPPING_PRICING_POLICY
import com.faire.proto.data.ShippingApiVendor.SHIPPING_API_VENDOR_UNKNOWN
import com.faire.shipments.ShipmentCarrier.UPS
import com.faire.shipments.ShipmentCarrier.UPS_DAP
import com.faire.shipments.ShipmentCarrier.USPS
import com.faire.shipments.shipping_rates.data.ShippingRateResultData.ShippingRateData
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val FEDEX_CARRIER_NAME = "FEDEX"

@TagProductArea(ProductArea.SHIPPING)
internal class RealShipWithFaireRateSorterTest {
    private val sorter = RealShipWithFaireRateSorter()

    @Test
    fun `rates are sorted with cheapest first and grouped by carriers`() {
        val rates = shippingRateList()

        val sortedList = sorter.sort(
            rates = rates,
            shipmentPricingPolicyType = USER_FUNDED_SHIPPING_PRICING_POLICY,
        )

        assertThat(sortedList).containsExactly(rates[0], rates[1], rates[2], rates[6], rates[5], rates[4], rates[3])
    }

    @Test
    fun `ups dap rates use ups carrier ordering`() {
        val rates = shippingRateList(upsCarrierName = UPS_DAP.easyPostName)

        val sortedList = sorter.sort(
            rates = rates,
            shipmentPricingPolicyType = USER_FUNDED_SHIPPING_PRICING_POLICY,
        )

        assertThat(sortedList.map { it.carrierName }).containsExactly(
            UPS_DAP.easyPostName,
            UPS_DAP.easyPostName,
            UPS_DAP.easyPostName,
            FEDEX_CARRIER_NAME,
            FEDEX_CARRIER_NAME,
            USPS.easyPostName,
            USPS.easyPostName,
        )
    }

    private fun createShippingRate(costCents: Long, carrierName: String): ShippingRateData {
        val cost = moneyOf(costCents, USD)
        return ShippingRateData(
            faireNonAdjustedCost = cost,
            faireNonAdjustedUnInflatedCost = cost,
            faireAdjustedCostWithUserFundedShippingPricingPolicy = moneyOf(10_00L, USD) - cost,
            carrierName = carrierName,
            serviceName = "any",
            apiVendor = SHIPPING_API_VENDOR_UNKNOWN,
            carrierAccountId = "id",
        )
    }

    private fun shippingRateList(upsCarrierName: String = UPS.easyPostName): List<ShippingRateData> {
        return listOf(
            createShippingRate(costCents = 5_67L, carrierName = upsCarrierName),
            createShippingRate(costCents = 3_21L, carrierName = upsCarrierName),
            createShippingRate(costCents = 2_34L, carrierName = upsCarrierName),
            createShippingRate(costCents = 1_23L, carrierName = USPS.easyPostName),
            createShippingRate(costCents = 4_23L, carrierName = USPS.easyPostName),
            createShippingRate(costCents = 2_23L, carrierName = FEDEX_CARRIER_NAME),
            createShippingRate(costCents = 4_32L, carrierName = FEDEX_CARRIER_NAME),
        )
    }
}
