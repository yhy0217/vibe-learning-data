package com.faire.carts.issues.auto_resolution

import com.faire.carts.CartSetting.LIVE_OOS_CART_ITEMS_PREPACK_261117
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.proto.data.CartItemIssue
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class AutoResolutionSkipReasonsResolver @Inject constructor(
    private val settings: Settings,
) {
    val forNonPrepackItems: Set<CartItemIssue.Reason> = setOf(CartItemIssue.Reason.PRODUCT_OUT_OF_STOCK)

    fun forPrepackItems(retailerToken: Token<RETAILER>?): Set<CartItemIssue.Reason> {
        return if (retailerToken != null && settings.get(retailerToken, LIVE_OOS_CART_ITEMS_PREPACK_261117)) {
            setOf(CartItemIssue.Reason.PRODUCT_OUT_OF_STOCK)
        } else {
            setOf()
        }
    }
}
