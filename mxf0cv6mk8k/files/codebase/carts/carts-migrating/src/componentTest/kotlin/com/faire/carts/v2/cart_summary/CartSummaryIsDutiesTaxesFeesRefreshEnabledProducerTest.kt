package com.faire.carts.v2.cart_summary

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.carts.LoadStrategy
import com.faire.test.FaireTestRule
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.DUTIES)
internal class CartSummaryIsDutiesTaxesFeesRefreshEnabledProducerTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder().build()

    private val producer = CartSummaryIsDutiesTaxesFeesRefreshEnabledProducer()

    @Test
    fun `returns false when load strategy is not FULL`() {
        assertThat(producer.produce(loadStrategy = null)).isFalse()
        assertThat(producer.produce(loadStrategy = LoadStrategy.PRELOAD)).isFalse()
        assertThat(producer.produce(loadStrategy = LoadStrategy.LOAD_STRATEGY_UNKNOWN))
            .isFalse()
    }

    @Test
    fun `returns true when load strategy is FULL`() {
        assertThat(producer.produce(loadStrategy = LoadStrategy.FULL)).isTrue()
    }
}
