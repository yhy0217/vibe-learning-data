package com.faire.carts.actions

import com.faire.api.ApiException.Companion.badRequest
import com.faire.carts.persistence.BrandQueries
import com.faire.carts.persistence.DbBrandCart
import com.faire.carts.persistence.DbBrandCartTable
import com.faire.carts.persistence.DbCartTable
import com.faire.carts.proto.CartsServiceUpdateRequestedShipDateBlockingServer
import com.faire.carts.proto.UpdateRequestedShipDateRequest
import com.faire.carts.proto.UpdateRequestedShipDateResponse
import com.faire.carts.toBrandCartRequestedShipDate
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.CART
import com.faire.misk.authentication.BackendAccess
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(CART)
internal class UpdateRequestedShipDateAction @Inject constructor(
    private val transactor: Transactor,
    private val dbBrandCartFactory: DbBrandCart.Factory,
) : WebAction, CartsServiceUpdateRequestedShipDateBlockingServer {
    @BackendAccess
    @LogRequest
    override fun UpdateRequestedShipDate(request: UpdateRequestedShipDateRequest): UpdateRequestedShipDateResponse {
        val token = request.token?.toToken<TokenType.CART>() ?: throw badRequest("Missing token")
        val brandToken = request.brandToken?.toToken<BRAND>() ?: throw badRequest("Missing brandToken")
        transactor.callPrimary { session ->
            var dbBrandCart = findBrandCartByBrandToken(session, token, brandToken)

            if (dbBrandCart == null) {
                val dbCart = session.createYawnCriteria(DbCartTable) { cart ->
                    addEq(cart.token, token)
                }
                    .uniqueResult()!!
                val fulfilledByFaireStatus = BrandQueries.getFulfilledByFaireStatusByToken(
                    session,
                    brandToken,
                )
                // For brand invoice and trade shows we might not have a brand cart associated with the cart. Create one here.
                dbBrandCart = dbBrandCartFactory.create(
                    session = session,
                    token = Token.generate(),
                    dbCart = dbCart,
                    brandToken = brandToken,
                    fulfilledByFaireStatus = fulfilledByFaireStatus,
                )
            }

            dbBrandCart.requestedShipDate = request.requestedShipDate?.toBrandCartRequestedShipDate()
            session.save(dbBrandCart)
        }
        return UpdateRequestedShipDateResponse()
    }

    private fun findBrandCartByBrandToken(
        session: ReadSession,
        cartToken: Token<TokenType.CART>,
        brandToken: Token<BRAND>,
    ): DbBrandCart? {
        return session.createYawnCriteria(DbBrandCartTable) { brandCart ->
            addEq(brandCart.cartToken, cartToken)
            addEq(brandCart.brandToken, brandToken)
        }
            .uniqueResult()
    }
}
