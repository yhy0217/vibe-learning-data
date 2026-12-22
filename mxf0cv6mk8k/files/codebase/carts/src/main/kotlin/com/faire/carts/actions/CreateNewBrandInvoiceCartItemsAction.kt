package com.faire.carts.actions

import com.faire.api.ApiException.Companion.badRequest
import com.faire.carts.CartsCartManager
import com.faire.carts.UpdateRequestCartItem
import com.faire.carts.producers.UnsavedImageOwnersProducer
import com.faire.carts.proto.CartsServiceCreateNewBrandInvoiceCartItemsBlockingServer
import com.faire.carts.proto.CreateNewBrandInvoiceCartItemsRequest
import com.faire.carts.proto.CreateNewBrandInvoiceCartItemsResponse
import com.faire.common.TokenType.CART
import com.faire.common.toToken
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.persistence.Transactor
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.CART)
@OpenForTesting
internal class CreateNewBrandInvoiceCartItemsAction @Inject constructor(
    private val transactor: Transactor,
    private val cartsCartManager: CartsCartManager,
    private val unsavedImageOwnersProducer: UnsavedImageOwnersProducer,
) : WebAction, CartsServiceCreateNewBrandInvoiceCartItemsBlockingServer {

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.ALL])
    @DoNotLogRequest
    override fun CreateNewBrandInvoiceCartItems(
        request: CreateNewBrandInvoiceCartItemsRequest,
    ): CreateNewBrandInvoiceCartItemsResponse {
        val cartToken = request.token?.toToken<CART>() ?: throw badRequest("Missing token")
        val items = request.items.map { UpdateRequestCartItem.fromUpdateRequestCartItemProto(it) }

        val prefetchedImageOwners = unsavedImageOwnersProducer.produces(
            cartToken = cartToken,
            customizations = items.flatMap { it.customizations },
        ).ownerByImageToken
        return transactor.callPrimary { session ->
            val itemTokens = cartsCartManager.createNewCartItems(session, cartToken, items, prefetchedImageOwners)
            CreateNewBrandInvoiceCartItemsResponse(
                itemTokens = itemTokens.map { it.id },
            )
        }
    }
}
