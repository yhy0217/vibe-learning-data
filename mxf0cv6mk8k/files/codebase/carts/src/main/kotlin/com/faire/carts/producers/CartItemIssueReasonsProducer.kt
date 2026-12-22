package com.faire.carts.producers

import com.faire.carts.persistence.DbCartItemIssueResolutionTable
import com.faire.carts.producers.CartsProducersBatchSizes.CART_ITEMS_BATCH_SIZE
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.producers.api.Batched
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.CartItemV2
import com.faire.proto.data.CartItemIssue
import com.faire.yawn.project.YawnProjections
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartItemIssueReasonsProducer @Inject constructor(private val transactor: Transactor) : Producer {
    @Produces
    fun produces(
        @Batched(CART_ITEMS_BATCH_SIZE) cartItemsByToken: Map<Token<CART_ITEM>, CartItemV2>,
    ): Map<Token<CART_ITEM>, List<CartItemIssue.Reason>> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbCartItemIssueResolutionTable) { cartItemIssueResolutions ->
                addIn(cartItemIssueResolutions.cartItemToken, cartItemsByToken.keys)

                project(YawnProjections.pair(cartItemIssueResolutions.cartItemToken, cartItemIssueResolutions.originalIssueReason))
            }.list()
        }.groupBy(keySelector = { it.first }, valueTransform = { it.second })
    }
}
