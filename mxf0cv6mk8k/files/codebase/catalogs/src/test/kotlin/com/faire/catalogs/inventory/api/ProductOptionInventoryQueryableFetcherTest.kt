package com.faire.catalogs.inventory.api

import com.faire.catalogs.inventory.api.ProductOptionInventoryQueryableFetcher.Companion.resolveEffectiveLifecycleState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.GetOptionInventoriesRequest.State
import com.faire.proto.data.GetOptionInventoriesRequest.State.AVAILABILITY_IN_STOCK
import com.faire.proto.data.GetOptionInventoriesRequest.State.AVAILABILITY_OUT_OF_STOCK
import com.faire.proto.data.GetOptionInventoriesRequest.State.ORDERABILITY_PREORDER
import com.faire.proto.data.GetOptionInventoriesRequest.State.OUT_OF_STOCK
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

@TagProductArea(ProductArea.INVENTORY)
internal class ProductOptionInventoryQueryableFetcherTest {
    @ParameterizedTest
    @EnumSource(State::class)
    fun `resolveEffectiveLifecycleState pins only the availability-style tabs to published`(state: State) {
        val expected = when (state) {
            AVAILABILITY_IN_STOCK, AVAILABILITY_OUT_OF_STOCK, ORDERABILITY_PREORDER, OUT_OF_STOCK -> PUBLISHED
            else -> null
        }

        assertThat(resolve(state)).isEqualTo(expected)
    }

    @Test
    fun `resolveEffectiveLifecycleState leaves the all tab unconstrained`() {
        assertThat(resolve(state = null)).isNull()
    }

    @ParameterizedTest
    @EnumSource(State::class)
    fun `resolveEffectiveLifecycleState prefers the requested value over the tab default`(state: State) {
        assertThat(resolve(state, requestedEffectiveLifecycleState = DRAFT)).isEqualTo(DRAFT)
        assertThat(resolve(state, requestedEffectiveLifecycleState = DRAFT, optionLifecycleStates = setOf(DRAFT)))
            .isEqualTo(DRAFT)
    }

    @Test
    fun `resolveEffectiveLifecycleState honours the unpublished tab request shape`() {
        assertThat(resolve(state = null, requestedEffectiveLifecycleState = UNPUBLISHED)).isEqualTo(UNPUBLISHED)
    }

    @ParameterizedTest
    @EnumSource(State::class)
    fun `resolveEffectiveLifecycleState yields the pin when option lifecycle states reach outside brand inventory`(
        state: State,
    ) {
        assertThat(resolve(state, optionLifecycleStates = setOf(DRAFT))).isNull()
        assertThat(resolve(state, optionLifecycleStates = setOf(DRAFT, PUBLISHED))).isNull()
        assertThat(resolve(state, optionLifecycleStates = setOf(SOFT_DELETED))).isNull()
    }

    @ParameterizedTest
    @EnumSource(State::class)
    fun `resolveEffectiveLifecycleState keeps the pin for option lifecycle states inside brand inventory`(
        state: State,
    ) {
        val expected = when (state) {
            AVAILABILITY_IN_STOCK, AVAILABILITY_OUT_OF_STOCK, ORDERABILITY_PREORDER, OUT_OF_STOCK -> PUBLISHED
            else -> null
        }

        assertThat(resolve(state, optionLifecycleStates = setOf(PUBLISHED, UNPUBLISHED))).isEqualTo(expected)
        assertThat(resolve(state, optionLifecycleStates = setOf(PUBLISHED))).isEqualTo(expected)
        assertThat(resolve(state, optionLifecycleStates = setOf(UNPUBLISHED))).isEqualTo(expected)
        assertThat(resolve(state, optionLifecycleStates = setOf())).isEqualTo(expected)
    }

    private fun resolve(
        state: State?,
        requestedEffectiveLifecycleState: LifecycleState? = null,
        optionLifecycleStates: Set<LifecycleState>? = null,
    ): LifecycleState? = resolveEffectiveLifecycleState(
        state = state,
        requestedEffectiveLifecycleState = requestedEffectiveLifecycleState,
        optionLifecycleStates = optionLifecycleStates,
    )
}
