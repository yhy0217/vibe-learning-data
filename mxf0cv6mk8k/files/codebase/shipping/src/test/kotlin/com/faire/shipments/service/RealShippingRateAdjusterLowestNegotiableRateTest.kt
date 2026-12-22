package com.faire.shipments.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.currencyUnit
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.money.MoneyChanger
import com.faire.persistence.Transactor
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ShipmentPricingPolicyType.USER_FUNDED_SHIPPING_PRICING_POLICY
import com.faire.proto.data.ShippingApiVendor
import com.faire.settings.Settings
import com.faire.shipments.DbShipWithFaireMarginDiscount
import com.faire.shipments.purchase.OrderShippingContext
import com.faire.shipments.purchase.ShipmentPurchaserInformation
import com.faire.shipments.purchase.ShipmentReceiverInformation
import com.faire.shipments.shipping_rates.data.ShippingRateResultData.ShippingRateData
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

/**
 * Unit tests for [RealShippingRateAdjuster.adjustLowestNegotiableRate].
 *
 * The adjuster takes a list of [ShippingRateData] whose `faireAdjustedCostWithUserFundedShippingPricingPolicy`
 * has already been populated upstream by [RealShippingRateAdjuster.adjustAndMergeRates]. This
 * test exercises the adjustment math directly with a mocked [MoneyChanger] for cross-currency
 * cases and `recordAdjustment = false` so the [Transactor] is never invoked.
 *
 * The persistence side of the adjuster — `recordAdjustment = true` writing
 * [DbShipWithFaireMarginDiscount] and the subsequent [RealShippingRateAdjuster.adjustRatesForOrder]
 * re-application of the recorded discount — is held by a separate component test.
 */
@TagProductArea(ProductArea.SHIPPING)
internal class RealShippingRateAdjusterLowestNegotiableRateTest {
    private val moneyChanger: MoneyChanger = mockk()
    private val settings: Settings = mockk()
    private val dbShipWithFaireMarginDiscountFactory: DbShipWithFaireMarginDiscount.Factory = mockk()
    private val transactor: Transactor = mockk()

    private val shippingRateAdjuster = RealShippingRateAdjuster(
        moneyChanger = moneyChanger,
        dbShipWithFaireMarginDiscountFactory = dbShipWithFaireMarginDiscountFactory,
        transactor = transactor,
        settings = settings,
    )

    @Test
    fun `Lowest negotiable rate is adjusted to be cheaper if it's not the lowest adjusted rate`() {
        val rates = listOf(
            rate(carrier = "UPS", cost = 10_00L, adjustedCost = 15_00L),
            rate(carrier = "FedEx", cost = 12_00L, adjustedCost = 18_00L),
            // USPS skips margin upstream, so adjustedCost == cost.
            rate(carrier = "USPS", cost = 11_00L, adjustedCost = 11_00L),
        )

        val result = adjustLowestNegotiableRate(rates)

        // UPS is the lowest negotiable. The next-best adjusted cost is USPS @ 11.00, which sits
        // in (UPS cost 10.00, UPS adjusted 15.00]. UPS adjusts to 10.00 + 0.9 * (11.00 - 10.00) = 10.90.
        assertThat(result.adjustedCostFor("UPS")).isEqualToUSD(10_90L)
        assertThat(result.adjustedCostFor("FedEx")).isEqualToUSD(18_00L)
        assertThat(result.adjustedCostFor("USPS")).isEqualToUSD(11_00L)
    }

    @Test
    fun `No adjustments are made if the lowest negotiable rate is also the best offer`() {
        val rates = listOf(
            rate(carrier = "UPS", cost = 10_00L, adjustedCost = 15_00L),
            rate(carrier = "FedEx", cost = 12_00L, adjustedCost = 18_00L),
            rate(carrier = "Acme", cost = 11_00L, adjustedCost = 16_50L),
        )

        val result = adjustLowestNegotiableRate(rates)

        // UPS is the lowest negotiable AND the lowest adjusted cost; no next-best qualifies.
        assertThat(result.adjustedCostFor("UPS")).isEqualToUSD(15_00L)
        assertThat(result.adjustedCostFor("FedEx")).isEqualToUSD(18_00L)
        assertThat(result.adjustedCostFor("Acme")).isEqualToUSD(16_50L)
    }

