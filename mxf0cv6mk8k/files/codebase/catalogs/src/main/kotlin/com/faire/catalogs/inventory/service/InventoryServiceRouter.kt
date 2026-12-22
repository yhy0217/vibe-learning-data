package com.faire.catalogs.inventory.service

import com.faire.catalogs.inventory.api.InventoryQuantityReader
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.WriteSession
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.InventoryAdjustment
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.InventoryQuantity.Quantity

internal data class ProductOptionInventoryAdjustment(
    val productOptionToken: Token<PRODUCT_OPTION>,
    val adjustment: InventoryAdjustment.Adjustment,
)

internal data class ProductInventoryReset(
    val productToken: Token<PRODUCT>,
    val onHandQuantitiesByProductOptionToken: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
    val committedQuantitiesByProductOptionToken: Map<Token<PRODUCT_OPTION>, Quantity>,
)

internal data class ProductAvailableUnitsReset(
    val productToken: Token<PRODUCT>,
    val availableQuantitiesByProductOptionToken: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
)

internal interface InventoryServiceRouter : InventoryQuantityReader {
    fun lockForWrite(
        session: WriteSession,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    )

    fun resetOnHandUnitsInSession(
        session: WriteSession,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>,
        onHandQuantity: InventoryQuantity,
        changeSource: ProductCreationSource?,
        inventoryLocationToken: Token<INVENTORY_LOCATION>? = null,
    )

    fun resetAvailableUnits(
        session: WriteSession,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>,
        availableQuantity: InventoryQuantity,
        changeSource: ProductCreationSource?,
        inventoryLocationToken: Token<INVENTORY_LOCATION>? = null,
    )

    /**
     * Resets available units for products that all belong to [brandToken].
     *
     * Every product in [resets] MUST be owned by [brandToken].
     */
    fun resetAvailableUnitsForBrand(
        session: WriteSession,
        brandToken: Token<BRAND>,
        resets: List<ProductAvailableUnitsReset>,
        changeSource: ProductCreationSource?,
        inventoryLocationToken: Token<INVENTORY_LOCATION>? = null,
    )

    fun adjustOnHandUnits(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        adjustments: List<ProductOptionInventoryAdjustment>,
        changeSource: ProductCreationSource?,
        inventoryLocationToken: Token<INVENTORY_LOCATION>? = null,
    )

    fun adjustCommittedUnits(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        adjustments: List<ProductOptionInventoryAdjustment>,
        changeSource: ProductCreationSource?,
        inventoryLocationToken: Token<INVENTORY_LOCATION>? = null,
    )

    fun resetOnHandUnits(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        quantitiesByProductOptionToken: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
        changeSource: ProductCreationSource?,
        inventoryLocationToken: Token<INVENTORY_LOCATION>? = null,
    )

    fun resetCommittedUnits(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        quantitiesByProductOptionToken: Map<Token<PRODUCT_OPTION>, Quantity>,
        changeSource: ProductCreationSource?,
        inventoryLocationToken: Token<INVENTORY_LOCATION>? = null,
    )

    /**
     * Resets on-hand and committed units for products that all belong to [brandToken].
     *
     * Every product in [resets] MUST be owned by [brandToken].
     */
    fun resetUnitsForBrand(
        session: WriteSession,
        brandToken: Token<BRAND>,
        resets: List<ProductInventoryReset>,
        changeSource: ProductCreationSource?,
        inventoryLocationToken: Token<INVENTORY_LOCATION>? = null,
    )
}
