package com.faire.carts.actions

import com.faire.api.isBadRequest
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.carts.BatchUpdateCartItemSelectedRequest
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class BatchUpdateCartItemSelectedRequestValidatorTest {
    private val firstToken = Token.generate<CART_ITEM>()
    private val secondToken = Token.generate<CART_ITEM>()

    @Test
    fun `maps every entry onto its requested selection`() {
        val request = BatchUpdateCartItemSelectedRequest(
            selectedByCartItemToken = mapOf(firstToken.id to false, secondToken.id to true),
        )

        assertThat(
            BatchUpdateCartItemSelectedRequestValidator.validateAndGetSelectedByCartItemToken(request),
        ).containsExactlyInAnyOrderEntriesOf(
            mapOf(firstToken to false, secondToken to true),
        )
    }

    @Test
    fun `rejects a request with no entries`() {
        val request = BatchUpdateCartItemSelectedRequest(selectedByCartItemToken = mapOf())

        assertThatThrownBy { BatchUpdateCartItemSelectedRequestValidator.validateAndGetSelectedByCartItemToken(request) }
            .isBadRequest("selectedByCartItemToken must not be empty")
    }

    @Test
    fun `accepts a request at the maximum size`() {
        assertThatCode { BatchUpdateCartItemSelectedRequestValidator.validateAndGetSelectedByCartItemToken(requestOfSize(50)) }
            .doesNotThrowAnyException()
    }

    @Test
    fun `rejects a request over the maximum size`() {
        assertThatThrownBy { BatchUpdateCartItemSelectedRequestValidator.validateAndGetSelectedByCartItemToken(requestOfSize(51)) }
            .isBadRequest("selectedByCartItemToken must not contain more than 50 cart items")
    }

    private fun requestOfSize(size: Int): BatchUpdateCartItemSelectedRequest {
        return BatchUpdateCartItemSelectedRequest(
            selectedByCartItemToken = (1..size).associate { Token.generate<CART_ITEM>().id to false },
        )
    }
}
