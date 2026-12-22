package com.faire.carts.v2

import com.faire.carts.persistence.DbBrandCartTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.carts.BrandCart
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartsAbandonedBrandCartNudgeManagerProcessor @Inject constructor(
    private val clock: Clock,
    private val transactor: Transactor,
) : AbandonedBrandCartNudgeManager.Processor {
    override fun acknowledgeBrandCartNudged(cartToken: Token<CART>, brandToken: Token<BRAND>): Boolean {
        return transactor.callPrimary { session ->
            val dbBrandCart = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.cartToken, cartToken)
                addEq(brandCarts.state, BrandCart.State.ACTIVE)
                addEq(brandCarts.brandToken, brandToken)
            }.uniqueResult() ?: return@callPrimary false
            dbBrandCart.nudgeShowTime = clock.currentDateTime()
            session.update(dbBrandCart)
            true
        }
    }
}
