package com.faire.carts.persistence

import com.faire.carts.persistence.ProductPrepackFlattenedBackfill.Parameters
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class ProductPrepackFlattenedBackfillParametersTest {
    @Test
    fun `rejects a token list with no valid prepack tokens`() {
        assertThatThrownBy { Parameters(productCollectionTokensString = "not-a-token") }
            .isInstanceOf(IllegalArgumentException::class.java)
            .hasMessage("productCollectionTokensString has no valid prepack tokens: not-a-token")
    }

    @Test
    fun `parses valid tokens and ignores surrounding whitespace`() {
        val parameters = Parameters(productCollectionTokensString = " pc_abcdefghij , pc_klmnopqrst ")

        assertThat(parameters.productCollectionTokens.map { it.id }).containsExactlyInAnyOrder("pc_abcdefghij", "pc_klmnopqrst")
    }

    @Test
    fun `a blank token list targets nothing in particular`() {
        assertThat(Parameters().productCollectionTokens).isEmpty()
    }
}
