package com.faire.product_purchasability

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product_purchasability.OosToPreorderBannerResetEvaluator.shouldReset
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.Product.State.NOT_FOR_SALE
import com.faire.proto.data.Product.State.SALES_PAUSED
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class OosToPreorderBannerResetEvaluatorTest {
    @Test
    fun `resets when option transitions from FOR_SALE to SALES_PAUSED`() {
        assertThat(shouldReset(oldState = FOR_SALE, newState = SALES_PAUSED)).isTrue()
    }

    @Test
    fun `does not reset when state stays FOR_SALE`() {
        assertThat(shouldReset(oldState = FOR_SALE, newState = FOR_SALE)).isFalse()
    }

    @Test
    fun `does not reset when transitioning from FOR_SALE to NOT_FOR_SALE`() {
        assertThat(shouldReset(oldState = FOR_SALE, newState = NOT_FOR_SALE)).isFalse()
    }

    @Test
    fun `does not reset when transitioning from SALES_PAUSED back to FOR_SALE`() {
        assertThat(shouldReset(oldState = SALES_PAUSED, newState = FOR_SALE)).isFalse()
    }

    @Test
    fun `does not reset when the old state is missing`() {
        assertThat(shouldReset(oldState = null, newState = SALES_PAUSED)).isFalse()
    }

    @Test
    fun `does not reset when the new state is missing`() {
        assertThat(shouldReset(oldState = FOR_SALE, newState = null)).isFalse()
    }
}
