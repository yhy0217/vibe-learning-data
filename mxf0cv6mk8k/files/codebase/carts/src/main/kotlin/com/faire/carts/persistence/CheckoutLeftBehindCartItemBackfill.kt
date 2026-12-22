package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.core.common.NeverNotify
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnExposedEntityParametrizedBackfill
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.faire.yawn.query.YawnRestrictions
import jakarta.inject.Inject

private val logger = Logger.getLogger(ProductArea.CART)

@TagProductArea(ProductArea.CART)
@NeverNotify
internal class CheckoutLeftBehindCartItemBackfill @Inject constructor(
    private val dbBrandCartFactory: DbBrandCart.Factory,
) : YawnExposedEntityParametrizedBackfill<DbCartItem, CART_ITEM, CheckoutLeftBehindCartItemBackfill.Parameters>() {
    override fun criteria(
        session: ReadSession,
        parameters: Parameters,
    ): EntityYawnQueryBuilder<DbCartItem, *> {
        return session.createYawnCriteria(DbCartItemTable) { cartItems ->
            val carts = join(cartItems.cart)
            val brandCarts = join(cartItems.brandCart)
            addEq(carts.active, true)
            addIsNull(cartItems.checkedOutAt)
            addOr(
                YawnRestrictions.ne(brandCarts.cartToken, cartItems.cartToken),
                YawnRestrictions.and(
                    YawnRestrictions.eq(cartItems.quantity, 0L),
                    YawnRestrictions.eq(cartItems.savedForLater, true),
                ),
            )
            if (parameters.cartTokens.isNotEmpty()) {
                addIn(cartItems.cartToken, parameters.cartTokens)
            }
            if (parameters.cartItemTokens.isNotEmpty()) {
                addIn(cartItems.token, parameters.cartItemTokens)
            }
        }
    }

    override fun backfill(session: WriteSession, entity: DbCartItem, dryRun: Boolean) {
        if (entity.checkedOutAt != null) return

        val clearSavedForLater = entity.quantity == 0L && entity.savedForLater
        val moveToActiveBrandCart = entity.brandCart.cartToken != entity.cartToken
        if (!clearSavedForLater && !moveToActiveBrandCart) return

        if (dryRun) {
            logger.info(
                "Would repair cart item ${entity.token} in cart ${entity.cartToken}" +
                    " [clearSavedForLater=$clearSavedForLater][brandCart=${entity.brandCartToken}]" +
                    "[moveToActiveBrandCart=$moveToActiveBrandCart]",
            )
            return
        }

        if (clearSavedForLater) {
            entity.savedForLater = false
        }
        if (moveToActiveBrandCart) {
            moveToBrandCart(session, entity, findOrCreateActiveBrandCart(session, entity))
        }
        session.update(entity)
    }

    private fun findOrCreateActiveBrandCart(session: WriteSession, dbCartItem: DbCartItem): DbBrandCart {
        return CartQueries.getBrandCarts(
            session = session,
            cartToken = dbCartItem.cartToken,
            brandTokens = setOf(dbCartItem.brandToken),
        ).maxByOrNull { it.createdAt }
            ?: dbBrandCartFactory.create(
                session = session,
                token = Token.generate(),
                dbCart = dbCartItem.cart,
                brandToken = dbCartItem.brandToken,
                fulfilledByFaireStatus = BrandQueries.findFulfilledByFaireStatusByToken(session, dbCartItem.brandToken)
                    ?: FulfilledByFaireStatusType.NOT_ENROLLED,
            )
    }

    private fun moveToBrandCart(session: WriteSession, dbCartItem: DbCartItem, dbBrandCart: DbBrandCart) {
        dbCartItem.brandCartToken = dbBrandCart.token
        dbCartItem.brandCart = dbBrandCart

        if (dbCartItem.quantity > 0L) {
            dbBrandCart.itemCount += 1
            dbBrandCart.hasPositiveQuantityItem = true
            dbBrandCart.lastItemAddedAt = listOfNotNull(dbBrandCart.lastItemAddedAt, dbCartItem.addedToCartAt).max()
            session.update(dbBrandCart)
        }
    }

    internal data class Parameters(
        val cartTokensString: String = "",
        val cartItemTokensString: String = "",
    ) {
        val cartTokens: Set<Token<CART>> = cartTokensString.splitToTokens()
        val cartItemTokens: Set<Token<CART_ITEM>> = cartItemTokensString.splitToTokens()
    }
}
