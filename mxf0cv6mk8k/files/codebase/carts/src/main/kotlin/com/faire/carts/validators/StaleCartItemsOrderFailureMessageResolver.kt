package com.faire.carts.validators

import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.CartItemIssue.Reason.CUSTOMIZATION_INACTIVE
import com.faire.proto.data.CartItemIssue.Reason.MISSING_CUSTOMIZATION
import com.faire.proto.data.CartItemIssue.Reason.STALE_CUSTOMIZATION_VALUE
import com.faire.proto.data.CartItemIssue.Reason.STALE_PRICE
import com.faire.proto.data.CartItemIssue.Reason.TESTER_WITH_STALE_PRICE

internal object StaleCartItemsOrderFailureMessageResolver {
    const val PRICE_CHANGE_MESSAGE_KEY = "order_failure.stale_item_prices"
    const val CUSTOMIZATION_CHANGE_MESSAGE_KEY = "order_failure.stale_item_customizations"

    private val PRICE_CHANGE_REASONS = setOf(STALE_PRICE, TESTER_WITH_STALE_PRICE)
    private val CUSTOMIZATION_CHANGE_REASONS = setOf(STALE_CUSTOMIZATION_VALUE, CUSTOMIZATION_INACTIVE, MISSING_CUSTOMIZATION)

    fun messageKey(issues: Collection<CartItemIssue>): String? {
        if (issues.isEmpty()) return null
        return when {
            issues.all { issue -> issue.reason in PRICE_CHANGE_REASONS } -> PRICE_CHANGE_MESSAGE_KEY
            issues.all { issue -> issue.reason in CUSTOMIZATION_CHANGE_REASONS } -> CUSTOMIZATION_CHANGE_MESSAGE_KEY
            else -> null
        }
    }
}
