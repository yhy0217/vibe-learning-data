package com.faire.carts.availability

import com.faire.carts.CartItemGroupKey
import com.faire.carts.CartItemGroupKeyFactory
import com.faire.carts.persistence.CartItemQueries
import com.faire.carts.persistence.CartQueries
import com.faire.carts.persistence.DbCartItem
import com.faire.carts.persistence.DbProductTable
import com.faire.carts.persistence.ItemCustomizationQueries
import com.faire.carts.persistence.ProductOptionLocalizedVariationFieldsQueries
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LiveUnavailableCartItemDismisser @Inject constructor(
    private val transactor: Transactor,
    private val unavailableCartItemProducerGraph: CartItemUnavailableStatusGraph,
    private val cartItemGroupKeyFactory: CartItemGroupKeyFactory,
) {
    fun dismissIfLiveUnavailable(cartItemToken: Token<CART_ITEM>) {
        val candidates = transactor.callPrimaryReadOnly { session ->
            loadDismissalCandidates(session, cartItemToken)
        }
        if (candidates.isEmpty()) return

        val unavailableTokens = unavailableCartItemProducerGraph.produces(candidates).keys
        if (unavailableTokens.isEmpty()) return

        transactor.callPrimary { session ->
            val dbCartItems = CartItemQueries.findByTokens(session, unavailableTokens)
            for (dbCartItem in dbCartItems) {
                if (!dbCartItem.isDismissible()) continue
                dbCartItem.updateQuantity(0L)
                session.update(dbCartItem)
            }
        }
    }

    private fun loadDismissalCandidates(
        session: ReadSession,
        cartItemToken: Token<CART_ITEM>,
    ): List<CartItemForAvailabilityCheck> {
        val dbCartItem = CartItemQueries.findByTokenOrNull(session, cartItemToken) ?: return listOf()
        if (!dbCartItem.isDismissible()) return listOf()

        val prepackToken = dbCartItem.productCollectionToken
        if (prepackToken != null) {
            return CartItemQueries.getItemsByProductCollectionToken(session, dbCartItem.cartToken, listOf(prepackToken))
                .filter { it.isDismissible() }
                .map { it.toAvailabilityCheck() }
        }

        if (!isOpenSizingProduct(session, dbCartItem.productToken)) {
            return listOf(dbCartItem.toAvailabilityCheck())
        }

        val openSizingItems = CartQueries.findOpenSizingItemsForProducts(
            session = session,
            cartToken = dbCartItem.cartToken,
            productTokens = listOf(dbCartItem.productToken),
        ).filter { it.checkedOutAt == null }

        if (openSizingItems.isEmpty()) {
            return listOf(dbCartItem.toAvailabilityCheck())
        }

        val styleKeysByProductOptionToken = cartItemGroupKeyFactory.styleKeysFromSession(
            session = session,
            legacyStyleNamesByProductOptionToken = ProductOptionLocalizedVariationFieldsQueries
                .getStyleNameByProductOptionTokens(
                    session = session,
                    productOptionTokens = openSizingItems.mapToSet { it.productOptionToken },
                ),
        )
        val customizationKeysByCartItemToken = ItemCustomizationQueries.findKeysByCartItemTokens(
            session = session,
            cartItemTokens = openSizingItems.mapToSet { it.token },
        )

        fun groupKey(item: DbCartItem): CartItemGroupKey {
            return CartItemGroupKey(
                productToken = item.productToken,
                styleKey = styleKeysByProductOptionToken[item.productOptionToken],
                cartItemCustomizationKeys = (customizationKeysByCartItemToken[item.token] ?: listOf())
                    .sortedWith(compareBy({ it.productCustomizationToken.id }, { it.customizationValue })),
            )
        }

        val acknowledgedGroupKey = groupKey(dbCartItem)
        return openSizingItems
            .asSequence()
            .filter { groupKey(it) == acknowledgedGroupKey }
            .map { it.toAvailabilityCheck() }
            .toList()
    }

    private fun isOpenSizingProduct(session: ReadSession, productToken: Token<PRODUCT>): Boolean {
        val perStyleMinOrderQuantity = session.createYawnProjectedCriteria(DbProductTable) { products ->
            addEq(products.token, productToken)
            project(products.perStyleMinOrderQuantity)
        }.uniqueResult() ?: return false
        return perStyleMinOrderQuantity > 0L
    }

    private fun DbCartItem.isDismissible(): Boolean = hasPositiveQuantity && checkedOutAt == null

    private fun DbCartItem.toAvailabilityCheck(): CartItemForAvailabilityCheck {
        return CartItemForAvailabilityCheck(
            cartItemToken = token,
            productToken = productToken,
            productOptionToken = productOptionToken,
            prepackToken = productCollectionToken,
        )
    }
}
