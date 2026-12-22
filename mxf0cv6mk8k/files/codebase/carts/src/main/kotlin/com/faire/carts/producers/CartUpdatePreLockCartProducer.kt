package com.faire.carts.producers

import com.faire.carts.CartUpdateContextResolver
import com.faire.carts.UpdateRequestCartItem
import com.faire.carts.persistence.CartQueries
import com.faire.carts.v2.CartUpdateItemsResolver
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.UpdateCartRequestV2.CartItemForUpdate
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class CartUpdatePreLockCart(
    val context: CartUpdateContext,
    val cartItemsToModify: List<UpdateRequestCartItem>,
)

@Singleton
@TagProductArea(ProductArea.CART)
internal class CartUpdatePreLockCartProducer @Inject constructor(
    private val transactor: Transactor,
    private val cartUpdateContextResolver: CartUpdateContextResolver,
    private val cartUpdateItemsResolver: CartUpdateItemsResolver,
) : Producer {
    @Produces
    fun produces(
        request: CartUpdateRequest,
        requestItems: List<CartItemForUpdate>,
        requestedPrepacks: CartUpdateRequestedPrepacks,
    ): CartUpdatePreLockCart {
        return transactor.callPrimaryReadOnly { session ->
            val dbCart = CartQueries.findByToken(session, request.cartToken)
            CartUpdatePreLockCart(
                context = cartUpdateContextResolver.resolveContext(
                    session = session,
                    dbCart = dbCart,
                    isForBrandInvoice = request.isForBrandInvoice,
                    updatingUserToken = cartUpdateContextResolver.resolveUpdatingUserToken(
                        isForBrandInvoice = request.isForBrandInvoice,
                    ),
                ),
                cartItemsToModify = cartUpdateItemsResolver.resolve(
                    session = session,
                    dbCart = dbCart,
                    requestItems = requestItems,
                    requestedPrepacks = requestedPrepacks,
                ),
            )
        }
    }
}
