package com.faire.carts.persistence

import com.faire.api.isIllegalArgumentException
import com.faire.carts.persistence.CartItemIssueResolutionBrandCartTokenBackfill.Parameters
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CartItemIssueResolutionBrandCartTokenBackfillParametersTest {
    @Test
    fun `rejects a token list with no valid cart item tokens`() {
        assertThatThrownBy { Parameters(cartItemTokensString = "not-a-token") }
            .isIllegalArgumentException("cartItemTokensString has no valid cart item tokens: not-a-token")
    }

    @Test
    fun `a blank token list targets nothing in particular`() {
        assertThat(Parameters().cartItemTokens).isEmpty()
    }
}
