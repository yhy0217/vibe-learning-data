package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.ProductCustomizationOrder.encodeCustomizationOrder
import com.faire.layout.persistence.ProductCustomizationOrder.sortByCustomizationOrder
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val FIRST: Token<PRODUCT_CUSTOMIZATION> = "pcus_aaaaaaaaaa".toToken()
private val SECOND: Token<PRODUCT_CUSTOMIZATION> = "pcus_bbbbbbbbbb".toToken()
private val THIRD: Token<PRODUCT_CUSTOMIZATION> = "pcus_cccccccccc".toToken()
private val FOURTH: Token<PRODUCT_CUSTOMIZATION> = "pcus_dddddddddd".toToken()

@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class ProductCustomizationOrderTest {
    @Test
    fun `encodes the tokens in event order`() {
        assertThat(encodeCustomizationOrder(listOf(THIRD, FIRST, SECOND)))
            .isEqualTo("pcus_cccccccccc,pcus_aaaaaaaaaa,pcus_bbbbbbbbbb")
    }

    @Test
    fun `does not encode an order when there are fewer than two customizations`() {
        assertThat(encodeCustomizationOrder(listOf())).isNull()
        assertThat(encodeCustomizationOrder(listOf(FIRST))).isNull()
    }

    @Test
    fun `sorts customizations into the encoded event order`() {
        val encodedOrder = encodeCustomizationOrder(listOf(THIRD, FIRST, SECOND))

        assertThat(sortByCustomizationOrder(listOf(FIRST, SECOND, THIRD), encodedOrder) { it })
            .containsExactly(THIRD, FIRST, SECOND)
    }

    @Test
    fun `puts customizations missing from the encoded order last, by token`() {
        val encodedOrder = encodeCustomizationOrder(listOf(THIRD, SECOND))

        assertThat(sortByCustomizationOrder(listOf(FOURTH, FIRST, THIRD, SECOND), encodedOrder) { it })
            .containsExactly(THIRD, SECOND, FIRST, FOURTH)
    }

    @Test
    fun `falls back to token order before the order has been replicated`() {
        assertThat(sortByCustomizationOrder(listOf(THIRD, FIRST, SECOND), encodedOrder = null) { it })
            .containsExactly(FIRST, SECOND, THIRD)
    }
}
