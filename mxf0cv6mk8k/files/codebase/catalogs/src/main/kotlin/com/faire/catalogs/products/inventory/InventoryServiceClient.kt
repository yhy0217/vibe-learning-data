package com.faire.catalogs.products.inventory

import com.faire.api.requireRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.InventoryAdjustment
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.InventoryLocation

/**
 * Service for adjusting inventory counts atomically.
 *
 * This exists to provide a long-lived layer of separation between catalogs products code and catalogs inventory code to allow
 * a future extraction of inventory to a separate service.
 *
 * Non-catalogs services may use [CatalogsInventoryRPCServiceClient] directly
 */
interface InventoryServiceClient {
    fun adjustInventoryUnits(
        idempotenceToken: String,
        productToken: Token<PRODUCT>,
        adjustments: List<OptionAdjustment>,
        changeSource: ProductCreationSource? = null,
        inventoryLocationToken: Token<INVENTORY_LOCATION>? = null,
    )

    fun resetInventoryUnits(
        idempotenceToken: String,
        productToken: Token<PRODUCT>,
        quantities: List<OptionQuantity>,
        changeSource: ProductCreationSource? = null,
        inventoryLocationToken: Token<INVENTORY_LOCATION>? = null,
    )

    /**
     * Asynchronously reset the inventory for a product. We use a job rather than using events for two main reasons:
     *
     * 1. We have alerting setup for `CRITICAL` jobs such that we will be alerted immediately
     * 2. Events are published _immediately_ upon request, they do not participate in "ticketing" or waiting until a txn
     *    completes.
     *
     * Using `Event`s works well for cases where criticality is lower or we "don't care." This is because all events are
     * currently "don't care" and have no mechanism for specifying.
     */
    fun resetInventoryUnitsAsync(
        idempotenceToken: String,
        productToken: Token<PRODUCT>,
        quantities: List<OptionQuantity>,
        changeSource: ProductCreationSource? = null,
        inventoryLocationToken: Token<INVENTORY_LOCATION>? = null,
    )

    /**
     * Returns the committed units catalogs holds for each of [productOptionTokens].
     *
     * Options catalogs holds no inventory row for are absent from the returned map rather than reported as
     * zero, so a caller reconciling committed units can tell "nothing to reconcile against" from "zero".
     *
     * This exists for callers that compute an inventory adjustment against the current committed value.
     * Replicated copies of committed inventory trail catalogs by the replication lag, so a delta computed
     * against one can be stale by that much; reading through here narrows the window to the caller's own
     * time-to-write. Callers that only need to display inventory should keep using their replica.
     *
     * Callers must batch within [InternalGetCommittedInventoryLevelsRequestValidator.MAX_PRODUCT_OPTIONS].
     * An empty request is answered with an empty map rather than rejected.
     */
    fun getCommittedUnits(
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, InventoryQuantity.Quantity>

    fun getLocationCommittedUnits(
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<INVENTORY_LOCATION>, Map<Token<PRODUCT_OPTION>, InventoryQuantity.Quantity>>

    fun getInventoryLocations(
        brandToken: Token<BRAND>,
        managedBy: InventoryLocation.ManagedBy? = null,
    ): List<InventoryLocation>

    /**
     * Adjusts the committed inventory units for the given product option.
     */
    fun adjustCommittedUnits(
        idempotenceToken: String,
        productToken: Token<PRODUCT>,
        adjustments: Map<Token<PRODUCT_OPTION>, InventoryAdjustment.Adjustment>,
    ) {
        adjustInventoryUnits(
            idempotenceToken = idempotenceToken,
            productToken = productToken,
            adjustments = adjustments.map { (productOptionToken, adjustment) ->
                OptionAdjustment(
                    productOptionToken = productOptionToken,
                    onHandAdjustment = null,
                    committedAdjustment = adjustment,
                )
            },
        )
    }

    /**
     * Adjusts the on-hand inventory units for the given product option.
     */
    fun adjustOnHandUnits(
        idempotenceToken: String,
        productToken: Token<PRODUCT>,
        adjustments: Map<Token<PRODUCT_OPTION>, InventoryAdjustment.Adjustment>,
    ) {
        adjustInventoryUnits(
            idempotenceToken = idempotenceToken,
            productToken = productToken,
            adjustments = adjustments.map { (productOptionToken, adjustment) ->
                OptionAdjustment(
                    productOptionToken = productOptionToken,
                    onHandAdjustment = adjustment,
                    committedAdjustment = null,
                )
            },
        )
    }

    /**
     * Adjusts the on hand and committed inventory units by the same amount for each option grouped by product token.
     */
    fun adjustOnHandAndCommittedUnitsEqually(
        idempotenceToken: String,
        productToken: Token<PRODUCT>,
        adjustments: Map<Token<PRODUCT_OPTION>, InventoryAdjustment.Adjustment>,
        changeSource: ProductCreationSource? = null,
    ) {
        adjustInventoryUnits(
            idempotenceToken = idempotenceToken,
            productToken = productToken,
            adjustments = adjustments.map { (productOptionToken, adjustment) ->
                OptionAdjustment(
                    productOptionToken = productOptionToken,
                    onHandAdjustment = adjustment,
                    committedAdjustment = adjustment,
                )
            },
            changeSource = changeSource,
        )
    }

    /**
     * Defines an adjustment for [productOptionToken]'s inventory. This class requires at least one of [onHandAdjustment]
     * or [committedAdjustment] to be specified.
     *
     * @param onHandAdjustment Optional adjustment for a product option's on-hand inventory.
     * @param committedAdjustment Optional adjustment for a product option's committed inventory.
     * @param inventoryLocationToken Optional location for this adjustment. If any adjustment sets one, all must,
     * and the request-level location must be blank.
     */
    data class OptionAdjustment(
        val productOptionToken: Token<PRODUCT_OPTION>,
        val onHandAdjustment: InventoryAdjustment.Adjustment?,
        val committedAdjustment: InventoryAdjustment.Adjustment?,
        val inventoryLocationToken: Token<INVENTORY_LOCATION>? = null,
    ) {
        init {
            requireRequest(onHandAdjustment != null || committedAdjustment != null) {
                "Must specify at least onHand or committed for $productOptionToken"
            }
        }
    }

    /**
     * Defines an quantity for [productOptionToken]'s inventory. This class requires at least one of [onHandQuantity]
     * or [committedQuantity] to be specified. `null` values are ignored.
     *
     * @param onHandQuantity Optional quantity for a product option's on-hand inventory, `null` values are ignored.
     * @param committedQuantity Optional quantity for a product option's committed inventory, `null` values are ignored.
     */
    data class OptionQuantity(
        val productOptionToken: Token<PRODUCT_OPTION>,
        val onHandQuantity: InventoryQuantity?,
        val committedQuantity: InventoryQuantity.Quantity?,
    ) {
        init {
            requireRequest(onHandQuantity != null || committedQuantity != null) {
                "Must specify at least onHand or committed for $productOptionToken"
            }

            if (committedQuantity != null) {
                requireRequest(committedQuantity.quantity >= 0) { "Committed quantity must be >= 0" }
            }
        }
    }
}
