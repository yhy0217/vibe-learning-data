@file:TagProductArea(ProductArea.INVENTORY)

package com.faire.catalogs.products.inventory

import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.products.inventory.InventoryAdjustment
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.InventoryQuantity.Quantity

private val PRODUCT_OPTION_AVAILABLE_INVENTORY by
    eventIdentifier<Token<PRODUCT_OPTION>, AvailableInventoryChangeEvent>()
private val LOCATION_ON_HAND_INVENTORY by eventIdentifier<LocationInventoryKey, LocationOnHandInventoryChangeEvent>()
private val LOCATION_COMMITTED_INVENTORY by
    eventIdentifier<LocationInventoryKey, LocationCommittedInventoryChangeEvent>()

fun ServiceEventFixture.resetAvailableInventory(
    brandToken: Token<BRAND>,
    productToken: Token<PRODUCT>,
    productOptionToken: Token<PRODUCT_OPTION>,
    quantity: InventoryQuantity,
): AvailableInventoryChangeEvent {
    return if (eventExists(PRODUCT_OPTION_AVAILABLE_INVENTORY, productOptionToken)) {
        updateEvent(PRODUCT_OPTION_AVAILABLE_INVENTORY, productOptionToken) { ev ->
            ev.copy(
                availableQuantity = quantity,
                updatedAt = clock.currentDateTime(),
            )
        }
    } else {
        createEvent(PRODUCT_OPTION_AVAILABLE_INVENTORY, productOptionToken) {
            AvailableInventoryChangeEvent(
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                version = 0L,
                availableQuantity = quantity,
                updatedAt = clock.currentDateTime(),
            )
        }
    }
}

fun ServiceEventFixture.adjustProductOptionInventory(
    brandToken: Token<BRAND>,
    productToken: Token<PRODUCT>,
    productOptionToken: Token<PRODUCT_OPTION>,
    adjustment: InventoryAdjustment.Adjustment,
): AvailableInventoryChangeEvent {
    val existingEvent = getEventOrNull(PRODUCT_OPTION_AVAILABLE_INVENTORY, productOptionToken)
    val existingQuantity = existingEvent?.availableQuantity
    return when (existingQuantity) {
        is InventoryQuantity.Quantity ->
            resetAvailableInventory(brandToken, productToken, productOptionToken, existingQuantity + adjustment)
        is InventoryQuantity.Untracked -> existingEvent
        null -> resetAvailableInventory(brandToken, productToken, productOptionToken, Quantity.Zero + adjustment)
    }
}

fun ServiceEventFixture.resetOnHandInventory(
    brandToken: Token<BRAND>,
    productToken: Token<PRODUCT>,
    productOptionToken: Token<PRODUCT_OPTION>,
    onHandQuantity: InventoryQuantity,
) {
    resetBrandLocationOnHandInventory(brandToken, productToken, productOptionToken, onHandQuantity)

    when (onHandQuantity) {
        is InventoryQuantity.Untracked -> {
            resetAvailableInventory(brandToken, productToken, productOptionToken, InventoryQuantity.Untracked)
        }
        is Quantity -> {
            resetAvailableInventory(
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                quantity = onHandQuantity - brandLocationCommittedQuantity(brandToken, productToken, productOptionToken),
            )
        }
    }
}

fun ServiceEventFixture.adjustOnHandInventory(
    brandToken: Token<BRAND>,
    productToken: Token<PRODUCT>,
    productOptionToken: Token<PRODUCT_OPTION>,
    adjustment: InventoryAdjustment.Adjustment,
) {
    val existingOnHandInventory = brandLocationOnHandQuantity(brandToken, productToken, productOptionToken)
    resetOnHandInventory(brandToken, productToken, productOptionToken, existingOnHandInventory + adjustment)
}

fun ServiceEventFixture.getAvailableInventory(
    optionToken: Token<PRODUCT_OPTION>,
): AvailableInventoryChangeEvent? = getEventOrNull(PRODUCT_OPTION_AVAILABLE_INVENTORY, optionToken)

fun ServiceEventFixture.getCommittedInventory(
    optionToken: Token<PRODUCT_OPTION>,
): LocationCommittedInventoryChangeEvent? = getLocationCommittedInventories(optionToken).firstOrNull { committed ->
    getInventoryLocations(committed.brandToken)
        .singleOrNull { it.managedBy == InventoryLocationManagedBy.BRAND }
        ?.token == committed.inventoryLocationToken
}

