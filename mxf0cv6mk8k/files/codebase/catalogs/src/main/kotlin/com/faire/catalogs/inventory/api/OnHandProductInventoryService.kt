package com.faire.catalogs.inventory.api

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.WriteSession
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.InventoryQuantity

/**
 * Defines a service interface for use within the inventory service.
 */
interface OnHandProductInventoryService {
    /**
     * Sets the amount of on-hand units for each option.  This is normally done by the brand who owns the products.
     * This should only ever be used in the legacy product create/update flow that's still setting availableUnits.
     */
    fun resetOnHandUnitsInSession(
        session: WriteSession,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>,
        onHandQuantity: InventoryQuantity,
        changeSource: ProductCreationSource?,
        inventoryLocationToken: Token<INVENTORY_LOCATION>? = null,
    )

    /**
     * TEMPORARY, for the Fulfilled by Faire multi-location rollout only. Its one caller is
     * InternalMoveProductOptionsToMultiLocationInventoryAction; delete both together once every Fulfilled by Faire
     * brand has moved.
     *
     * Sets on-hand at [brandToken]'s FAIRE-managed location and at its BRAND-managed location, inside [session], so
     * the caller can switch the options' fulfillment strategy in the same transaction.
     */
    fun resetMultiLocationOnHandUnitsInSession(
        session: WriteSession,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        faireLocationOnHand: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
        brandLocationOnHand: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
        changeSource: ProductCreationSource?,
    )

    /**
     * Temporary function needed for the transition from a single inventory unit to on hand,
     * committed & available units.
     * Sets available units equal to the specified [availableQuantity] by updating the on hand quantity to be:
     * [availableQuantity] + [currentCommittedQuantity].
     */
    fun resetAvailableUnits(
        session: WriteSession,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>,
        availableQuantity: InventoryQuantity,
        changeSource: ProductCreationSource?,
    )
}