    @Test
    fun `Lowest negotiable rate is not adjusted if other rates are lower than its base rate`() {
        val rates = listOf(
            rate(carrier = "UPS", cost = 5_00L, adjustedCost = 7_50L),
            rate(carrier = "FedEx", cost = 12_00L, adjustedCost = 18_00L),
            rate(carrier = "Acme", cost = 11_00L, adjustedCost = 16_50L),
        )

        val result = adjustLowestNegotiableRate(rates)

        // UPS @ 5.00 is the lowest negotiable. Other adjusted costs (16.50, 18.00) are both above
        // UPS's adjusted cost of 7.50, so no next-best qualifies.
        assertThat(result.adjustedCostFor("UPS")).isEqualToUSD(7_50L)
        assertThat(result.adjustedCostFor("FedEx")).isEqualToUSD(18_00L)
        assertThat(result.adjustedCostFor("Acme")).isEqualToUSD(16_50L)
    }

    @Test
    fun `No adjustments made if no negotiable rate exists`() {
        // When the user-funded margin is 0, every rate has adjustedCost == cost upstream so the
        // negotiable-rate set is empty.
        val rates = listOf(
            rate(carrier = "UPS", cost = 10_00L, adjustedCost = 10_00L),
            rate(carrier = "FedEx", cost = 12_00L, adjustedCost = 12_00L),
            rate(carrier = "Acme", cost = 13_00L, adjustedCost = 13_00L),
        )

        val result = adjustLowestNegotiableRate(rates)

        assertThat(result.adjustedCostFor("UPS")).isEqualToUSD(10_00L)
        assertThat(result.adjustedCostFor("FedEx")).isEqualToUSD(12_00L)
        assertThat(result.adjustedCostFor("Acme")).isEqualToUSD(13_00L)
    }

    @Test
    fun `No adjustments are made if there is only one offer`() {
        val rates = listOf(
            rate(carrier = "UPS", cost = 10_00L, adjustedCost = 15_00L),
        )

        val result = adjustLowestNegotiableRate(rates)

        // UPS is negotiable but no next-best exists to pull its adjusted cost down.
        assertThat(result.adjustedCostFor("UPS")).isEqualToUSD(15_00L)
    }

    @Test
    fun `When multiple rates are tied for the lowest negotiable rate and highest cost, they are both adjusted`() {
        val rates = listOf(
            rate(carrier = "UPS", cost = 10_00L, adjustedCost = 15_00L),
            rate(carrier = "FedEx", cost = 10_00L, adjustedCost = 15_00L),
            rate(carrier = "USPS", cost = 11_00L, adjustedCost = 11_00L),
            // "Other" with adjustedCost == cost (no list rate upstream) is not negotiable.
            rate(carrier = "Other", cost = 10_00L, adjustedCost = 10_00L),
        )

        val result = adjustLowestNegotiableRate(rates)

        // UPS and FedEx tied for lowest negotiable; next-best is USPS @ 11.00.
        assertThat(result.adjustedCostFor("UPS")).isEqualToUSD(10_90L)
        assertThat(result.adjustedCostFor("FedEx")).isEqualToUSD(10_90L)
        assertThat(result.adjustedCostFor("USPS")).isEqualToUSD(11_00L)
        assertThat(result.adjustedCostFor("Other")).isEqualToUSD(10_00L)
    }

    @Test
    fun `When multiple rates are tied for the next best rate, the lowest negotiable rate is still adjusted`() {
        val rates = listOf(
            rate(carrier = "UPS", cost = 10_00L, adjustedCost = 15_00L),
            // FedEx INTERNATIONAL_ECONOMY skips margin upstream (adjustedCost == cost).
            rate(
                carrier = "FEDEX",
                serviceName = "INTERNATIONAL_ECONOMY",
                cost = 12_00L,
                adjustedCost = 12_00L,
            ),
            rate(carrier = "USPS", cost = 12_00L, adjustedCost = 12_00L),
        )

        val result = adjustLowestNegotiableRate(rates)

        // UPS adjusts to 10.00 + 0.9 * (12.00 - 10.00) = 11.80.
        assertThat(result.adjustedCostFor("UPS")).isEqualToUSD(11_80L)
        assertThat(result.adjustedCostFor("FEDEX")).isEqualToUSD(12_00L)
        assertThat(result.adjustedCostFor("USPS")).isEqualToUSD(12_00L)
    }

    @Test
    fun `Lowest negotiable rate is not adjusted if competing rates have higher adjusted costs`() {
        val rates = listOf(
            rate(carrier = "UPS", cost = 10_00L, adjustedCost = 15_00L),
            rate(carrier = "FedEx", cost = 50_00L, adjustedCost = 75_00L),
            rate(carrier = "Acme", cost = 15_00L, adjustedCost = 22_50L),
        )

        val result = adjustLowestNegotiableRate(rates)

        // Every other adjusted cost (22.50, 75.00) is strictly higher than UPS's 15.00.
        assertThat(result.adjustedCostFor("UPS")).isEqualToUSD(15_00L)
        assertThat(result.adjustedCostFor("FedEx")).isEqualToUSD(75_00L)
        assertThat(result.adjustedCostFor("Acme")).isEqualToUSD(22_50L)
    }

