package com.faire.catalogs.inventory.api

import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.ReadSession
import com.faire.product.resolveProductOptionInventoryQuantities
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.products.inventory.OptionInventoryKey
import com.faire.proto.data.ProductOptionInventoryQuantities

/**
 * On-hand, committed, and available quantities for one product option.
 *
 * Available is on-hand minus committed, or untracked when on-hand is untracked.
 */
data class OptionInventoryQuantities(
    val onHand: InventoryQuantity,
    val committed: Quantity,
) {
    val available: InventoryQuantity
        get() = when (onHand) {
            is InventoryQuantity.Untracked -> InventoryQuantity.Untracked
            is InventoryQuantity.Quantity -> onHand - committed
        }
}

data class LocationInventoryQuantities(
    val inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    val managedBy: InventoryLocationManagedBy?,
    val quantitiesByOption: Map<Token<PRODUCT_OPTION>, OptionInventoryQuantities>,
)

fun List<LocationInventoryQuantities>.quantitiesByInventoryLocationToken(
    productOptionToken: Token<PRODUCT_OPTION>,
): Map<Token<INVENTORY_LOCATION>, ProductOptionInventoryQuantities> {
    return mapNotNull { location ->
        val inventoryLocationToken = location.inventoryLocationToken ?: return@mapNotNull null
        val quantities = location.quantitiesByOption[productOptionToken] ?: return@mapNotNull null
        inventoryLocationToken to resolveProductOptionInventoryQuantities(
            onHand = quantities.onHand,
            committed = quantities.committed,
            available = quantities.available,
        )
    }.toMap()
}

/**
 * Reads option inventory quantities, branching on each option's owning brand.
 *
 * Options with no inventory row are omitted from the result, except at a FAIRE-managed [InventoryLocationManagedBy]
 * location of a brand that reads from locations: there, every option the brand owns has a value, and one with no row
 * reads as zero on hand and zero committed because the warehouse holds none of it.
 *
 * @throws com.faire.api.NotFoundException if a product option does not exist.
 */
interface InventoryQuantityReader {
    fun getQuantitiesInSession(
        session: ReadSession,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>? = null,
    ): Map<Token<PRODUCT_OPTION>, OptionInventoryQuantities>

    fun getQuantitiesForKeysInSession(
        session: ReadSession,
        keys: Set<OptionInventoryKey>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>? = null,
    ): Map<OptionInventoryKey, OptionInventoryQuantities> {
        val quantitiesByOption = getQuantitiesInSession(
            session = session,
            productOptionTokens = keys.mapTo(mutableSetOf()) { it.optionToken },
            inventoryLocationToken = inventoryLocationToken,
        )
        return keys.mapNotNull { key -> quantitiesByOption[key.optionToken]?.let { key to it } }.toMap()
    }

    /**
     * Available quantity for every one of [productOptionTokens], in one read. Options with no inventory row are
     * [InventoryQuantity.Untracked], so callers can use `getValue` for any requested token.
     */
    fun getAvailableQuantitiesInSession(
        session: ReadSession,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, InventoryQuantity> {
        val quantitiesByOption = getQuantitiesInSession(session = session, productOptionTokens = productOptionTokens)
        return productOptionTokens.associateWith { token ->
            quantitiesByOption[token]?.available ?: InventoryQuantity.Untracked
        }
    }
}

interface InventoryQuantitiesByLocationReader {
    fun getQuantitiesByLocationInSession(
        session: ReadSession,
        brandToken: Token<BRAND>,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): List<LocationInventoryQuantities>
}
