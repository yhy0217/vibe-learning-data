package com.faire.carts.actions

import com.faire.api.ApiException.Companion.notFound
import com.faire.carts.persistence.DbCartTable
import com.faire.carts.proto.CartsServiceGetBrandInvoiceOrPurchaseOrderCartsBlockingServer
import com.faire.carts.proto.GetBrandInvoiceOrPurchaseOrderCartsRequest
import com.faire.carts.proto.GetBrandInvoiceOrPurchaseOrderCartsResponse
import com.faire.common.TokenType.CART
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.CART
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.UserRole
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction
import org.hibernate.sql.JoinType.LEFT_OUTER_JOIN

@Singleton
@TagProductArea(CART)
internal class GetBrandInvoiceOrPurchaseOrderCartsAction @Inject constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
) : WebAction, CartsServiceGetBrandInvoiceOrPurchaseOrderCartsBlockingServer {
    @BackendAccess
    @UserSession(allowedRoles = [UserRole.ALL], optional = true)
    @LogRequest
    override fun GetBrandInvoiceOrPurchaseOrderCarts(
        request: GetBrandInvoiceOrPurchaseOrderCartsRequest,
    ): GetBrandInvoiceOrPurchaseOrderCartsResponse {
        val tokens = request.tokens.map { it.toToken<CART>() }
        val carts = transactor.callPrimaryReadOnly { session ->
            val dbCarts = session.createYawnCriteria(DbCartTable) { carts ->
                val items = join(carts.items, joinType = LEFT_OUTER_JOIN)
                join(items.customizations, joinType = LEFT_OUTER_JOIN)
                val cartItemTaxDetails = join(items.cartItemTaxDetails, joinType = LEFT_OUTER_JOIN)
                join(cartItemTaxDetails.taxDetail, joinType = LEFT_OUTER_JOIN)
                join(items.brandCart, joinType = LEFT_OUTER_JOIN)
                val products = join(items.product, joinType = LEFT_OUTER_JOIN)
                join(products.taxonomyType, joinType = LEFT_OUTER_JOIN)
                join(items.productOption, joinType = LEFT_OUTER_JOIN)
                addIn(carts.token, tokens)
            }.list()
            val missingTokens = tokens.toSet() - dbCarts.map { it.token }
            if (missingTokens.isNotEmpty()) {
                throw notFound(message = "Cart ${missingTokens.joinToString(", ")} not found")
            }
            dbCarts.associate { it.token.id to wireAdapter.toWire(it) }
        }
        return GetBrandInvoiceOrPurchaseOrderCartsResponse(carts = carts)
    }
}
