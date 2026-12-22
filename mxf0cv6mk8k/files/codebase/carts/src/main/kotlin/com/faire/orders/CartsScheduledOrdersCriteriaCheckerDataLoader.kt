package com.faire.orders

import com.faire.carts.v2.CartBrandLoader
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.orders.scheduled_orders.ScheduledOrdersBrand
import com.faire.orders.scheduled_orders.ScheduledOrdersCriteriaChecker
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartsScheduledOrdersCriteriaCheckerDataLoader @Inject constructor(
    private val cartBrandLoader: CartBrandLoader,
) : ScheduledOrdersCriteriaChecker.DataLoader {
    override fun loadBrand(token: Token<BRAND>): ScheduledOrdersBrand {
        val brand = cartBrandLoader.loadCartBrands(listOf(token), allowStale = true).getValue(token)
        return brand.toScheduledOrdersBrand()
    }
}
