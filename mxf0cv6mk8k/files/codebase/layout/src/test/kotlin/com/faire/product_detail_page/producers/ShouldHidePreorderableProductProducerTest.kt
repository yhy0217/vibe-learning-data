package com.faire.product_detail_page.producers

import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.search.filters.products.PreorderableProductUtils
import com.faire.search.filters.products.PreorderableProductUtils.PreorderableProductUtilsUser
import io.mockk.every
import io.mockk.mockk
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ShouldHidePreorderableProductProducerTest {

    private val preorderableProductUtils = mockk<PreorderableProductUtils>()
    private val userProvider = mockk<ActionScoped<PreorderableProductUtilsUser>>()
    private val user = mockk<PreorderableProductUtilsUser>()

    private val producer = ShouldHidePreorderableProductProducer(
        preorderableProductUtils = preorderableProductUtils,
        preorderableProductUtilsUserProvider = userProvider,
    )

    private val brandToken = "b_brand".toToken<BRAND>()

    @Test
    fun `produces returns false when the current session can view preorderable products`() {
        stub(canView = true)

        assertThat(producer.produces(brandToken)).isFalse()
    }

    @Test
    fun `produces returns true when the current session cannot view preorderable products`() {
        stub(canView = false)

        assertThat(producer.produces(brandToken)).isTrue()
    }

    private fun stub(canView: Boolean) {
        every { userProvider.get() } returns user
        every {
            preorderableProductUtils.findBrandTokensHidingPreorders(user, listOf(brandToken))
        } returns if (canView) setOf() else setOf(brandToken)
    }
}