    @Test
    fun `USPS pricing always offered at full discount`() {
        val rates = listOf(
            // UPS without a list rate upstream → adjustedCost == cost → not negotiable.
            rate(carrier = "UPS", cost = 10_00L, adjustedCost = 10_00L),
            rate(carrier = "FedEx", cost = 12_00L, adjustedCost = 18_00L),
            rate(carrier = "USPS", cost = 20_00L, adjustedCost = 20_00L),
        )

        val result = adjustLowestNegotiableRate(rates)

        // USPS keeps its non-adjusted rate. FedEx is the only negotiable rate; the other adjusted
        // costs (10.00, 20.00) fall outside FedEx's (12.00, 18.00] window, so no adjustment.
        assertThat(result.adjustedCostFor("UPS")).isEqualToUSD(10_00L)
        assertThat(result.adjustedCostFor("FedEx")).isEqualToUSD(18_00L)
        assertThat(result.adjustedCostFor("USPS")).isEqualToUSD(20_00L)
    }

    @Test
    fun `Multiple offers tied for best negotiable rate are all adjusted`() {
        val rates = listOf(
            rate(carrier = "UPS", cost = 10_00L, adjustedCost = 15_00L),
            rate(carrier = "FedEx", cost = 10_00L, adjustedCost = 15_00L),
            rate(carrier = "Ship", cost = 10_00L, adjustedCost = 15_00L),
            rate(carrier = "USPS", cost = 11_00L, adjustedCost = 11_00L),
        )

        val result = adjustLowestNegotiableRate(rates)

        assertThat(result.adjustedCostFor("UPS")).isEqualToUSD(10_90L)
        assertThat(result.adjustedCostFor("FedEx")).isEqualToUSD(10_90L)
        assertThat(result.adjustedCostFor("Ship")).isEqualToUSD(10_90L)
        assertThat(result.adjustedCostFor("USPS")).isEqualToUSD(11_00L)
    }

    @Test
    fun `Multiple offers tied for best negotiable rate are not discounted if there is no next best rate`() {
        val rates = listOf(
            rate(carrier = "UPS", cost = 10_00L, adjustedCost = 15_00L),
            rate(carrier = "FedEx", cost = 10_00L, adjustedCost = 15_00L),
            rate(carrier = "Ship", cost = 10_00L, adjustedCost = 15_00L),
            // "Cheap" is non-negotiable (adjustedCost == cost) — excluded from next-best.
            rate(carrier = "Cheap", cost = 10_00L, adjustedCost = 10_00L),
            // "Pricey" adjusted cost is above the tied negotiable rates' adjusted cost.
            rate(carrier = "Pricey", cost = 14_00L, adjustedCost = 21_00L),
        )

        val result = adjustLowestNegotiableRate(rates)

        // No rate has an adjusted cost in (10.00, 15.00].
        assertThat(result.adjustedCostFor("UPS")).isEqualToUSD(15_00L)
        assertThat(result.adjustedCostFor("FedEx")).isEqualToUSD(15_00L)
        assertThat(result.adjustedCostFor("Ship")).isEqualToUSD(15_00L)
        assertThat(result.adjustedCostFor("Cheap")).isEqualToUSD(10_00L)
        assertThat(result.adjustedCostFor("Pricey")).isEqualToUSD(21_00L)
    }

    @Test
    fun `Shipping margins are adjusted when the next best cost is from the same carrier`() {
        val rates = listOf(
            rate(carrier = "FEDEX", serviceName = "GROUND", cost = 10_00L, adjustedCost = 15_00L),
            // FedEx INTERNATIONAL_ECONOMY skips margin upstream — competes as next-best.
            rate(
                carrier = "FEDEX",
                serviceName = "INTERNATIONAL_ECONOMY",
                cost = 11_00L,
                adjustedCost = 11_00L,
            ),
        )

        val result = adjustLowestNegotiableRate(rates)

        assertThat(result.adjustedCostForService("GROUND")).isEqualToUSD(10_90L)
        assertThat(result.adjustedCostForService("INTERNATIONAL_ECONOMY")).isEqualToUSD(11_00L)
    }