fun ServiceEventFixture.getLocationCommittedInventories(
    optionToken: Token<PRODUCT_OPTION>,
): List<LocationCommittedInventoryChangeEvent> =
    getEvents(LOCATION_COMMITTED_INVENTORY).filter { it.productOptionToken == optionToken }

fun ServiceEventFixture.commitInventory(
    brandToken: Token<BRAND>,
    productToken: Token<PRODUCT>,
    optionToken: Token<PRODUCT_OPTION>,
    quantity: InventoryQuantity.Quantity,
) {
    resetBrandLocationCommittedInventory(brandToken, productToken, optionToken, quantity)

    val onHandQuantity = brandLocationOnHandQuantity(brandToken, productToken, optionToken)
    if (onHandQuantity is InventoryQuantity.Quantity) {
        resetAvailableInventory(
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = optionToken,
            quantity = onHandQuantity - quantity,
        )
    }
}

fun ServiceEventFixture.commitLocationInventory(
    brandToken: Token<BRAND>,
    productToken: Token<PRODUCT>,
    optionToken: Token<PRODUCT_OPTION>,
    inventoryLocationToken: Token<INVENTORY_LOCATION>,
    quantity: Quantity,
): LocationCommittedInventoryChangeEvent = resetLocationCommittedInventory(
    brandToken,
    LocationInventoryKey(
        productToken = productToken,
        productOptionToken = optionToken,
        inventoryLocationToken = inventoryLocationToken,
    ),
    quantity,
)

fun ServiceEventFixture.adjustCommittedInventory(
    brandToken: Token<BRAND>,
    productToken: Token<PRODUCT>,
    productOptionToken: Token<PRODUCT_OPTION>,
    adjustment: InventoryAdjustment.Adjustment,
) {
    commitInventory(
        brandToken = brandToken,
        productToken = productToken,
        optionToken = productOptionToken,
        quantity = brandLocationCommittedQuantity(brandToken, productToken, productOptionToken) + adjustment,
    )
}

fun ServiceEventFixture.resetFaireLocationOnHandInventory(
    brandToken: Token<BRAND>,
    productToken: Token<PRODUCT>,
    productOptionToken: Token<PRODUCT_OPTION>,
    onHandQuantity: InventoryQuantity,
) {
    val key = locationInventoryKey(brandToken, productToken, productOptionToken, InventoryLocationManagedBy.FAIRE)
    checkNotNull(key) { "Expected a FAIRE inventory location for $brandToken" }
    resetLocationOnHandInventory(
        brandToken = brandToken,
        productToken = productToken,
        productOptionToken = productOptionToken,
        inventoryLocationToken = key.inventoryLocationToken,
        onHandQuantity = onHandQuantity,
    )
}

private fun ServiceEventFixture.brandLocationInventoryKey(
    brandToken: Token<BRAND>,
    productToken: Token<PRODUCT>,
    productOptionToken: Token<PRODUCT_OPTION>,
): LocationInventoryKey? =
    locationInventoryKey(brandToken, productToken, productOptionToken, InventoryLocationManagedBy.BRAND)

private fun ServiceEventFixture.locationInventoryKey(
    brandToken: Token<BRAND>,
    productToken: Token<PRODUCT>,
    productOptionToken: Token<PRODUCT_OPTION>,
    managedBy: InventoryLocationManagedBy,
): LocationInventoryKey? {
    val location = getInventoryLocations(brandToken)
        .singleOrNull { it.managedBy == managedBy }
        ?: return null
    return LocationInventoryKey(
        productToken = productToken,
        productOptionToken = productOptionToken,
        inventoryLocationToken = location.token,
    )
}

fun ServiceEventFixture.resetLocationInventory(
    brandToken: Token<BRAND>,
    productToken: Token<PRODUCT>,
    productOptionToken: Token<PRODUCT_OPTION>,
    inventoryLocationToken: Token<INVENTORY_LOCATION>,
    onHandQuantity: InventoryQuantity,
    committedQuantity: Quantity,
) {
    resetLocationOnHandInventory(
        brandToken = brandToken,
        productToken = productToken,
        productOptionToken = productOptionToken,
        inventoryLocationToken = inventoryLocationToken,
        onHandQuantity = onHandQuantity,
    )
    resetLocationCommittedInventory(
        brandToken,
        LocationInventoryKey(
            productToken = productToken,
            productOptionToken = productOptionToken,
            inventoryLocationToken = inventoryLocationToken,
        ),
        committedQuantity,
    )
}

