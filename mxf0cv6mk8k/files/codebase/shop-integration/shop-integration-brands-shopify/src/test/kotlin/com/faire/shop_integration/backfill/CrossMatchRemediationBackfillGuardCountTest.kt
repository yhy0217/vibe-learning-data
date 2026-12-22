package com.faire.shop_integration.backfill

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_LINKING)
internal class CrossMatchRemediationBackfillGuardCountTest {

    @Test
    fun `subtracts only uncovered stale tokens, not all stale tokens`() {
        // 2 matched products remain (survivor + 1 stale) after the covered stale token is excluded.
        val guardCount = dryRunGuardCountAfterIgnoringStaleMatches(
            matchedFaireProductCount = 2,
            staleFaireProductTokens = setOf(token("A"), token("B")),
            coveredStaleTokens = setOf(token("A")),
        )

        assertThat(guardCount).isEqualTo(1)
    }

    @Test
    fun `matches wet-run behavior when nothing is covered`() {
        val guardCount = dryRunGuardCountAfterIgnoringStaleMatches(
            matchedFaireProductCount = 3,
            staleFaireProductTokens = setOf(token("A"), token("B")),
            coveredStaleTokens = setOf(),
        )

        assertThat(guardCount).isEqualTo(1)
    }

    private fun token(id: String): Token<PRODUCT> = "prod_$id".toToken()
}
