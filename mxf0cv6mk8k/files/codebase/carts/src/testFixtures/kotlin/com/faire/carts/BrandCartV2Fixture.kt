package com.faire.carts

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.core.money.moneyOf
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FulfilledByFaireBenefitsType

internal object BrandCartV2Fixture {
    fun create(
        token: Token<BRAND_CART> = Token.generate(),
        brandToken: Token<BRAND> = Token.generate(),
        brandName: String = "Test Brand",
        state: BrandCartV2.State = BrandCartV2.State.READY_FOR_CHECKOUT,
        total: FaireMoney = moneyOf(100_00L, "USD"),
        minimumOrderAmount: FaireMoney = moneyOf(50_00L, "USD"),
        maximumOrderAmount: FaireMoney = moneyOf(500_00L, "USD"),
        availableToShipTotal: FaireMoney = moneyOf(100_00L, "USD"),
        amountBelowMinimum: FaireMoney = moneyOf(0L, "USD"),
        amountOverMaximum: FaireMoney = moneyOf(0L, "USD"),
        lastUpdatedByRetailerAt: Long? = 1700000000000L,
        lastItemAddedAt: Long? = 1700000000000L,
        fulfilledByFaireBenefitsType: FulfilledByFaireBenefitsType? = null,
        savedForLater: Boolean = false,
    ): BrandCartV2 {
        return BrandCartV2(
            token = token.id,
            brandToken = brandToken.id,
            brandName = brandName,
            state = state,
            total = total,
            minimumOrderAmount = minimumOrderAmount,
            maximumOrderAmount = maximumOrderAmount,
            availableToShipTotal = availableToShipTotal,
            amountBelowMinimum = amountBelowMinimum,
            amountOverMaximum = amountOverMaximum,
            cartItems = mapOf(),
            disclaimers = listOf(),
            sideCartDisclaimers = listOf(),
            brandPromos = listOf(),
            lastUpdatedByRetailerAt = lastUpdatedByRetailerAt,
            lastItemAddedAt = lastItemAddedAt,
            fulfilledByFaireBenefitsType = fulfilledByFaireBenefitsType,
            savedForLater = savedForLater,
        )
    }
}
