package com.faire.carts.actions

import com.faire.api.ApiException.Companion.badRequest
import com.faire.carts.UpdateRequestCartItem
import com.faire.carts.proto.CartsServiceShouldUpdateBrandInvoiceCartBlockingServer
import com.faire.carts.proto.ShouldUpdateBrandInvoiceCartRequest
import com.faire.carts.proto.ShouldUpdateBrandInvoiceCartResponse
import com.faire.carts.v2.DraftOrderCartUpdateChecker
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.CART
import com.faire.misk.authentication.BackendAccess
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(CART)
internal class ShouldUpdateBrandInvoiceCartAction @Inject constructor(
    private val draftOrderCartUpdateChecker: DraftOrderCartUpdateChecker,
) : WebAction, CartsServiceShouldUpdateBrandInvoiceCartBlockingServer {
    @BackendAccess
    @LogRequest
    override fun ShouldUpdateBrandInvoiceCart(
        request: ShouldUpdateBrandInvoiceCartRequest,
    ): ShouldUpdateBrandInvoiceCartResponse {
        val token = request.token ?: throw badRequest("Missing token")
        val items = request.items.map { UpdateRequestCartItem.fromUpdateRequestCartItemProto(it) }

        val shouldUpdate = draftOrderCartUpdateChecker.shouldUpdateDraftOrderCart(
            token.toToken(),
            items,
            request.requestedShipDate,
        )
        return ShouldUpdateBrandInvoiceCartResponse(shouldUpdate = shouldUpdate)
    }
}