    @Test
    fun `Rates are converted to brand currency before the lowest-negotiable adjustment`() {
        // adjustAndMergeRates upstream produces faireAdjustedCost in the target currency (USD here)
        // while leaving faireNonAdjustedCost in the source currency (EUR). adjustLowestNegotiableRate
        // converts faireNonAdjustedCost to the target before comparing against faireAdjustedCost.
        // Conversion mock: 1 EUR -> 2 USD.
        every { moneyChanger.convert(any<FaireMoney>(), USD) } answers {
            val source = firstArg<FaireMoney>()
            if (source.currencyUnit() == USD) {
                source
            } else {
                moneyOf(source.amountCents!! * 2, USD)
            }
        }
        val rates = listOf(
            mixedCurrencyRate(carrier = "UPS", cost = 5_00L, costCurrency = EUR, adjustedCostUsd = 15_00L),
            mixedCurrencyRate(carrier = "USPS", cost = 6_00L, costCurrency = EUR, adjustedCostUsd = 12_00L),
        )

        val result = adjustLowestNegotiableRate(rates, contextCurrency = USD)

        // After conversion: UPS cost = 10 USD, USPS cost = 12 USD.
        // UPS is the lowest negotiable (cost 10, adjusted 15). USPS has adjusted == cost so not
        // negotiable. Next-best in (10, 15] is USPS @ 12 USD.
        // UPS adjusts to 10 + 0.9 * (12 - 10) = 11.80 USD.
        assertThat(result.adjustedCostFor("UPS")).isEqualToUSD(11_80L)
        assertThat(result.adjustedCostFor("USPS")).isEqualToUSD(12_00L)
    }

    private fun adjustLowestNegotiableRate(
        rates: List<ShippingRateData>,
        contextCurrency: CurrencyUnit = USD,
    ): List<ShippingRateData> {
        return shippingRateAdjuster.adjustLowestNegotiableRate(
            orderContext = orderShippingContext(contextCurrency),
            rates = rates,
            recordAdjustment = false,
            shipmentPricingPolicyType = USER_FUNDED_SHIPPING_PRICING_POLICY,
        )
    }

    private fun rate(
        carrier: String,
        cost: Long,
        adjustedCost: Long,
        serviceName: String = "$carrier-service",
        currency: CurrencyUnit = USD,
    ): ShippingRateData {
        return shippingRateData(
            carrier = carrier,
            serviceName = serviceName,
            faireNonAdjustedCost = moneyOf(cost, currency),
            faireAdjustedCost = moneyOf(adjustedCost, currency),
        )
    }

    private fun mixedCurrencyRate(
        carrier: String,
        cost: Long,
        costCurrency: CurrencyUnit,
        adjustedCostUsd: Long,
        serviceName: String = "$carrier-service",
    ): ShippingRateData {
        return shippingRateData(
            carrier = carrier,
            serviceName = serviceName,
            faireNonAdjustedCost = moneyOf(cost, costCurrency),
            faireAdjustedCost = moneyOf(adjustedCostUsd, USD),
        )
    }

    private fun shippingRateData(
        carrier: String,
        serviceName: String,
        faireNonAdjustedCost: FaireMoney,
        faireAdjustedCost: FaireMoney,
    ): ShippingRateData {
        return ShippingRateData(
            faireNonAdjustedCost = faireNonAdjustedCost,
            faireAdjustedCostWithUserFundedShippingPricingPolicy = faireAdjustedCost,
            listCost = faireAdjustedCost,
            retailCost = null,
            faireNonAdjustedUnInflatedCost = faireNonAdjustedCost,
            apiVendor = ShippingApiVendor.EASYPOST,
            apiVendorOrderId = "order_id",
            apiVendorParcelId = "shipment_$carrier",
            apiVendorRateId = "rate_$carrier",
            serviceName = serviceName,
            carrierName = carrier,
            carrierAccountId = "",
            shippingDuration = null,
            deliveryDays = null,
        )
    }

    private fun orderShippingContext(currency: CurrencyUnit): OrderShippingContext {
        return OrderShippingContext(
            externalReference = "ext_ref",
            currency = currency,
            shipperInformation = ShipmentPurchaserInformation(userIdentifier = "b_test"),
            receiverInformation = ShipmentReceiverInformation(
                userIdentifier = "r_test",
                emailAddress = null,
            ),
        )
    }

    private fun List<ShippingRateData>.adjustedCostFor(carrier: String): FaireMoney? {
        return single { it.carrierName == carrier }.faireAdjustedCostWithUserFundedShippingPricingPolicy
    }

    private fun List<ShippingRateData>.adjustedCostForService(serviceName: String): FaireMoney? {
        return single { it.serviceName == serviceName }.faireAdjustedCostWithUserFundedShippingPricingPolicy
    }
}
