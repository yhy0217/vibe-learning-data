package com.faire.carts.issues.auto_resolution

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.CART_ITEM
import com.faire.proto.carts.CartItemV2
import com.faire.proto.carts.CartItemV2.CartItemUpdate.CartItemUpdateCtaType
import com.faire.proto.data.CartItemIssue

internal data class CartItemIssueResolutionRecord(
    val token: Token<TokenType.CART_ITEM_ISSUE_RESOLUTION>,
    val cartItemToken: Token<CART_ITEM>,
    val originalIssueReason: CartItemIssue.Reason,
    val resolutionType: ResolutionType,
    val message: String,
    val cta: CartItemUpdateCtaType?,
) {
    fun toCartItemUpdate(): CartItemV2.CartItemUpdate {
        return CartItemV2.CartItemUpdate(
            message = message,
            reason = originalIssueReason,
            resolutionType = resolutionType.toProtoResolutionType(),
            cta = cta,
        )
    }

    fun isItemRemoved(): Boolean = resolutionType == ResolutionType.ITEM_REMOVED
}