fun ServiceEventFixture.resetLocationOnHandInventory(
    brandToken: Token<BRAND>,
    productToken: Token<PRODUCT>,
    productOptionToken: Token<PRODUCT_OPTION>,
    inventoryLocationToken: Token<INVENTORY_LOCATION>,
    onHandQuantity: InventoryQuantity,
): LocationOnHandInventoryChangeEvent {
    val key = LocationInventoryKey(
        productToken = productToken,
        productOptionToken = productOptionToken,
        inventoryLocationToken = inventoryLocationToken,
    )
    return if (eventExists(LOCATION_ON_HAND_INVENTORY, key)) {
        updateEvent(LOCATION_ON_HAND_INVENTORY, key) { it.copy(onHandQuantity = onHandQuantity) }
    } else {
        createEvent(LOCATION_ON_HAND_INVENTORY, key) {
            LocationOnHandInventoryChangeEvent(
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                inventoryLocationToken = inventoryLocationToken,
                version = 0L,
                onHandQuantity = onHandQuantity,
            )
        }
    }
}

private fun ServiceEventFixture.brandLocationOnHandQuantity(
    brandToken: Token<BRAND>,
    productToken: Token<PRODUCT>,
    productOptionToken: Token<PRODUCT_OPTION>,
): InventoryQuantity {
    val key = brandLocationInventoryKey(brandToken, productToken, productOptionToken) ?: return Quantity.Zero
    return getEventOrNull(LOCATION_ON_HAND_INVENTORY, key)?.onHandQuantity ?: Quantity.Zero
}

private fun ServiceEventFixture.brandLocationCommittedQuantity(
    brandToken: Token<BRAND>,
    productToken: Token<PRODUCT>,
    productOptionToken: Token<PRODUCT_OPTION>,
): Quantity {
    val key = brandLocationInventoryKey(brandToken, productToken, productOptionToken) ?: return Quantity.Zero
    return getEventOrNull(LOCATION_COMMITTED_INVENTORY, key)?.committedQuantity ?: Quantity.Zero
}

private fun ServiceEventFixture.resetBrandLocationOnHandInventory(
    brandToken: Token<BRAND>,
    productToken: Token<PRODUCT>,
    productOptionToken: Token<PRODUCT_OPTION>,
    onHandQuantity: InventoryQuantity,
) {
    val key = brandLocationInventoryKey(brandToken, productToken, productOptionToken) ?: return
    resetLocationOnHandInventory(
        brandToken = brandToken,
        productToken = productToken,
        productOptionToken = productOptionToken,
        inventoryLocationToken = key.inventoryLocationToken,
        onHandQuantity = onHandQuantity,
    )
}

private fun ServiceEventFixture.resetBrandLocationCommittedInventory(
    brandToken: Token<BRAND>,
    productToken: Token<PRODUCT>,
    productOptionToken: Token<PRODUCT_OPTION>,
    committedQuantity: Quantity,
) {
    val key = brandLocationInventoryKey(brandToken, productToken, productOptionToken) ?: return
    resetLocationCommittedInventory(brandToken, key, committedQuantity)
}

private fun ServiceEventFixture.resetLocationCommittedInventory(
    brandToken: Token<BRAND>,
    key: LocationInventoryKey,
    committedQuantity: Quantity,
): LocationCommittedInventoryChangeEvent {
    return if (eventExists(LOCATION_COMMITTED_INVENTORY, key)) {
        updateEvent(LOCATION_COMMITTED_INVENTORY, key) { it.copy(committedQuantity = committedQuantity) }
    } else {
        createEvent(LOCATION_COMMITTED_INVENTORY, key) {
            LocationCommittedInventoryChangeEvent(
                brandToken = brandToken,
                productToken = key.productToken,
                productOptionToken = key.productOptionToken,
                inventoryLocationToken = key.inventoryLocationToken,
                version = 0L,
                committedQuantity = committedQuantity,
            )
        }
    }
}
