package com.faire.carts.producers

import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.issues.CartItemIssuesRetriever
import com.faire.carts.producers.CartsProducersBatchSizes.CART_ITEMS_BATCH_SIZE
import com.faire.common.mapToSet
import com.faire.core.protos.cartItemToken
import com.faire.producers.api.Batched
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.CartItemWithoutProductFields
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartItemIssuesProducer @Inject internal constructor(
    private val cartItemIssueRetrieverDataLoader: CartItemIssuesRetriever.DataLoader,
) : Producer {
    @Produces
    fun produces(
        validatedGetCartRequest: ValidatedGetCartRequest,
        @Batched(CART_ITEMS_BATCH_SIZE) cartItemsWithoutProductFields: List<CartItemWithoutProductFields>,
    ): Map<String, Set<CartItemIssue>> {
        return cartItemIssueRetrieverDataLoader.loadAsyncCartItemIssues(
            cartToken = validatedGetCartRequest.cartToken,
            cartItemTokens = cartItemsWithoutProductFields.mapToSet { it.cartItemToken },
            includeRegionRestrictions = true,
        )
    }
}
