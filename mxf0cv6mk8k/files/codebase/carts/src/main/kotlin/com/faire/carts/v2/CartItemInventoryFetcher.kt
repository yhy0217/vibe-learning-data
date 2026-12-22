package com.faire.carts.v2

import com.faire.carts.proto.GetItemInventoryRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.localization.StringTranslator
import com.faire.proto.carts.ItemInventoryResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Fetcher class used to retrieve inventory information for cart items.
 */
@Singleton
class CartItemInventoryFetcher @Inject internal constructor(
    private val cartDataFetcher: CartDataFetcher,
    private val cartAuthChecker: CartAuthChecker,
    private val stringTranslator: StringTranslator,
    private val dataLoader: DataLoader,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
) {
    fun getItemInventory(request: GetItemInventoryRequest): ItemInventoryResponse {
        val cartToken = request.cartToken!!.toToken<CART>()
        val brandTokens = request.brandTokens.map { it.toToken<BRAND>() }
        cartAuthChecker.assertCartAccess(cartToken)

        val cartItems = cartDataFetcher.getCartItemsForInventoryOptimized(cartToken, brandTokens)
            .sortedBy { it.cartItemToken }
        val collectionTokenToItems = dataLoader.getActiveCollectionItems(
            cartItems.mapNotNullToSet { it.productCollectionToken?.toToken() },
        )

        val productCollectionAggregateQuantities = cartItems
            .filter { it.productCollectionToken != null }
            .groupBy { it.productCollectionToken }
            .mapValues { it.value.sumOf { item -> item.quantity } }
        val inventoryItems = mutableMapOf<String, ItemInventoryResponse.InventoryItem>()
        val processedCollectionToken = mutableSetOf<String>()

        for (cartItemForInventory in cartItems) {
            val productionOptionToken: String
            val quantity: Long
            val aggregateQuantity: Long

            if (cartItemForInventory.productCollectionToken != null) {
                if (cartItemForInventory.productCollectionToken in processedCollectionToken) {
                    continue
                }
                val collectionItems = collectionTokenToItems.getOrElse(cartItemForInventory.productCollectionToken.toToken()) { listOf() }
                val itemInCollection = collectionItems.firstOrNull { it.productOptionToken.id == cartItemForInventory.productOptionToken }

                productionOptionToken = cartItemForInventory.productCollectionToken
                quantity = cartItemForInventory.quantity.div(itemInCollection?.quantity ?: 1)
                aggregateQuantity = productCollectionAggregateQuantities.getValue(cartItemForInventory.productCollectionToken)
                processedCollectionToken.add(cartItemForInventory.productCollectionToken)
            } else {
                productionOptionToken = cartItemForInventory.productOptionToken!!
                quantity = cartItemForInventory.quantity
                aggregateQuantity = cartItemForInventory.quantity
            }

            inventoryItems[cartItemForInventory.token] = ItemInventoryResponse.InventoryItem(
                productToken = cartItemForInventory.productToken,
                productOptionToken = productionOptionToken,
                customizations = cartItemForInventory.customizations,
                includesTester = cartItemForInventory.includesTester,
                quantity = quantity,
                aggregateQuantity = aggregateQuantity,
            )
        }

        val brandCartsActiveCount = cartDataFetcher.getActiveBrandCartsCount(cartToken).toInt()

        val isMobile = actionScopedRequestInformation.getIfInScope()?.isMobileApp == true
        val totalBrandsInCartFormatted = when {
            (brandCartsActiveCount > 99) && isMobile -> stringTranslator.get("cart.max_mobile_brand_count_in_cart")
            (brandCartsActiveCount > 999) -> stringTranslator.get("cart.max_brand_count_in_cart")
            else -> brandCartsActiveCount.toString()
        }

        return ItemInventoryResponse(
            cartToken = cartToken.id,
            cartItemTokenToInventoryItem = inventoryItems,
            totalBrandsInCartFormatted = totalBrandsInCartFormatted,
        )
    }

    /**
     * Interface used to load data for the fetcher.
     */
    interface DataLoader {
        fun getActiveCollectionItems(
            productCollectionTokens: Collection<Token<PREPACK>>,
        ): Map<Token<PREPACK>, List<CollectionItem>>
    }
}

/**
 * Data class used to represent a collection item from the data loader.
 */
data class CollectionItem(
    val productOptionToken: Token<PRODUCT_OPTION>,
    val quantity: Long,
)
