package com.faire.carts.v2.checkout_summary.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.orders.CalculatedOrder
import com.faire.proto.data.MessagingBannerComponent.MessagingBannerVariant
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CHECKOUT)
internal class CheckoutSummaryZeroOrderBannerProducerTest {

    private val zeroOrderCopyResolver = mockk<CheckoutSummaryZeroOrderCopyResolver>()
    private val calculatedOrder = mockk<CalculatedOrder>()

    @Test
    fun `builds an info banner from title and text`() {
        every { zeroOrderCopyResolver.resolve(calculatedOrder, mapOf()) } returns
            ZeroOrderCopy(text = "Payment information is required.", title = "You won’t be charged for this order.")

        val banner = CheckoutSummaryZeroOrderBannerProducer(zeroOrderCopyResolver).produce(calculatedOrder, mapOf())!!

        assertThat(banner.variant).isEqualTo(MessagingBannerVariant.INFO)
        assertThat(banner.label).isEqualTo("You won’t be charged for this order.")
        assertThat(banner.descriptionRichText?.segments?.single()?.content).isEqualTo("Payment information is required.")
        assertThat(banner.description?.slateTextSegments).hasSize(1)
    }

    @Test
    fun `builds a description-only banner when there is no title`() {
        every { zeroOrderCopyResolver.resolve(calculatedOrder, mapOf()) } returns
            ZeroOrderCopy(text = "Shipping costs will be charged.")

        val banner = CheckoutSummaryZeroOrderBannerProducer(zeroOrderCopyResolver).produce(calculatedOrder, mapOf())!!

        assertThat(banner.label).isNull()
        assertThat(banner.descriptionRichText?.segments?.single()?.content).isEqualTo("Shipping costs will be charged.")
    }
}
