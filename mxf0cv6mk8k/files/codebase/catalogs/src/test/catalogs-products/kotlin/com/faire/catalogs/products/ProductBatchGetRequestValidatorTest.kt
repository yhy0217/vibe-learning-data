package com.faire.catalogs.products

import com.faire.api.isBadRequest
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS_API)
internal class ProductBatchGetRequestValidatorTest {
    private val productToken = Token.generate<PRODUCT>()

    @Test
    fun `rejects batch request exceeding max product tokens`() {
        assertThatThrownBy {
            ProductBatchGetRequestValidator.requireProductTokensWithinLimit(List(101) { productToken.id })
        }.isBadRequest("Cannot specify more than 100 productTokens")
    }

    @Test
    fun `accepts batch request at max product tokens`() {
        assertThatCode {
            ProductBatchGetRequestValidator.requireProductTokensWithinLimit(List(100) { productToken.id })
        }.doesNotThrowAnyException()
    }

    @Test
    fun `accepts empty product tokens`() {
        assertThatCode {
            ProductBatchGetRequestValidator.requireProductTokensWithinLimit(listOf())
        }.doesNotThrowAnyException()
    }
}
