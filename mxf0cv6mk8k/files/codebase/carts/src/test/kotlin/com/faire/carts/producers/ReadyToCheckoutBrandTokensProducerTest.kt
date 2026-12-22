package com.faire.carts.producers

import com.faire.carts.BrandCartFixture
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.AboveMaximum
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.BelowMinimum
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.BlockedExclusivity
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.BrandInactive
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.BusinessUseBuyerRestricted
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.NeedsReview
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.NotApplicable
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.OnVacation
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.PlatformRestricted
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.RegionRestricted
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.proto.carts.BrandCart
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.CartItem
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class ReadyToCheckoutBrandTokensProducerTest {
    private val producer = ReadyToCheckoutBrandTokensProducer()
    private val brandToken = Token.generate<BRAND>()

    @Test
    fun `includes an active brand cart with items and no blocking reason`() {
        val brandCart = createBrandCart()

        assertThat(produce(brandCart, NotApplicable)).containsExactly(brandToken)
    }

    @Test
    fun `excludes a brand cart for every blocking reason`() {
        val blockingReasons = listOf(
            NeedsReview,
            BrandInactive,
            BlockedExclusivity,
            RegionRestricted,
            PlatformRestricted,
            BusinessUseBuyerRestricted,
            OnVacation(DateTime(1700000000000L)),
            BelowMinimum(brandToken = brandToken, isFaireSourceBrand = false, isFaireSourceRetailer = false),
            AboveMaximum(moneyOf(100_00, CurrencyUnit.USD)),
        )

        for (reason in blockingReasons) {
            assertThat(produce(createBrandCart(), reason)).describedAs(reason.toString()).isEmpty()
        }
    }

    @Test
    fun `excludes a brand cart that is saved for later`() {
        val brandCart = createBrandCart(state = BrandCart.State.SAVED_FOR_LATER)

        assertThat(produce(brandCart, NotApplicable)).isEmpty()
    }

    @Test
    fun `excludes a brand cart without items`() {
        val brandCart = createBrandCart(items = listOf())

        assertThat(produce(brandCart, NotApplicable)).isEmpty()
    }

    @Test
    fun `excludes a brand cart with no blocked reason computed`() {
        val brandCart = createBrandCart()

        val result = producer.produces(listOf(brandCart), mapOf()).brandTokens

        assertThat(result).isEmpty()
    }

    private fun createBrandCart(
        state: BrandCart.State = BrandCart.State.ACTIVE,
        items: List<CartItem> = listOf(CartItem()),
    ): BrandCart {
        return BrandCartFixture.create(brandToken = brandToken, state = state, items = items)
    }

    private fun produce(brandCart: BrandCart, reason: CheckoutBlockedReason): Set<Token<BRAND>> {
        val brandCartToken = brandCart.token!!.toToken<BRAND_CART>()
        return producer.produces(listOf(brandCart), mapOf(brandCartToken to reason)).brandTokens
    }
}
