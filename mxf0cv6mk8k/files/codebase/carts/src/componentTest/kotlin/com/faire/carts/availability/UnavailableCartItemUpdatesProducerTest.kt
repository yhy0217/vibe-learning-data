package com.faire.carts.availability

import com.faire.carts.availability.CartItemAvailabilityRules.UnavailableReason
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.env.FakeEnvModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.enrichment.products.producers.BackInStockUserSubscriptionTileStatus
import com.faire.enrichment.products.producers.BackInStockUserSubscriptionTileStatus.CAN_SUBSCRIBE_ON_TILE
import com.faire.enrichment.products.producers.BackInStockUserSubscriptionTileStatus.INELIGIBLE
import com.faire.enrichment.products.producers.BackInStockUserSubscriptionTileStatus.SUBSCRIBED
import com.faire.localization.NoopStringTranslatorModule
import com.faire.proto.carts.CartItemV2
import com.faire.proto.carts.CartItemV2.CartItemUpdate
import com.faire.proto.carts.CartItemV2.CartItemUpdate.CartItemUpdateCtaType.SUBSCRIBED_TO_NOTIFICATIONS
import com.faire.proto.carts.CartItemV2.CartItemUpdate.CartItemUpdateCtaType.SUBSCRIBE_TO_NOTIFICATIONS
import com.faire.proto.carts.CartItemV2.CartItemUpdate.CartItemUpdateResolutionType.ITEM_REMOVED
import com.faire.proto.data.CartItemIssue
import com.faire.settings.DefaultSettingsModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class UnavailableCartItemUpdatesProducerTest {

    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeEnvModule)
            install(NoopStringTranslatorModule)
            install(DefaultSettingsModule())
        }
    }

    @Inject
    private lateinit var producer: UnavailableCartItemUpdatesProducer

    private val productToken = Token.generate<PRODUCT>()
    private val productOptionToken = Token.generate<PRODUCT_OPTION>()
    private val cartItemToken = Token.generate<CART_ITEM>()

    @Test
    fun `no detections produces no updates`() {
        val result = produce(reasons = mapOf())

        assertThat(result).isEmpty()
    }

    @Test
    fun `detected OOS item becomes an ITEM_REMOVED update with PRODUCT_OUT_OF_STOCK reason`() {
        val result = produce()

        val update = result.getValue(cartItemToken)
        assertThat(update.reason).isEqualTo(CartItemIssue.Reason.PRODUCT_OUT_OF_STOCK)
        assertThat(update.resolutionType).isEqualTo(ITEM_REMOVED)
    }

    @Test
    fun `subscribe CTA when user is eligible to subscribe`() {
        val result = produce(
            backInStock = mapOf(productToken to CAN_SUBSCRIBE_ON_TILE),
        )

        assertThat(result.getValue(cartItemToken).cta).isEqualTo(SUBSCRIBE_TO_NOTIFICATIONS)
    }

    @Test
    fun `subscribed CTA when user is already subscribed`() {
        val result = produce(
            backInStock = mapOf(productToken to SUBSCRIBED),
        )

        assertThat(result.getValue(cartItemToken).cta).isEqualTo(SUBSCRIBED_TO_NOTIFICATIONS)
    }

    @Test
    fun `no CTA when ineligible`() {
        val result = produce(
            backInStock = mapOf(productToken to INELIGIBLE),
        )

        assertThat(result.getValue(cartItemToken).cta).isNull()
    }

    private fun cartItem(
        token: Token<CART_ITEM> = cartItemToken,
        pToken: Token<PRODUCT> = productToken,
        poToken: Token<PRODUCT_OPTION> = productOptionToken,
    ): CartItemV2 = CartItemV2(
        token = token.id,
        productToken = pToken.id,
        productOptionToken = poToken.id,
    )

    private fun produce(
        cartItems: List<CartItemV2> = listOf(cartItem()),
        reasons: Map<Token<CART_ITEM>, UnavailableReason> = mapOf(cartItemToken to UnavailableReason.OUT_OF_STOCK),
        backInStock: Map<Token<PRODUCT>, BackInStockUserSubscriptionTileStatus> = mapOf(),
    ): Map<Token<CART_ITEM>, CartItemUpdate> {
        return producer.produces(
            cartItems = cartItems,
            unavailableCartItemReasons = reasons,
            backInStockNotificationStatusByProductToken = backInStock,
        )
    }
}
