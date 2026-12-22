package com.faire.catalogs.products.search.indexer

import com.faire.api.isIllegalArgumentException
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope
import com.faire.catalogs.products.search.indexer.backfill.BrandProductSearchIndexBackfill.Parameters
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class BrandProductSearchIndexBackfillTest {
    @Test
    fun `parseProductTokens returns empty list when productTokens is null`() {
        val parameters = Parameters(productTokens = null, brandTokens = null, updateScope = null)

        assertThat(parameters.parseProductTokens()).isEmpty()
    }

    @Test
    fun `parseProductTokens splits and trims comma-separated tokens`() {
        val parameters = Parameters(productTokens = "p_one, p_two ,p_three", brandTokens = null, updateScope = null)

        assertThat(parameters.parseProductTokens()).containsExactly(
            "p_one".toToken<PRODUCT>(),
            "p_two".toToken<PRODUCT>(),
            "p_three".toToken<PRODUCT>(),
        )
    }

    @Test
    fun `parseBrandTokens returns empty list when brandTokens is null`() {
        val parameters = Parameters(productTokens = null, brandTokens = null, updateScope = null)

        assertThat(parameters.parseBrandTokens()).isEmpty()
    }

    @Test
    fun `parseBrandTokens splits and trims comma-separated tokens`() {
        val parameters = Parameters(productTokens = null, brandTokens = "b_one, b_two ,b_three", updateScope = null)

        assertThat(parameters.parseBrandTokens()).containsExactly(
            "b_one".toToken<BRAND>(),
            "b_two".toToken<BRAND>(),
            "b_three".toToken<BRAND>(),
        )
    }

    @Test
    fun `parseUpdateScope defaults to FULL when updateScope is null`() {
        val parameters = Parameters(productTokens = null, brandTokens = null, updateScope = null)

        assertThat(parameters.parseUpdateScope()).isEqualTo(UpdateScope.FULL)
    }

    @Test
    fun `parseUpdateScope defaults to FULL when updateScope is blank`() {
        val parameters = Parameters(productTokens = null, brandTokens = null, updateScope = "   ")

        assertThat(parameters.parseUpdateScope()).isEqualTo(UpdateScope.FULL)
    }

    @Test
    fun `parseUpdateScope parses a valid scope name`() {
        val parameters = Parameters(
            productTokens = null,
            brandTokens = null,
            updateScope = " ${UpdateScope.INVENTORY_UNITS.name} ",
        )

        assertThat(parameters.parseUpdateScope()).isEqualTo(UpdateScope.INVENTORY_UNITS)
    }

    @Test
    fun `parseUpdateScope throws for an unknown scope name`() {
        val parameters = Parameters(productTokens = null, brandTokens = null, updateScope = "NOT_A_REAL_SCOPE")

        assertThatThrownBy { parameters.parseUpdateScope() }.isIllegalArgumentException()
    }
}
