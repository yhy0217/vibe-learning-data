package com.faire.carts.actions

import com.faire.api.isBadRequest
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.carts.LoadStrategy
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CartSummaryRequestValidatorTest {
    private val brandToken = Token.generate<BRAND>()
    private val shippingAddressToken = Token.generate<ADDRESS>()

    @Test
    fun `rejects a request with no brand tokens`() {
        assertThatThrownBy { validate(brandTokens = listOf()) }
            .isBadRequest("No brand tokens provided in request")
    }

    @Test
    fun `rejects a request without the brand tokens parameter`() {
        assertThatThrownBy { validate(brandTokens = null) }
            .isBadRequest("No brand tokens provided in request")
    }

    @Test
    fun `passes the requested values through`() {
        val request = validate(
            isSideCart = true,
            loadStrategy = LoadStrategy.FULL,
        )

        assertThat(request).isEqualTo(
            ValidatedCartSummaryRequest(
                brandTokens = listOf(brandToken),
                isSideCart = true,
                loadStrategy = LoadStrategy.FULL,
                shippingAddressToken = null,
            ),
        )
    }

    @Test
    fun `passes the shipping address token through`() {
        val request = validate(shippingAddressToken = shippingAddressToken.id)

        assertThat(request.shippingAddressToken).isEqualTo(shippingAddressToken)
    }

    @Test
    fun `treats an empty shipping address token as absent`() {
        assertThat(validate(shippingAddressToken = "").shippingAddressToken).isNull()
    }

    @Test
    fun `defaults isSideCart to false`() {
        assertThat(validate(isSideCart = null).isSideCart).isFalse()
    }

    private fun validate(
        brandTokens: List<String>? = listOf(brandToken.id),
        isSideCart: Boolean? = null,
        loadStrategy: LoadStrategy? = null,
        shippingAddressToken: String? = null,
    ): ValidatedCartSummaryRequest = CartSummaryRequestValidator.validateCartSummaryRequest(
        brandTokens = brandTokens,
        isSideCart = isSideCart,
        loadStrategy = loadStrategy,
        shippingAddressToken = shippingAddressToken,
    )
}
