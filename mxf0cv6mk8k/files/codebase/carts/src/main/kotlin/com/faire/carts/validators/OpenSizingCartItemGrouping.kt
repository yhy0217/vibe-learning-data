package com.faire.carts.validators

import com.faire.carts.CartItemCustomizationKey
import com.faire.carts.CartItemGroupKey
import com.faire.carts.UpdateRequestCartItem
import com.faire.carts.persistence.CrdbConstants
import com.faire.carts.persistence.DbCartItem
import com.faire.carts.persistence.DbProductOptionFlattenedTable
import com.faire.carts.persistence.ItemCustomizationQueries
import com.faire.carts.sortedCanonically
import com.faire.carts.toCartItemCustomizationKey
import com.faire.carts.v2.CartProductForCartUpdate
import com.faire.carts.v2.CartProductOptionForCartUpdate
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.core.protos.ShippingWindow
import com.faire.persistence.WriteSession
import com.faire.persistence.asReadOnly
import com.faire.persistence.createYawnCriteria

/**
 * Grouping helpers for open-sizing cart items: groups request items and existing rows by their open-sizing
 * item (product + style + customizations) so validators reason about the whole group.
 *
 * The style comes in as `styleKeysByProductOptionToken`, resolved once per request by
 * [com.faire.carts.CartItemGroupKeyFactory]. Resolving it here per call would let request keys and
 * existing-row keys disagree within one validation, which is the failure the shared resolution prevents.
 */
internal object OpenSizingCartItemGrouping {
    fun isOpenSizingRequestItem(
        item: UpdateRequestCartItem,
        productOptionTokenToProductOptions: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartUpdate>,
        productTokenToProducts: Map<Token<PRODUCT>, CartProductForCartUpdate>,
    ): Boolean {
        // items in a prepack should sell as pre-pack, not open-sizing
        if (item.productCollectionToken != null) return false
        val productOption = productOptionTokenToProductOptions[item.productOptionToken] ?: return false
        val product = productTokenToProducts[productOption.productToken] ?: return false
        return product.isOpenSizing
    }

    fun groupKeyForRequestItem(
        item: UpdateRequestCartItem,
        productOptionTokenToProductOptions: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartUpdate>,
        styleKeysByProductOptionToken: Map<Token<PRODUCT_OPTION>, String?>,
    ): CartItemGroupKey {
        val productOption = productOptionTokenToProductOptions.getValue(item.productOptionToken)
        return CartItemGroupKey(
            productToken = productOption.productToken,
            styleKey = styleKeysByProductOptionToken[item.productOptionToken],
            cartItemCustomizationKeys = item.customizations.map { it.toCartItemCustomizationKey() }.sortedCanonically(),
        )
    }

    /**
     * Same as [groupKeyForRequestItem], but also keys by shipping window. Open-sizing options are displayed to
     * the retailer as one tile per (style, shipping window) -- see [com.faire.carts.producers.CartItemV2Producer]
     * -- so a savedForLater consistency check must key the same way, or it will flag two options that are each
     * internally consistent within their own displayed tile as one "mixed" group.
     */
    fun groupKeyForRequestItemWithShipWindow(
        item: UpdateRequestCartItem,
        productOptionTokenToProductOptions: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartUpdate>,
        styleKeysByProductOptionToken: Map<Token<PRODUCT_OPTION>, String?>,
    ): CartItemGroupKey {
        val productOption = productOptionTokenToProductOptions.getValue(item.productOptionToken)
        return groupKeyForRequestItem(
            item = item,
            productOptionTokenToProductOptions = productOptionTokenToProductOptions,
            styleKeysByProductOptionToken = styleKeysByProductOptionToken,
        ).copy(shippingWindow = productOption.expectedShipWindow)
    }

    fun loadExistingRowsForGrouping(
        session: WriteSession,
        dbCartItems: Collection<DbCartItem>,
        styleKeysByProductOptionToken: Map<Token<PRODUCT_OPTION>, String?>,
    ): List<CartItemForPerStyleMinOrderQuantityValidation> {
        val keyComponents = loadKeyComponents(session, dbCartItems)
        return dbCartItems.map { dbCartItem ->
            CartItemForPerStyleMinOrderQuantityValidation(
                customizationKeys = keyComponents.customizationKeysByCartItem[dbCartItem.token] ?: listOf(),
                productOptionToken = dbCartItem.productOptionToken,
                quantity = dbCartItem.quantity,
                productOptionStyleKey = styleKeysByProductOptionToken[dbCartItem.productOptionToken],
                productToken = dbCartItem.productToken,
            )
        }
    }

    /**
     * Groups existing non-prepack rows by open-sizing item key. When [includeShippingWindow] is true, each row's
     * shipping window is included (see [groupKeyForRequestItemWithShipWindow]) so the result matches keys built
     * by that function. The window is resolved from each row's own flattened product option (the same source
     * the request-side key reads), so existing rows still match request keys even when they reference options
     * absent from the request. When false, rows are merged across shipping windows, matching
     * [groupKeyForRequestItem].
     */
    fun groupExistingNonPrepackRowsByGroupKey(
        session: WriteSession,
        dbCartItems: Collection<DbCartItem>,
        styleKeysByProductOptionToken: Map<Token<PRODUCT_OPTION>, String?>,
        includeShippingWindow: Boolean = true,
    ): Map<CartItemGroupKey, List<DbCartItem>> {
        val nonPrepackRows = dbCartItems.filter { it.productCollectionToken == null }
        val keyComponents = loadKeyComponents(session, nonPrepackRows)
        val shippingWindowByOption = if (includeShippingWindow) {
            loadShippingWindowsByOption(session, nonPrepackRows.mapToSet { it.productOptionToken })
        } else {
            mapOf()
        }
        return nonPrepackRows.groupBy { dbCartItem ->
            CartItemGroupKey(
                productToken = dbCartItem.productToken,
                styleKey = styleKeysByProductOptionToken[dbCartItem.productOptionToken],
                cartItemCustomizationKeys = (keyComponents.customizationKeysByCartItem[dbCartItem.token] ?: listOf())
                    .sortedCanonically(),
                shippingWindow = shippingWindowByOption[dbCartItem.productOptionToken],
            )
        }
    }

    private fun loadShippingWindowsByOption(
        session: WriteSession,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, ShippingWindow?> {
        return productOptionTokens.chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE)
            .flatMap { chunk ->
                session.createYawnCriteria(DbProductOptionFlattenedTable) { productOptions ->
                    addIn(productOptions.token, chunk)
                }
                    .list()
                    .asReadOnly(session)
                    .mapNotNull { it.cartProductOptionFlattened }
            }
            .associate { it.token to it.expectedShipWindow }
    }

    private fun loadKeyComponents(
        session: WriteSession,
        dbCartItems: Collection<DbCartItem>,
    ): KeyComponents {
        return KeyComponents(
            customizationKeysByCartItem = ItemCustomizationQueries.findKeysByCartItemTokens(
                session = session,
                cartItemTokens = dbCartItems.mapToSet { it.token },
            ),
        )
    }

    private data class KeyComponents(
        val customizationKeysByCartItem: Map<Token<CART_ITEM>, List<CartItemCustomizationKey>>,
    )
}

internal fun CartItemForPerStyleMinOrderQuantityValidation.toCartItemGroupKey(): CartItemGroupKey {
    return CartItemGroupKey(
        productToken = productToken,
        styleKey = productOptionStyleKey,
        cartItemCustomizationKeys = customizationKeys.sortedCanonically(),
    )
}
