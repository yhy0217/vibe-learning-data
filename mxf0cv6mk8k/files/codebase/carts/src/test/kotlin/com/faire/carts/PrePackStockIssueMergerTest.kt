package com.faire.carts

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.CartItemIssue.Action.CHANGE_QUANTITY
import com.faire.proto.data.CartItemIssue.Action.REMOVE
import com.faire.proto.data.CartItemIssue.Reason.PRE_PACK_COMPOSITION_CHANGED
import com.faire.proto.data.CartItemIssue.Reason.PRE_PACK_DEACTIVATED
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PREPACKS)
internal class PrePackStockIssueMergerTest {
    @Test
    fun `adds the stock issue to a pack with no issues`() {
        assertThat(PrePackStockIssueMerger.shouldAddPackLevelStockIssue(listOf(), maxFillablePrepacks = 1L)).isTrue()
    }

    @Test
    fun `replaces a composition change that suggests more packs than the stock can fill`() {
        assertThat(
            PrePackStockIssueMerger.shouldAddPackLevelStockIssue(
                currentIssues = listOf(compositionChanged(suggestedQuantity = 3L)),
                maxFillablePrepacks = 1L,
            ),
        ).isTrue()
    }

    @Test
    fun `keeps a composition change whose suggestion the stock can fill`() {
        assertThat(
            PrePackStockIssueMerger.shouldAddPackLevelStockIssue(
                currentIssues = listOf(compositionChanged(suggestedQuantity = 1L)),
                maxFillablePrepacks = 1L,
            ),
        ).isFalse()
    }

    @Test
    fun `keeps any other existing pack issue`() {
        assertThat(
            PrePackStockIssueMerger.shouldAddPackLevelStockIssue(
                currentIssues = listOf(CartItemIssue(reason = PRE_PACK_DEACTIVATED, actions = listOf(REMOVE))),
                maxFillablePrepacks = 0L,
            ),
        ).isFalse()
    }

    private fun compositionChanged(suggestedQuantity: Long): CartItemIssue {
        return CartItemIssue(
            reason = PRE_PACK_COMPOSITION_CHANGED,
            actions = listOf(REMOVE, CHANGE_QUANTITY),
            suggestedQuantity = suggestedQuantity,
        )
    }
}
