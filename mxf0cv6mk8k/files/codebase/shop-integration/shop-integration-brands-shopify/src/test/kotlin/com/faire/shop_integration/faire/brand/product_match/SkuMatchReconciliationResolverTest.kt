package com.faire.shop_integration.faire.brand.product_match

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.toId
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.product_match.SkuMatchReconciliationResolver.Decision
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_LINKING)
internal class SkuMatchReconciliationResolverTest {
    private val posOptionId = 1L.toId<DbPosProductOption>()
    private val otherPosOptionId = 2L.toId<DbPosProductOption>()

    @Test
    fun `creates a new match when no existing match row is found`() {
        val decision = SkuMatchReconciliationResolver.resolve(
            existingMatchStatus = null,
            existingPosOptionId = null,
            newPosOptionId = posOptionId,
        )

        assertThat(decision).isEqualTo(Decision.Create)
    }

    @Test
    fun `skips an ignored match even when a new candidate pos option is found`() {
        val decision = SkuMatchReconciliationResolver.resolve(
            existingMatchStatus = MatchStatus.IGNORED,
            existingPosOptionId = null,
            newPosOptionId = posOptionId,
        )

        assertThat(decision).isEqualTo(Decision.SkipIgnored)
    }

    @Test
    fun `transitions an unmatched match to matched when a candidate pos option is found`() {
        val decision = SkuMatchReconciliationResolver.resolve(
            existingMatchStatus = MatchStatus.UNMATCHED,
            existingPosOptionId = null,
            newPosOptionId = posOptionId,
        )

        assertThat(decision).isEqualTo(Decision.MatchUnmatched)
    }

    @Test
    fun `skips a matched match when the new candidate pos option conflicts with the existing one`() {
        val decision = SkuMatchReconciliationResolver.resolve(
            existingMatchStatus = MatchStatus.MATCHED,
            existingPosOptionId = otherPosOptionId,
            newPosOptionId = posOptionId,
        )

        assertThat(decision).isEqualTo(Decision.SkipConflict)
    }

    @Test
    fun `takes no action when the matched match already points at the candidate pos option`() {
        val decision = SkuMatchReconciliationResolver.resolve(
            existingMatchStatus = MatchStatus.MATCHED,
            existingPosOptionId = posOptionId,
            newPosOptionId = posOptionId,
        )

        assertThat(decision).isEqualTo(Decision.NoOp)
    }
}
