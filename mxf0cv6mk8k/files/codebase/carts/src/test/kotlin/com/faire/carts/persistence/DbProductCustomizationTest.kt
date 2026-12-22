package com.faire.carts.persistence

import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION_ALLOWED_VALUE
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
internal class DbProductCustomizationTest {
    @Test
    fun `encodeAllowedValueTokens then decodeAllowedValueTokens round-trips the token set`() {
        val tokens = listOf(
            "pcav_aaaaaaaa".toToken<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>(),
            "pcav_bbbbbbbb".toToken<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>(),
        )

        val encoded = DbProductCustomization.encodeAllowedValueTokens(tokens)
        val decoded = DbProductCustomization.decodeAllowedValueTokens(encoded)

        assertThat(decoded).containsExactlyInAnyOrderElementsOf(tokens)
    }

    @Test
    fun `encodeAllowedValueTokens of an empty list encodes to the DDL default`() {
        assertThat(DbProductCustomization.encodeAllowedValueTokens(listOf())).isEqualTo("[]")
    }

    @Test
    fun `decodeAllowedValueTokens of the DDL default decodes to an empty set`() {
        assertThat(DbProductCustomization.decodeAllowedValueTokens("[]")).isEmpty()
    }
}
