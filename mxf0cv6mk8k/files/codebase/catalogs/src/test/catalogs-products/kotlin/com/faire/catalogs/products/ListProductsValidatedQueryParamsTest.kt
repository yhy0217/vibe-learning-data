package com.faire.catalogs.products

import com.faire.api.isBadRequest
import com.faire.catalogs.products.service.InternalGeneralProductLoaderService
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

/**
 * Unit test the query params instantiation and validation.
 */
@TagProductArea(ProductArea.CATALOGS_MIGRATION)
internal class ListProductsValidatedQueryParamsTest {

    @Test
    fun `page size gets coerced to the range of values`() {
        var queryParams = InternalGeneralProductLoaderService.ValidatedQueryParameters.fromRequest(
            brandToken = Token.generate(),
            pageSize = 1000,
            productTokens = setOf(),
        )
        assertThat(queryParams.pageSize).isEqualTo(250)

        queryParams = InternalGeneralProductLoaderService.ValidatedQueryParameters.fromRequest(
            brandToken = Token.generate(),
            pageSize = -10,
            productTokens = setOf(),
        )
        assertThat(queryParams.pageSize).isEqualTo(1)
    }

    @Test
    fun `null page size gets the default`() {
        val queryParams = InternalGeneralProductLoaderService.ValidatedQueryParameters.fromRequest(
            brandToken = Token.generate(),
            pageSize = null,
            productTokens = setOf(),
        )
        assertThat(queryParams.pageSize).isEqualTo(50)
    }

    @Test
    fun `too many products tokens throws`() {
        assertThatThrownBy {
            InternalGeneralProductLoaderService.ValidatedQueryParameters.fromRequest(
                brandToken = Token.generate(),
                pageSize = null,
                productTokens = (1..101).mapToSet { Token.generate<PRODUCT>() },
            )
        }.isBadRequest()

        val queryParams = InternalGeneralProductLoaderService.ValidatedQueryParameters.fromRequest(
            brandToken = Token.generate(),
            pageSize = null,
            productTokens = (1..100).mapToSet { Token.generate<PRODUCT>() },
        )

        assertThat(queryParams.productTokens).hasSize(100)
    }
}
