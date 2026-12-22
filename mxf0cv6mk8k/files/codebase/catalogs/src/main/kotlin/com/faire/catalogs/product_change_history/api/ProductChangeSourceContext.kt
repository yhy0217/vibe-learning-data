package com.faire.catalogs.product_change_history.api

import com.faire.product.ProductCreationSource

/**
 * Context for tracking the source of product changes during entity modifications.
 *
 * This context allows storing and retrieving [ProductCreationSource] information in a thread-safe
 * manner, enabling downstream code to access change attribution (e.g., which user or API partner
 * made the change) without explicitly passing it through every method call.
 *
 * Example usage:
 * ```
 * context.withChangeSource(productCreationSource) {
 *     // Any entity modifications here will have access to the change source
 *     productService.updateProduct(productId, updates)
 * }
 * ```
 */
interface ProductChangeSourceContext {

    /**
     * Retrieves the current [ProductCreationSource] from the context.
     */
    fun get(): ProductCreationSource?

    /**
     * Sets the [ProductCreationSource] in the context for the current thread.
     */
    fun set(changeSource: ProductCreationSource?)

    /**
     * Clears the [ProductCreationSource] from the context for the current thread.
     *
     * This removes any previously set value. Subsequent calls to [get] will return null
     * until a new value is set.
     */
    fun clear()

    /**
     * Executes a block of code with a temporary [ProductCreationSource] in the context.
     *
     * The change source is set before executing the block and automatically restored to its
     * previous value (or cleared if there was no previous value) after the block completes,
     * even if an exception is thrown.
     *
     * This method is useful for ensuring proper cleanup of context values and supports
     * nested calls, with each level maintaining its own change source.
     */
    fun <T> withChangeSource(changeSource: ProductCreationSource?, block: () -> T): T {
        val previous = get()
        return try {
            set(changeSource)
            block()
        } finally {
            if (previous != null) {
                set(previous)
            } else {
                clear()
            }
        }
    }
}
