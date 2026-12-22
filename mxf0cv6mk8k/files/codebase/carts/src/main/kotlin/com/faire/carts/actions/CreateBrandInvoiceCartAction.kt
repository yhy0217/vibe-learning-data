package com.faire.carts.actions

import com.faire.api.requireRequestNotNull
import com.faire.carts.persistence.BrandQueries
import com.faire.carts.persistence.DbBrandCart
import com.faire.carts.persistence.DbCart
import com.faire.carts.proto.CartsServiceCreateBrandInvoiceCartBlockingServer
import com.faire.carts.proto.CreateBrandInvoiceCartRequest
import com.faire.carts.proto.CreateBrandInvoiceCartResponse
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.core.time.Clock
import com.faire.misk.authentication.BackendAccess
import com.faire.persistence.Transactor
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.CART)
@OpenForTesting
internal class CreateBrandInvoiceCartAction @Inject constructor(
    private val clock: Clock,
    private val transactor: Transactor,
    private val dbBrandCartFactory: DbBrandCart.Factory,
) : WebAction, CartsServiceCreateBrandInvoiceCartBlockingServer {
    @BackendAccess
    @EndpointPriority(Priority.CRITICAL)
    @UserSession(allowedRoles = [UserRole.ALL], optional = true)
    @LogRequest
    override fun CreateBrandInvoiceCart(request: CreateBrandInvoiceCartRequest): CreateBrandInvoiceCartResponse {
        val cartToken = requireRequestNotNull(request.cartToken?.toToken<CART>()) { "missing cartToken" }
        val retailerToken = request.retailerToken?.toToken<RETAILER>()
        val brandToken = requireRequestNotNull(request.brandToken?.toToken<BRAND>()) { "missing brandToken" }

        return transactor.callPrimary { session ->
            val dbCart = DbCart.create(
                session,
                retailerToken,
                now = clock.currentDateTime(),
                cartToken = cartToken,
            )
            val fulfilledByFaireStatus = BrandQueries.getFulfilledByFaireStatusByToken(
                session,
                brandToken,
            )
            dbBrandCartFactory.create(
                session,
                token = Token.generate(),
                dbCart = dbCart,
                brandToken = brandToken,
                fulfilledByFaireStatus = fulfilledByFaireStatus,
            )

            CreateBrandInvoiceCartResponse(
                cartToken = dbCart.token.id,
            )
        }
    }
}
