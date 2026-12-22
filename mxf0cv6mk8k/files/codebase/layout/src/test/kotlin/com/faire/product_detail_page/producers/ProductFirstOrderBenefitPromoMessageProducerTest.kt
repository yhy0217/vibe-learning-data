package com.faire.product_detail_page.producers

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.localization.StringTranslator
import com.faire.proto.data.FreeShippingReason
import com.faire.proto.data.FreeShippingStatusResponse.FreeShippingStatus
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.Retailer
import com.faire.retailers.free_shipping.FirstOrderFreeShippingRule
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductFirstOrderBenefitPromoMessageProducerTest {

    private val stringTranslator = mockk<StringTranslator>()
    private val firstOrderFreeShippingRule = mockk<FirstOrderFreeShippingRule>()
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()

    private val producer = ProductFirstOrderBenefitPromoMessageProducer(
        stringTranslator = stringTranslator,
        firstOrderFreeShippingRule = firstOrderFreeShippingRule,
        requestInformationProvider = requestInformationProvider,
    )

    init {
        every { stringTranslator.get("pdp_page.first_order_free_shipping_banner.title") } returns "Free shipping"
        every {
            stringTranslator.get("pdp_page.first_order_free_shipping_banner.description")
        } returns "On your first order"
        stubMobileApp(isMobileApp = false)
        stubFreeShippingReason(FreeShippingReason.FIRST_ORDER_FREE_SHIPPING)
    }

    @Test
    fun `produces the banner when the rule reports first-order free shipping`() {
        val message = producer.produces(retailer = retailer)

        assertThat(message?.type).isEqualTo(InformationMessage.Type.FIRST_ORDER_PROMO)
        assertThat(message?.style).isEqualTo(InformationMessage.Style.PROMO)
        assertThat(message?.title).isEqualTo("Free shipping")
        assertThat(message?.text).isEqualTo("On your first order")
        assertThat(message?.position).isEqualTo(InformationMessage.Position.BOTTOM)
    }

    @Test
    fun `produces nothing when there is no retailer`() {
        assertThat(producer.produces(retailer = null)).isNull()
    }

    @Test
    fun `produces nothing on a mobile app request`() {
        stubMobileApp(isMobileApp = true)

        assertThat(producer.produces(retailer = retailer)).isNull()
    }

    @Test
    fun `produces nothing when the rule reports no free shipping status`() {
        every { firstOrderFreeShippingRule.validate(any()) } returns null

        assertThat(producer.produces(retailer = retailer)).isNull()
    }

    @Test
    fun `produces nothing when the rule reports a free shipping reason other than first order`() {
        stubFreeShippingReason(FreeShippingReason.FIRST_APP_ORDER_FREE_SHIPPING)

        assertThat(producer.produces(retailer = retailer)).isNull()
    }

    private fun stubFreeShippingReason(reason: FreeShippingReason) {
        every { firstOrderFreeShippingRule.validate(any()) } returns FreeShippingStatus(reason = reason)
    }

    private fun stubMobileApp(isMobileApp: Boolean) {
        every { requestInformationProvider.getIfInScope() } returns
            mockk<RequestInformation>(relaxed = true) { every { this@mockk.isMobileApp } returns isMobileApp }
    }

    private val retailer = Retailer(
        token = "r_test_retailer",
        createdAt = 1_600_000_000_000L,
        country = "US",
        currency = "USD",
        firstOrderFreeShippingEnabled = true,
    )
}
