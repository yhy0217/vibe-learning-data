package com.faire.carts.producers

import com.faire.carts.CartRetailerFixture
import com.faire.carts.actions.PromoHighlighter
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InformationMessage.Type.INSIDER_UPSELL
import com.faire.proto.data.InsiderLabel
import com.faire.shipments.faireFundedGuaranteedShipping.FaireFundedGuaranteedShippingEligibilityChecker
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class AugmentedBrandCartV2ProducerTest {
    private val promoHighlighter = mockk<PromoHighlighter>()
    private val faireFundedGuaranteedShippingEligibilityChecker =
        mockk<FaireFundedGuaranteedShippingEligibilityChecker>()
    private val producer = AugmentedBrandCartV2Producer(
        promoHighlighter = promoHighlighter,
        faireFundedGuaranteedShippingEligibilityChecker = faireFundedGuaranteedShippingEligibilityChecker,
    )

    private val cartRetailer = CartRetailerFixture.create()
    private val brandToken = Token.generate<BRAND>()
    private val insiderMessage = InformationMessage(
        label = "Free shipping unlocked",
        text = "Free shipping with Insider",
        type = INSIDER_UPSELL,
    )
    private val insiderMessaging = InsiderMessagingData(
        belowCheckInsiderInformationMessage = insiderMessage,
        generalInsiderInformationMessages = listOf(insiderMessage),
        statusBadge = insiderMessage,
        insiderBenefits = null,
    )

    @BeforeEach
    fun setUp() {
        every { promoHighlighter.highlight(any()) } answers { firstArg() }
        every {
            faireFundedGuaranteedShippingEligibilityChecker
                .isRetailerOnFlatRateFaireFundedGuaranteedShipping(cartRetailer.token)
        } returns false
    }

    @Test
    fun `produces preserves Insider label when retailer is not on flat-rate Faire funded guaranteed shipping`() {
        val result = produce().single()

        assertThat(result.insiderLabel).isEqualTo(InsiderLabel(text = "Free shipping unlocked"))
    }

    @Test
    fun `produces suppresses Insider shipping messaging when retailer is on flat-rate Faire funded guaranteed shipping`() {
        every {
            faireFundedGuaranteedShippingEligibilityChecker
                .isRetailerOnFlatRateFaireFundedGuaranteedShipping(cartRetailer.token)
        } returns true

        val result = produce().single()

        with(result) {
            assertThat(insiderLabel).isNull()
            assertThat(insiderInformationMessage).isNull()
            assertThat(insiderInformationMessages).isEmpty()
        }
    }

    private fun produce(): List<BrandCartV2> {
        return producer.produces(
            cartRetailer = cartRetailer,
            brandCarts = listOf(BrandCartV2(brandToken = brandToken.id)),
            insiderMessagingByBrand = mapOf(brandToken to insiderMessaging),
            isEligibleForInsiderTracking = false,
            hasInsiderWaivedThresholdOffer = false,
        )
    }
}
