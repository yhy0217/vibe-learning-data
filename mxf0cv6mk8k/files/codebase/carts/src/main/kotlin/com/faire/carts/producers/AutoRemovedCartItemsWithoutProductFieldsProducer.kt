package com.faire.carts.producers

import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.issues.auto_resolution.ResolutionType
import com.faire.carts.persistence.DbCartItemIssueResolutionTable
import com.faire.carts.persistence.DbCartItemTable
import com.faire.core.cache.WireAdapter
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.CartItemWithoutProductFields
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class AutoRemovedCartItemsWithoutProductFieldsProducer @Inject constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
) : Producer {
    @Produces
    fun produces(
        paginatedBrandCartsData: PaginatedBrandCartsProducer.PaginatedBrandCartsData,
        validatedGetCartRequest: ValidatedGetCartRequest,
    ): List<CartItemWithoutProductFields> {
        val brandTokensToLoad = paginatedBrandCartsData.brandTokensWithActiveRemovals
        if (brandTokensToLoad.isEmpty() || validatedGetCartRequest.isSideCart) return listOf()

        return transactor.callPrimaryReadOnly { session ->
            val autoRemovedCartItems = session.createYawnCriteria(DbCartItemTable) { cartItems ->
                addEq(cartItems.cartToken, validatedGetCartRequest.cartToken)
                addIn(cartItems.brandToken, brandTokensToLoad)
                addEq(cartItems.hasPositiveQuantity, false)
                addIsNull(cartItems.checkedOutAt)

                addExists(DbCartItemIssueResolutionTable.forSubQuery()) { resolutions ->
                    addEq(resolutions.cartItemToken, cartItems.token)
                    addEq(resolutions.type, ResolutionType.ITEM_REMOVED)
                    addEq(resolutions.isReadyForCleanUp, false)
                }

                orderDesc(cartItems.addedToCartAt)
            }.list()

            wireAdapter.toWire(autoRemovedCartItems)
        }
    }
}
