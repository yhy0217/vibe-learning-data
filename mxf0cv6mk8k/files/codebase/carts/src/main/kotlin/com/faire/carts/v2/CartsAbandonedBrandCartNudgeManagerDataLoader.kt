package com.faire.carts.v2

import com.faire.carts.persistence.DbBrandCartTable
import com.faire.carts.persistence.RetailerFaireSourceNudgeDismissalQueries
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireAdapter
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.carts.BrandCart
import com.faire.proto.carts.BrandCartWithoutItemsField
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
internal class CartsAbandonedBrandCartNudgeManagerDataLoader @Inject constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
) : AbandonedBrandCartNudgeManager.DataLoader {
    override fun getFaireSourceNudgeDismissedAt(retailerToken: Token<RETAILER>): DateTime? {
        return transactor.callPrimaryReadOnly { session ->
            RetailerFaireSourceNudgeDismissalQueries.singleOrNullByRetailerToken(session, retailerToken)
                ?.dismissedAt
        }
    }

    override fun getAbandonedBrandCartCandidates(cartToken: Token<CART>): List<BrandCartWithoutItemsField> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.cartToken, cartToken)
                addEq(brandCarts.state, BrandCart.State.ACTIVE)
                addEq(brandCarts.hasPositiveQuantityItem, true)
            }.list()
                .map { wireAdapter.toWire(it) }
        }
    }
}
