package com.faire.carts.v2

import com.faire.carts.persistence.AccountUserQueries
import com.faire.carts.persistence.DbBrandCart
import com.faire.carts.persistence.DbBrandCartCollaborator
import com.faire.carts.persistence.DbBrandCartCollaboratorTable
import com.faire.carts.persistence.DbBrandCartTable
import com.faire.carts.persistence.UserQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART_COLLABORATION)
internal class BrandCartCollaborationService @Inject constructor(
    private val transactor: Transactor,
    private val dbBrandCartCollaboratorFactory: DbBrandCartCollaborator.Factory,
) {
    fun addBrandCartCollaborator(
        userToken: Token<USER>,
        brandCartToken: Token<BRAND_CART>,
    ) {
        transactor.callPrimary { session ->
            val dbBrandCart = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.token, brandCartToken)
            }.uniqueResult()!!
            internalAddBrandCartCollaborator(session, userToken, dbBrandCart)
        }
    }

    private fun internalAddBrandCartCollaborator(
        session: WriteSession,
        userToken: Token<USER>,
        dbBrandCart: DbBrandCart,
    ) {
        require(AccountUserQueries.userBelongsToRetailer(session, userToken, dbBrandCart.retailerToken!!)) {
            "Added collaborator must belong to the same retailer"
        }

        val dbUser = UserQueries.findByToken(session, userToken)

        if (!collaboratorExistsByUserAndBrandCart(session, userToken, dbBrandCart.token)) {
            dbBrandCartCollaboratorFactory.create(
                session = session,
                user = dbUser,
                brandCart = dbBrandCart,
            )
        }
    }

    private fun collaboratorExistsByUserAndBrandCart(
        session: ReadSession,
        userToken: Token<USER>,
        brandCartToken: Token<BRAND_CART>,
    ): Boolean {
        return session.createYawnCriteria(DbBrandCartCollaboratorTable) { collaborators ->
            addEq(collaborators.userToken, userToken)
            addEq(collaborators.brandCartToken, brandCartToken)
        }.exists()
    }
}
