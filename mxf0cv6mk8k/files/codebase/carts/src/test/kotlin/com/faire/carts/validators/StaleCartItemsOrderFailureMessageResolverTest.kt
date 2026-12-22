package com.faire.carts.validators

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.CartItemIssue.Reason.CUSTOMIZATION_INACTIVE
import com.faire.proto.data.CartItemIssue.Reason.MISSING_CUSTOMIZATION
import com.faire.proto.data.CartItemIssue.Reason.PRODUCT_DEACTIVATED
import com.faire.proto.data.CartItemIssue.Reason.STALE_CUSTOMIZATION_VALUE
import com.faire.proto.data.CartItemIssue.Reason.STALE_PRICE
import com.faire.proto.data.CartItemIssue.Reason.TESTER_WITH_STALE_PRICE
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class StaleCartItemsOrderFailureMessageResolverTest {
    @Test
    fun `returns price change key when every issue is a stale price`() {
        val issues = listOf(
            CartItemIssue(reason = STALE_PRICE),
            CartItemIssue(reason = TESTER_WITH_STALE_PRICE),
        )

        assertThat(StaleCartItemsOrderFailureMessageResolver.messageKey(issues))
            .isEqualTo(StaleCartItemsOrderFailureMessageResolver.PRICE_CHANGE_MESSAGE_KEY)
    }

    @Test
    fun `returns customization change key when every issue is a brand customization change`() {
        val issues = listOf(
            CartItemIssue(reason = STALE_CUSTOMIZATION_VALUE),
            CartItemIssue(reason = CUSTOMIZATION_INACTIVE),
            CartItemIssue(reason = MISSING_CUSTOMIZATION),
        )

        assertThat(StaleCartItemsOrderFailureMessageResolver.messageKey(issues))
            .isEqualTo(StaleCartItemsOrderFailureMessageResolver.CUSTOMIZATION_CHANGE_MESSAGE_KEY)
    }

    @Test
    fun `returns null when issues mix customization and price reasons`() {
        val issues = listOf(
            CartItemIssue(reason = STALE_CUSTOMIZATION_VALUE),
            CartItemIssue(reason = STALE_PRICE),
        )

        assertThat(StaleCartItemsOrderFailureMessageResolver.messageKey(issues)).isNull()
    }

    @Test
    fun `returns null when issues include a non-price and non-customization reason`() {
        val issues = listOf(
            CartItemIssue(reason = STALE_PRICE),
            CartItemIssue(reason = PRODUCT_DEACTIVATED),
        )

        assertThat(StaleCartItemsOrderFailureMessageResolver.messageKey(issues)).isNull()
    }

    @Test
    fun `returns null when there are no issues`() {
        assertThat(StaleCartItemsOrderFailureMessageResolver.messageKey(listOf())).isNull()
    }
}
