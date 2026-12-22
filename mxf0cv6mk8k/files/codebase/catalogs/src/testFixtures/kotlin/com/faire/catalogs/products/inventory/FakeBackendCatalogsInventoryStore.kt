package com.faire.catalogs.products.inventory

import com.faire.product.ProductCreationSource
import com.faire.stateful_fake.StatefulFake
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Shared in-memory state for [FakeBackendCatalogsInventoryRPCServiceClient].
 *
 * Tests that need to assert request counts, change source, or seeded available quantities should
 * inject this store (or access it through the fake client API) rather than re-implementing local
 * inventory RPC fake state.
 */
@Singleton
class FakeBackendCatalogsInventoryStore @Inject internal constructor() : StatefulFake<FakeBackendCatalogsInventoryStore.State> {
    private val availableInventoryByProductOption = mutableMapOf<String, Long?>()
    private val onHandInventoryByProductOption = mutableMapOf<String, Long?>()
    private val committedInventoryByProductOption = mutableMapOf<String, Long>()
    private var updateRequestCount = 0
    private var lastInventoryUpdateChangeSource: ProductCreationSource? = null
    private var inventoryUpdateException: RuntimeException? = null

    /** Applies one reset-available-inventory request to the store. */
    fun applyInventoryUpdates(
        updates: List<InventoryUpdate>,
        changeSource: ProductCreationSource?,
    ) {
        lastInventoryUpdateChangeSource = changeSource
        updateRequestCount += 1

        for (update in updates) {
            availableInventoryByProductOption[update.productOptionToken] = update.availableQuantity
        }
    }

    /**
     * Applies one reset-on-hand-inventory request to the store.
     *
     * `null` records an untracked quantity, matching how [applyInventoryUpdates] treats available inventory.
     */
    fun applyOnHandInventoryUpdates(
        updates: List<OnHandInventoryUpdate>,
        changeSource: ProductCreationSource?,
    ) {
        lastInventoryUpdateChangeSource = changeSource
        updateRequestCount += 1

        for (update in updates) {
            onHandInventoryByProductOption[update.productOptionToken] = update.onHandQuantity
        }
    }

    /** Overrides a single product option's on-hand quantity in test state. */
    fun setOnHandQuantity(
        productOptionToken: String,
        onHandQuantity: Long?,
    ) {
        onHandInventoryByProductOption[productOptionToken] = onHandQuantity
    }

    /** Returns whether an on-hand quantity has been recorded for the option token. */
    fun hasOnHandQuantity(productOptionToken: String?): Boolean {
        return productOptionToken != null && onHandInventoryByProductOption.containsKey(productOptionToken)
    }

    /** Returns the stored on-hand quantity for the option token. */
    fun getOnHandQuantity(productOptionToken: String?): Long? {
        return productOptionToken?.let { onHandInventoryByProductOption[it] }
    }

    /** Clears all recorded on-hand inventory values from this store. */
    fun clearOnHandQuantities() {
        onHandInventoryByProductOption.clear()
    }

    /**
     * Records the committed units the store reports for an option token.
     *
     * There is no `null` case as there is for available and on-hand: committed units are always a quantity,
     * and an option catalogs tracks no committed units for is simply absent from the store.
     */
    fun setCommittedQuantity(
        productOptionToken: String,
        committedQuantity: Long,
    ) {
        committedInventoryByProductOption[productOptionToken] = committedQuantity
    }

    /** Returns the recorded committed units for the requested option tokens, omitting untracked options. */
    fun getCommittedQuantities(productOptionTokens: Collection<String>): Map<String, Long> {
        return productOptionTokens.mapNotNull { productOptionToken ->
            committedInventoryByProductOption[productOptionToken]?.let { productOptionToken to it }
        }
            .toMap()
    }

    /** Clears all recorded committed inventory values from this store. */
    fun clearCommittedQuantities() {
        committedInventoryByProductOption.clear()
    }

    /** Overrides a single product option's available quantity in test state. */
    fun setAvailableQuantity(
        productOptionToken: String,
        availableQuantity: Long?,
    ) {
        availableInventoryByProductOption[productOptionToken] = availableQuantity
    }

    /** Clears all recorded available inventory values from this store. */
    fun clearAvailableQuantities() {
        availableInventoryByProductOption.clear()
    }

    /** Returns whether an available quantity has been recorded for the option token. */
    fun hasAvailableQuantity(productOptionToken: String?): Boolean {
        return productOptionToken != null && availableInventoryByProductOption.containsKey(productOptionToken)
    }

    /** Returns the stored available quantity for the option token. */
    fun getAvailableQuantity(productOptionToken: String?): Long? {
        return productOptionToken?.let { availableInventoryByProductOption[it] }
    }

    /** Returns a snapshot of all stored available quantities. */
    fun getAllAvailableQuantities(): Map<String, Long?> {
        return availableInventoryByProductOption.toMap()
    }

    /** Resets only the count of reset-available-inventory requests. */
    fun resetUpdateRequestCount() {
        updateRequestCount = 0
    }

    /** Returns the number of reset-available-inventory requests applied so far. */
    fun getUpdateRequestCount(): Int {
        return updateRequestCount
    }

    /** Returns the change source recorded on the latest request. */
    fun getLastInventoryUpdateChangeSource(): ProductCreationSource? {
        return lastInventoryUpdateChangeSource
    }

    /** Configures an exception to throw before processing each inventory update request. */
    fun setInventoryUpdateException(exception: RuntimeException?) {
        inventoryUpdateException = exception
    }

    /** Returns the configured request exception, if any. */
    fun getInventoryUpdateException(): RuntimeException? {
        return inventoryUpdateException
    }

    override fun captureState(): State {
        return State(
            availableInventoryByProductOption = availableInventoryByProductOption.toMap(),
            onHandInventoryByProductOption = onHandInventoryByProductOption.toMap(),
            committedInventoryByProductOption = committedInventoryByProductOption.toMap(),
            updateRequestCount = updateRequestCount,
            lastInventoryUpdateChangeSource = lastInventoryUpdateChangeSource,
        )
    }

    override fun restoreState(state: State) {
        availableInventoryByProductOption.clear()
        availableInventoryByProductOption.putAll(state.availableInventoryByProductOption)
        onHandInventoryByProductOption.clear()
        onHandInventoryByProductOption.putAll(state.onHandInventoryByProductOption)
        committedInventoryByProductOption.clear()
        committedInventoryByProductOption.putAll(state.committedInventoryByProductOption)
        updateRequestCount = state.updateRequestCount
        lastInventoryUpdateChangeSource = state.lastInventoryUpdateChangeSource
        // As of Java 17, Throwable subclasses are not reliably deserializable via Gson in
        // StatefulFake deep-copy replay, so injected exceptions are intentionally not part of
        // snapshot state.
        inventoryUpdateException = null
    }

    data class InventoryUpdate(
        val productOptionToken: String,
        val availableQuantity: Long?,
    )

    data class OnHandInventoryUpdate(
        val productOptionToken: String,
        val onHandQuantity: Long?,
    )

    data class State(
        val availableInventoryByProductOption: Map<String, Long?>,
        val onHandInventoryByProductOption: Map<String, Long?>,
        val committedInventoryByProductOption: Map<String, Long>,
        val updateRequestCount: Int,
        val lastInventoryUpdateChangeSource: ProductCreationSource?,
    )

    companion object {
        /** Builds a standalone store instance for cross-module tests. */
        fun createForTests(): FakeBackendCatalogsInventoryStore {
            return FakeBackendCatalogsInventoryStore()
        }
    }
}
