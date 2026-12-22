package com.faire.carts

import com.faire.carts.persistence.DbCartItem
import com.faire.carts.v2.CartProductForCartUpdate
import com.faire.carts.v2.CartProductOptionForCartUpdate
import com.faire.carts.validators.OpenSizingCartItemGrouping
import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Logic to ensure that prepacks and open-sizing products maintain consistent `selected` state across all cart items
 * that make up the prepack or open-sizing group
 */
@Singleton
internal class GroupedCartItemSelectionCalculator @Inject constructor(
    private val cartItemGroupKeyFactory: CartItemGroupKeyFactory,
) {
    /**
     * Groups prepack and open-sizing cart items so `Groups.of` can be used to look up a group for a cart item.
     *
     * [newlyAddedProductOptionTokens] must be passed in for a new item that isn't in [candidateRows] yet.
     */
    fun groupsOf(
        session: WriteSession,
        candidateRows: Collection<DbCartItem>,
        productOptionTokenToProductOptions: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartUpdate> = mapOf(),
        newlyAddedProductOptionTokens: Set<Token<PRODUCT_OPTION>> = setOf(),
    ): Groups {
        val prepackRowsByCollectionToken = candidateRows
            .filter { it.productCollectionToken != null }
            .groupBy { it.productCollectionToken!! }

        val openSizingRows = candidateRows.filter { it.productCollectionToken == null && it.product.isOpenSizing() }
        if (openSizingRows.isEmpty() && newlyAddedProductOptionTokens.isEmpty()) {
            return Groups(prepackRowsByCollectionToken, mapOf(), mapOf())
        }

        val styleKeysByProductOptionToken = cartItemGroupKeyFactory.styleKeysFromSessionWithEnglishStyleNameOverride(
            session = session,
            productOptionTokens = openSizingRows.mapToSet { it.productOptionToken } + newlyAddedProductOptionTokens,
            productOptionTokenToProductOptions = productOptionTokenToProductOptions,
        )
        val openSizingRowsByGroupKey = OpenSizingCartItemGrouping.groupExistingNonPrepackRowsByGroupKey(
            session = session,
            dbCartItems = openSizingRows,
            styleKeysByProductOptionToken = styleKeysByProductOptionToken,
            // `selected` state is kept consistent across the whole style regardless of shipping window
            // since users meet the MOQ across all cart items. This ensures consistency with MOQ validation in checkout
            // and is consistent with how `savedForLater` is updated.
            includeShippingWindow = false,
        )

        return Groups(prepackRowsByCollectionToken, openSizingRowsByGroupKey, styleKeysByProductOptionToken)
    }

    internal class Groups(
        private val prepackRowsByCollectionToken: Map<Token<PREPACK>, List<DbCartItem>>,
        private val openSizingRowsByGroupKey: Map<CartItemGroupKey, List<DbCartItem>>,
        private val styleKeysByProductOptionToken: Map<Token<PRODUCT_OPTION>, String?>,
    ) {
        fun of(session: WriteSession, dbCartItem: DbCartItem): List<DbCartItem> {
            val group = when {
                dbCartItem.productCollectionToken != null ->
                    prepackRowsByCollectionToken[dbCartItem.productCollectionToken].orEmpty()
                dbCartItem.product.isOpenSizing() ->
                    openSizingRowsByGroupKey.values.firstOrNull { dbCartItem in it }.orEmpty()
                else -> listOf()
            }
            return group.filter { it.token != dbCartItem.token }
        }

        /** Returns existing cart items of the same prepack or open-sizing group when a new cart item is added */
        fun of(
            session: WriteSession,
            item: UpdateRequestCartItem,
            productOptionTokenToProductOptions: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartUpdate>,
            productTokenToProducts: Map<Token<PRODUCT>, CartProductForCartUpdate>,
        ): List<DbCartItem> {
            return when {
                item.productCollectionToken != null -> prepackRowsByCollectionToken[item.productCollectionToken].orEmpty()
                OpenSizingCartItemGrouping.isOpenSizingRequestItem(item, productOptionTokenToProductOptions, productTokenToProducts) -> {
                    // We intentionally use the key without the shipping window here
                    // and require that all sizes be selected or deselected together for MOQ enforcement
                    // even if they are rendered separate cart items based on shipping window
                    val groupKey = OpenSizingCartItemGrouping.groupKeyForRequestItem(
                        item = item,
                        productOptionTokenToProductOptions = productOptionTokenToProductOptions,
                        styleKeysByProductOptionToken = styleKeysByProductOptionToken,
                    )
                    openSizingRowsByGroupKey[groupKey].orEmpty()
                }
                else -> listOf()
            }
        }
    }
}
