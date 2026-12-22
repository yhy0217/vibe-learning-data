package com.faire.catalogs.inventory.api

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.WriteSession
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.Product
import org.joda.time.DateTime

/**
 * Manager interface for updating product inventory.
 */
interface ProductInventoryManager {

    fun updateOnHandInventory(
        productToken: Token<PRODUCT>,
        quantities: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
        changeSource: ProductCreationSource? = null,
    )

    fun updateOnHandInventories(
        onHandUnitsByOptionTokens: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
        changeSource: ProductCreationSource? = null,
    )

    fun resetInStockInventoryToUntracked(brandToken: Token<BRAND>)

    /**
     * The following are temporary functions needed for the transition from a single inventory unit to on hand,
     * committed & available units. Code paths using it should be deleted after the feature is fully rolled out.
     */
    fun updateAvailableInventory(
        productToken: Token<PRODUCT>,
        quantities: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
        changeSource: ProductCreationSource? = null,
    )

    fun updateAvailableInventories(
        availableUnitsByOptionTokens: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
        changeSource: ProductCreationSource? = null,
    )

    fun updateAvailableInventoryAndStates(
        session: WriteSession,
        inventoryUpdates: List<InventoryAndStateUpdate>,
        changeSource: ProductCreationSource?,
    )
}

/**
 * Small wrapper around an inventory quantity and the state of an option.
 */
class InventoryAndStateUpdate(
    val productOptionToken: Token<PRODUCT_OPTION>,
    val inventoryQuantity: InventoryQuantity,
    val state: Product.LifecycleState?,
    val backorderedUntilDate: DateTime?,
)
