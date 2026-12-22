package com.faire.carts.v2

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class InsiderFreeShippingProgressResolverTest {

    @Test
    fun `shows the static threshold when no shipment is above minimum`() {
        val progress = resolve(orderTotalCents = 250_00L, showStaticThreshold = true)

        assertThat(progress).isEqualTo(InsiderFreeShippingProgress.StaticThreshold)
    }

    @Test
    fun `keeps the static threshold when the order total clears the threshold`() {
        val progress = resolve(orderTotalCents = 350_00L, showStaticThreshold = true)

        assertThat(progress).isEqualTo(InsiderFreeShippingProgress.StaticThreshold)
    }

    @Test
    fun `counts down by the threshold minus the order total`() {
        val progress = resolve(orderTotalCents = 225_00L)

        assertThat(progress).isEqualTo(InsiderFreeShippingProgress.Countdown(moneyOf(75_00L, USD)))
    }

    @Test
    fun `unlocks when the order total reaches the threshold`() {
        val progress = resolve(orderTotalCents = 300_00L)

        assertThat(progress).isEqualTo(InsiderFreeShippingProgress.Unlocked)
    }

    @Test
    fun `unlocks without a threshold even when the static threshold is requested`() {
        val progress = resolve(
            orderTotalCents = 50_00L,
            isUnlockedWithoutThreshold = true,
            showStaticThreshold = true,
        )

        assertThat(progress).isEqualTo(InsiderFreeShippingProgress.Unlocked)
    }

    @Test
    fun `counts down instead of showing the static threshold when the threshold does not apply`() {
        val progress = resolve(
            orderTotalCents = 100_00L,
            appliesThreshold = false,
            showStaticThreshold = true,
        )

        assertThat(progress).isEqualTo(InsiderFreeShippingProgress.Countdown(moneyOf(200_00L, USD)))
    }

    private fun resolve(
        orderTotalCents: Long,
        appliesThreshold: Boolean = true,
        isUnlockedWithoutThreshold: Boolean = false,
        showStaticThreshold: Boolean = false,
    ): InsiderFreeShippingProgress {
        return InsiderFreeShippingProgressResolver.resolve(
            threshold = moneyOf(300_00L, USD),
            orderTotal = moneyOf(orderTotalCents, USD),
            appliesThreshold = appliesThreshold,
            isUnlockedWithoutThreshold = isUnlockedWithoutThreshold,
            showStaticThreshold = showStaticThreshold,
        )
    }
}
