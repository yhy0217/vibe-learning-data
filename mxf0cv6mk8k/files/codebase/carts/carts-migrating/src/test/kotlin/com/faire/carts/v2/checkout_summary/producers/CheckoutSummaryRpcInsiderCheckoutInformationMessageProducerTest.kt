package com.faire.carts.v2.checkout_summary.producers

import com.faire.carts.InsiderCheckoutMessage
import com.faire.carts.InsiderMessageKind
import com.faire.carts.v2.BrandStats
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.orders.CalculatedBrandOrderFixture
import com.faire.orders.CalculatedOrderTestFixtures
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.data.Brand
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.ProtoInsiderCheckoutData
import com.faire.proto.data.ProtoInsiderCheckoutMessage
import com.faire.proto.data.Retailer
import com.faire.shipments.BrandCartAmounts
import com.faire.shipments.FreeShippingReasonAndInfo
import com.faire.shipments.FreeShippingService
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.INSIDER)
internal class CheckoutSummaryRpcInsiderCheckoutInformationMessageProducerTest {
    private val freeShippingService = mockk<FreeShippingService>(relaxed = true)
    private val producer = CheckoutSummaryRpcInsiderCheckoutInformationMessageProducer(freeShippingService)

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val retailer = Retailer(token = retailerToken.id, country = "US", currency = "USD")
    private val brand = Brand(token = brandToken.id)
    private val itemTotal = moneyOf(100_00L, CurrencyUnit.USD)
    private val brandStats = BrandStats(
        brandToken = brandToken,
        brandName = "Test Brand",
        minimumAmount = moneyOf(0L, CurrencyUnit.USD),
        maximumAmount = moneyOf(1000_00L, CurrencyUnit.USD),
        availableToShipTotal = itemTotal,
        itemTotal = itemTotal,
        originalItemTotal = itemTotal,
        amountBelowMinimum = moneyOf(0L, CurrencyUnit.USD),
        amountOverMaximum = moneyOf(0L, CurrencyUnit.USD),
        brandState = BrandCartV2.State.READY_FOR_CHECKOUT,
    )
    private val upsellMessage = InformationMessage(type = InformationMessage.Type.INSIDER_UPSELL)

    @Test
    fun `returns the RPC's candidate message with its kind`() {
        every { freeShippingService.wouldApplyFreeShippingDedup(retailer, brand) } returns false

        assertThat(produce(candidate(ProtoInsiderCheckoutMessage.Kind.ENROLLMENT_UPSELL)))
            .isEqualTo(InsiderCheckoutMessage(upsellMessage, InsiderMessageKind.ENROLLMENT_UPSELL))
    }

    @Test
    fun `drops the RPC's candidate when brand free shipping wins`() {
        every { freeShippingService.wouldApplyFreeShippingDedup(retailer, brand) } returns true
        every {
            freeShippingService.getBulkFreeShippingReasonsForAmounts(retailer, any<Map<Brand, BrandCartAmounts>>())
        } returns mapOf(brandToken to FreeShippingReasonAndInfo(FreeShippingReason.BRAND_DISCOUNT))

        assertThat(produce(candidate(ProtoInsiderCheckoutMessage.Kind.ENROLLMENT_UPSELL))).isNull()
    }

    @Test
    fun `returns no message when the RPC returns no candidate`() {
        assertThat(produce(ProtoInsiderCheckoutData())).isNull()
    }

    private fun candidate(kind: ProtoInsiderCheckoutMessage.Kind): ProtoInsiderCheckoutData {
        return ProtoInsiderCheckoutData(
            insiderCheckoutMessage = ProtoInsiderCheckoutMessage(message = upsellMessage, kind = kind),
        )
    }

    private fun produce(insiderCheckoutData: ProtoInsiderCheckoutData): InsiderCheckoutMessage? {
        return producer.produce(
            insiderCheckoutData = insiderCheckoutData,
            retailer = retailer,
            brands = mapOf(brandToken to brand),
            brandStats = mapOf(brandToken to brandStats),
            calculatedOrder = CalculatedOrderTestFixtures.calculatedOrderWithSubtotals(
                retailerToken = retailerToken,
                displayCurrency = CurrencyUnit.USD,
                brands = mapOf(brandToken to CalculatedBrandOrderFixture(subtotal = itemTotal)),
            ),
        )
    }
}
