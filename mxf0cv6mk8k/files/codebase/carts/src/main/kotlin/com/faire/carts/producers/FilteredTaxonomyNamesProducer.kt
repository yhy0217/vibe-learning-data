package com.faire.carts.producers

import com.faire.carts.persistence.DbProductTable
import com.faire.carts.producers.CartsProducersBatchSizes.CART_ITEMS_BATCH_SIZE
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.producers.api.Batched
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.CartItemV2
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.CartItemIssue.Reason.CATEGORY_RESTRICTED_REGION
import com.faire.yawn.project.YawnProjections
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class FilteredTaxonomyNamesProducer @Inject constructor(
    private val transactor: Transactor,
) : Producer {
    @Produces
    fun produces(
        @Batched(CART_ITEMS_BATCH_SIZE) cartItemsByToken: Map<Token<CART_ITEM>, CartItemV2>,
        cartItemIssueReasonsByCartItemToken: Map<Token<CART_ITEM>, List<CartItemIssue.Reason>>,
    ): Map<Token<PRODUCT>, String> {
        val productTokensToFetchTaxonomyTypeNamesFor = cartItemIssueReasonsByCartItemToken.mapNotNull { (cartItemToken, issueReasons) ->
            if (CATEGORY_RESTRICTED_REGION !in issueReasons.toSet()) return@mapNotNull null

            cartItemsByToken[cartItemToken]?.productToken?.toToken<PRODUCT>()
        }

        return transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbProductTable) { products ->
                addIn(products.token, productTokensToFetchTaxonomyTypeNamesFor)
                addIsNotNull(products.taxonomyTypeToken)

                val taxonomyType = join(products.taxonomyType)

                project(YawnProjections.pair(products.token, taxonomyType.name))
            }.list().toMap()
        }
    }
}
