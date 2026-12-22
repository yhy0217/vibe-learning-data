package com.faire.shipments.service

import com.faire.common.bpsToRate
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.money.MoneyChanger
import com.faire.persistence.Transactor
import com.faire.proto.data.CurrencyConversionRate
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ShipmentPricingPolicyType.USER_FUNDED_SHIPPING_PRICING_POLICY
import com.faire.proto.data.ShippingApiVendor
import com.faire.proto.shipping.Parcel
import com.faire.settings.Settings
import com.faire.shipments.DbShipWithFaireMarginDiscount
import com.faire.shipments.shipping_rates.data.ShippableParcel
import com.faire.shipments.shipping_rates.data.ShippingRateOrder
import com.faire.shipments.shipping_rates.data.ShippingRateResultData.ShippingRateData
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class ShippingRateAdjusterCurrencyConversionTest {
    private val moneyChanger: MoneyChanger = mockk()
    private val settings: Settings = mockk()
    private val dbShipWithFaireMarginDiscountFactory: DbShipWithFaireMarginDiscount.Factory = mockk()
    private val transactor: Transactor = mockk {
        every { callReplicaReadOnly<Double?>(any()) } returns null
    }

    private val shippingRateAdjuster = RealShippingRateAdjuster(
        moneyChanger = moneyChanger,
        dbShipWithFaireMarginDiscountFactory = dbShipWithFaireMarginDiscountFactory,
        transactor = transactor,
        settings = settings,
    )

    @Test
    fun `adjustRatesForOrder converts cost using historical rate when currencyConversionDateTime is provided`() {
        val conversionDateTime = DateTime.parse("2025-01-15T12:00:00Z")
        val eurRate = moneyOf(1000, EUR)
        val historicalRate = CurrencyConversionRate(
            fromCurrency = EUR.code,
            toCurrency = USD.code,
            rate = 1.1,
        )
        val convertedCost = moneyOf(1100, USD)
        every { moneyChanger.getHistoricalRate(EUR, USD, conversionDateTime) } returns historicalRate
        every { moneyChanger.convertWithRate(eurRate, historicalRate) } returns convertedCost

        val result = shippingRateAdjuster.adjustRatesForOrder(
            brandToken = "b_test".toToken(),
            order = shippingRateOrder(eurRate),
            currencyUnit = USD,
            currencyConversionDateTime = conversionDateTime,
            shipmentPricingPolicyType = USER_FUNDED_SHIPPING_PRICING_POLICY,
            userFundedShippingMarginBps = 70_00L.bpsToRate(),
        )

        val adjustedCost = result.shippableParcels.single()
            .selectedRate.faireAdjustedCostWithUserFundedShippingPricingPolicy

        // USPS uses rate without margin adjustment, so the cost should just be the EUR cost
        // converted to USD at the historical rate of 1.1: 10.00 EUR * 1.1 = 11.00 USD
        assertThat(adjustedCost).isEqualTo(convertedCost)
    }

    @Test
    fun `adjustRatesForOrder falls back to current rate when no historical rate exists`() {
        val conversionDateTime = DateTime.parse("2025-01-15T12:00:00Z")
        val eurRate = moneyOf(1000, EUR)
        val convertedCost = moneyOf(1200, USD)
        every { moneyChanger.getHistoricalRate(EUR, USD, conversionDateTime) } returns null
        every { moneyChanger.convert(eurRate, USD) } returns convertedCost

        val result = shippingRateAdjuster.adjustRatesForOrder(
            brandToken = "b_test".toToken(),
            order = shippingRateOrder(eurRate),
            currencyUnit = USD,
            currencyConversionDateTime = conversionDateTime,
            shipmentPricingPolicyType = USER_FUNDED_SHIPPING_PRICING_POLICY,
            userFundedShippingMarginBps = 70_00L.bpsToRate(),
        )

        val adjustedCost = result.shippableParcels.single()
            .selectedRate.faireAdjustedCostWithUserFundedShippingPricingPolicy

        // USPS uses rate without margin, so cost is just EUR converted to USD at current rate 1.2:
        // 10.00 EUR * 1.2 = 12.00 USD
        assertThat(adjustedCost).isEqualTo(convertedCost)
    }

    private fun shippingRateOrder(faireNonAdjustedCost: FaireMoney): ShippingRateOrder {
        val shippingRateData = ShippingRateData(
            faireNonAdjustedCost = faireNonAdjustedCost,
            faireAdjustedCostWithUserFundedShippingPricingPolicy = null,
            listCost = null,
            retailCost = null,
            faireNonAdjustedUnInflatedCost = faireNonAdjustedCost,
            apiVendor = ShippingApiVendor.EASYPOST,
            apiVendorOrderId = "order_id",
            apiVendorParcelId = "shipment_id",
            apiVendorRateId = "rate_id",
            serviceName = "USPS_PRIORITY",
            carrierName = "USPS",
            carrierAccountId = "",
            shippingDuration = null,
            deliveryDays = null,
        )
        return ShippingRateOrder(
            apiVendor = ShippingApiVendor.EASYPOST,
            apiVendorOrderId = "",
            carrier = "USPS",
            service = "USPS_PRIORITY",
            shippableParcels = listOf(
                ShippableParcel(
                    parcel = Parcel(),
                    selectedRate = shippingRateData,
                    trackingCode = "",
                    shippingLabelUrl = "",
                    commercialInvoiceUrl = null,
                    signatureCost = null,
                    reference = null,
                    easyPostShipment = null,
                ),
            ),
            shippingAndHandlingCost = null,
            options = mapOf(),
        )
    }
}
