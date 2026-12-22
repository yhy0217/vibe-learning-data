package com.faire.carts.v2

import com.faire.carts.CartSetting.ENABLE_CART_UPDATE_PRODUCER_GRAPH_XP_261124
import com.faire.carts.CartSetting.SKIP_AUTO_RESOLUTION_IN_CART_UPDATE_REFETCH_XP_261123
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartUpdatePathResolver @Inject constructor(
    private val settings: Settings,
) {
    fun usesProducerGraph(retailerToken: Token<RETAILER>): Boolean {
        return settings.get(retailerToken, SKIP_AUTO_RESOLUTION_IN_CART_UPDATE_REFETCH_XP_261123) &&
            settings.getAndRecordAssignment(retailerToken, ENABLE_CART_UPDATE_PRODUCER_GRAPH_XP_261124)
    }
}
