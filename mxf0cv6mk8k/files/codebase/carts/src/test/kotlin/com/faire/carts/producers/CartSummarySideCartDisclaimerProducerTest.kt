package com.faire.carts.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.CartDisclaimerCandidate
import com.faire.proto.data.CartDisclaimerCandidate.Provider.DISCOVERY_TERMS
import com.faire.proto.data.CartDisclaimerCandidate.Provider.FAIRE_PAY
import com.faire.proto.data.CartDisclaimerResult
import com.faire.proto.data.Disclaimer
import com.faire.proto.data.ProtoOrderResult
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CartSummarySideCartDisclaimerProducerTest {
    private val producer = CartSummarySideCartDisclaimerProducer()
    private val fairePayDisclaimer = Disclaimer(type = Disclaimer.Type.FAIRE_PAY_UPSELL)
    private val discoveryTermsDisclaimer = Disclaimer(type = Disclaimer.Type.DISCOVERY_NET_90_BRAND_SIDE_CART_UPSELL)
    private val cartDisclaimers = CartDisclaimerResult(
        candidates = listOf(
            CartDisclaimerCandidate(disclaimer = fairePayDisclaimer, provider = FAIRE_PAY),
            CartDisclaimerCandidate(disclaimer = discoveryTermsDisclaimer, provider = DISCOVERY_TERMS),
        ),
    )

    @Test
    fun `renders the highest-priority candidate on a side cart`() {
        val disclaimer = producer.produce(ProtoOrderResult(cartDisclaimers = cartDisclaimers), isSideCart = true)

        assertThat(disclaimer).isEqualTo(fairePayDisclaimer)
    }

    @Test
    fun `renders nothing outside the side cart`() {
        val disclaimer = producer.produce(ProtoOrderResult(cartDisclaimers = cartDisclaimers), isSideCart = false)

        assertThat(disclaimer).isNull()
    }

    @Test
    fun `renders nothing when the calculator returns no disclaimers`() {
        val disclaimer = producer.produce(ProtoOrderResult(), isSideCart = true)

        assertThat(disclaimer).isNull()
    }

    @Test
    fun `renders nothing when the calculator returns no candidates`() {
        val disclaimer = producer.produce(ProtoOrderResult(cartDisclaimers = CartDisclaimerResult()), isSideCart = true)

        assertThat(disclaimer).isNull()
    }

    @Test
    fun `renders nothing when the calculator's disclaimers are degraded`() {
        val degraded = cartDisclaimers.copy(degraded = true)

        val disclaimer = producer.produce(ProtoOrderResult(cartDisclaimers = degraded), isSideCart = true)

        assertThat(disclaimer).isNull()
    }
}
