package com.faire.carts.v2

import com.faire.carts.persistence.CartQueries
import com.faire.carts.persistence.DbItemCustomizationTable
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.ITEM_CUSTOMIZATION
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartsDraftOrderCartUpdateCheckerDataLoader @Inject constructor(
    private val transactor: Transactor,
) : DraftOrderCartUpdateChecker.DataLoader {
    override fun getCartRequestedShipDate(cartToken: Token<CART>): Long? {
        return transactor.callPrimaryReadOnly { session ->
            val dbCart = CartQueries.findByToken(session, cartToken)
            dbCart.getRequestedShipDates().entries.singleOrNull()?.value
        }
    }

    override fun getCartItems(cartToken: Token<CART>): List<UpdateCheckerCartItem> {
        return transactor.callPrimaryReadOnly { session ->
            val dbCart = CartQueries.findByToken(session, cartToken)
            dbCart.getItems(includeDeleted = true).map { item ->
                UpdateCheckerCartItem(
                    uniqueCustomizationKey = item.uniqueCustomizationKey,
                    quantity = item.quantity,
                    includesTester = item.includesTester,
                )
            }
        }
    }

    override fun getItemCustomizations(
        tokens: Collection<Token<ITEM_CUSTOMIZATION>>,
    ): Map<Token<ITEM_CUSTOMIZATION>, UpdateCheckerItemCustomization> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbItemCustomizationTable) { customizations ->
                addIn(customizations.token, tokens)
            }.list()
                .associate { item ->
                    Pair(item.token, UpdateCheckerItemCustomization(item.type, item.value))
                }
        }
    }
}
