package com.faire.product.wire.response_filters

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class RealProductPageMiniShopWireFilterDisablerTest {
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>()

    private val disabler = RealProductPageMiniShopWireFilterDisabler(
        actionScopedRequestInformation = actionScopedRequestInformation,
    )

    @Test
    fun `returns false when not in an action scope`() {
        every { actionScopedRequestInformation.getIfInScope() } returns null

        assertThat(disabler.shouldDisableWireFilters()).isFalse()
    }

    @ParameterizedTest
    @ValueSource(strings = ["/", "/api/another-endpoint"])
    fun `returns false for non mini-shop paths`(encodedPath: String) {
        stubEncodedPath(encodedPath)

        assertThat(disabler.shouldDisableWireFilters()).isFalse()
    }

    @Test
    fun `returns true for more-from-brand path`() {
        stubEncodedPath("/api/v2/product/p_123/more-from-brand")

        assertThat(disabler.shouldDisableWireFilters()).isTrue()
    }

    private fun stubEncodedPath(encodedPath: String) {
        every { actionScopedRequestInformation.getIfInScope() } returns mockk {
            every { this@mockk.encodedPath } returns encodedPath
        }
    }
}
