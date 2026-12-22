package com.faire.carts

import com.faire.carts.v2.BrandCartShipments
import com.faire.carts.v2.BrandStats
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.money.moneyOf
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.data.FaireMoney

internal object BrandStatsFixture {
    fun create(
        brandToken: Token<BRAND> = Token.generate(),
        brandName: String = "Test Brand",
        minimumAmount: FaireMoney = moneyOf(100_00L, "USD"),
        maximumAmount: FaireMoney = moneyOf(1000_00L, "USD"),
        availableToShipTotal: FaireMoney = moneyOf(50_00L, "USD"),
        itemTotal: FaireMoney = moneyOf(75_00L, "USD"),
        originalItemTotal: FaireMoney = moneyOf(80_00L, "USD"),
        amountBelowMinimum: FaireMoney = moneyOf(25_00L, "USD"),
        amountOverMaximum: FaireMoney = moneyOf(-25_00L, "USD"),
        brandState: BrandCartV2.State = BrandCartV2.State.BELOW_MINIMUM,
        shipments: BrandCartShipments? = null,
    ): BrandStats {
        return BrandStats(
            brandToken = brandToken,
            brandName = brandName,
            minimumAmount = minimumAmount,
            maximumAmount = maximumAmount,
            availableToShipTotal = availableToShipTotal,
            itemTotal = itemTotal,
            originalItemTotal = originalItemTotal,
            amountBelowMinimum = amountBelowMinimum,
            amountOverMaximum = amountOverMaximum,
            brandState = brandState,
            shipments = shipments,
        )
    }
}
