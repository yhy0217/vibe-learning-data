package com.faire.catalogs.products.inventory

import com.faire.api.isBadRequest
import com.faire.catalogs.products.inventory.InternalGetCommittedInventoryLevelsRequestValidator.Companion.MAX_PRODUCT_OPTIONS
import com.faire.catalogs.proto.inventory.InternalGetCommittedInventoryLevelsRequest
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.INTERNAL_API_INVENTORY)
internal class InternalGetCommittedInventoryLevelsRequestValidatorTest {
    private val validator = InternalGetCommittedInventoryLevelsRequestValidator()
    private val firstOptionToken: Token<PRODUCT_OPTION> = "po_first".toToken()
    private val secondOptionToken: Token<PRODUCT_OPTION> = "po_second".toToken()

    @Test
    fun `returns the requested tokens`() {
        val result = validator.validateRequestMetadata(
            InternalGetCommittedInventoryLevelsRequest(
                productOptionTokens = listOf(firstOptionToken.id, secondOptionToken.id),
            ),
        )

        assertThat(result).containsExactlyInAnyOrder(firstOptionToken, secondOptionToken)
    }

    @Test
    fun `collapses a duplicated product option token into one`() {
        val result = validator.validateRequestMetadata(
            InternalGetCommittedInventoryLevelsRequest(
                productOptionTokens = listOf(firstOptionToken.id, firstOptionToken.id),
            ),
        )

        assertThat(result).containsExactly(firstOptionToken)
    }

    @Test
    fun `rejects a request with no product option tokens`() {
        assertThatThrownBy {
            validator.validateRequestMetadata(InternalGetCommittedInventoryLevelsRequest())
        }.isBadRequest("productOptionTokens must not be empty")
    }

    @Test
    fun `rejects a request over the batch cap`() {
        val productOptionTokens = List(MAX_PRODUCT_OPTIONS + 1) { Token.generate<PRODUCT_OPTION>().id }

        assertThatThrownBy {
            validator.validateRequestMetadata(
                InternalGetCommittedInventoryLevelsRequest(productOptionTokens = productOptionTokens),
            )
        }.isBadRequest(
            "productOptionTokens must contain at most $MAX_PRODUCT_OPTIONS tokens, " +
                "got ${MAX_PRODUCT_OPTIONS + 1}",
        )
    }

    @Test
    fun `rejects a token that is not a product option token`() {
        assertThatThrownBy {
            validator.validateRequestMetadata(
                InternalGetCommittedInventoryLevelsRequest(productOptionTokens = listOf("not-a-token")),
            )
        }.isBadRequest("not-a-token is not a valid PRODUCT_OPTION token")
    }
}
