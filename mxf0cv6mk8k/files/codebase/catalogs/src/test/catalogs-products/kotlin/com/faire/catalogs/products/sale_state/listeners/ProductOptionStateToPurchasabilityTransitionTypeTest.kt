package com.faire.catalogs.products.sale_state.listeners

import com.faire.catalogs.products.sale_state.listeners.service.ProductOptionStateToPurchasabilityTransitionType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product.State
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class ProductOptionStateToPurchasabilityTransitionTypeTest {

    @Test
    fun `FOR_SALE to SALES_PAUSED becomes unpurchasable`() {
        assertThat(ProductOptionStateToPurchasabilityTransitionType.of(State.FOR_SALE, State.SALES_PAUSED))
            .isEqualTo(ProductOptionStateToPurchasabilityTransitionType.BECAME_UNPURCHASABLE)
    }

    @Test
    fun `FOR_SALE to NOT_FOR_SALE becomes unpurchasable`() {
        assertThat(ProductOptionStateToPurchasabilityTransitionType.of(State.FOR_SALE, State.NOT_FOR_SALE))
            .isEqualTo(ProductOptionStateToPurchasabilityTransitionType.BECAME_UNPURCHASABLE)
    }

    @Test
    fun `SALES_PAUSED to FOR_SALE becomes purchasable`() {
        assertThat(ProductOptionStateToPurchasabilityTransitionType.of(State.SALES_PAUSED, State.FOR_SALE))
            .isEqualTo(ProductOptionStateToPurchasabilityTransitionType.BECAME_PURCHASABLE)
    }

    @Test
    fun `NOT_FOR_SALE to FOR_SALE becomes purchasable`() {
        assertThat(ProductOptionStateToPurchasabilityTransitionType.of(State.NOT_FOR_SALE, State.FOR_SALE))
            .isEqualTo(ProductOptionStateToPurchasabilityTransitionType.BECAME_PURCHASABLE)
    }

    @Test
    fun `SALES_PAUSED to NOT_FOR_SALE is unmonitored`() {
        assertThat(ProductOptionStateToPurchasabilityTransitionType.of(State.SALES_PAUSED, State.NOT_FOR_SALE))
            .isEqualTo(ProductOptionStateToPurchasabilityTransitionType.UNMONITORED_TRANSITION)
    }

    @Test
    fun `NOT_FOR_SALE to SALES_PAUSED is unmonitored`() {
        assertThat(ProductOptionStateToPurchasabilityTransitionType.of(State.NOT_FOR_SALE, State.SALES_PAUSED))
            .isEqualTo(ProductOptionStateToPurchasabilityTransitionType.UNMONITORED_TRANSITION)
    }

    @Test
    fun `transitions into or out of DELETED are unmonitored`() {
        assertThat(ProductOptionStateToPurchasabilityTransitionType.of(State.FOR_SALE, State.DELETED))
            .isEqualTo(ProductOptionStateToPurchasabilityTransitionType.UNMONITORED_TRANSITION)
        assertThat(ProductOptionStateToPurchasabilityTransitionType.of(State.SALES_PAUSED, State.DELETED))
            .isEqualTo(ProductOptionStateToPurchasabilityTransitionType.UNMONITORED_TRANSITION)
        assertThat(ProductOptionStateToPurchasabilityTransitionType.of(State.NOT_FOR_SALE, State.DELETED))
            .isEqualTo(ProductOptionStateToPurchasabilityTransitionType.UNMONITORED_TRANSITION)
    }

    @Test
    fun `same state on both sides is unmonitored`() {
        assertThat(ProductOptionStateToPurchasabilityTransitionType.of(State.FOR_SALE, State.FOR_SALE))
            .isEqualTo(ProductOptionStateToPurchasabilityTransitionType.UNMONITORED_TRANSITION)
    }
}
