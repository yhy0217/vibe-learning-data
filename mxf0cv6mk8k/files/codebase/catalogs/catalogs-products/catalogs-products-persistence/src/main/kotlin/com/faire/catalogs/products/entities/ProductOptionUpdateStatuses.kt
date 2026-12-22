@file:TagProductArea(ProductArea.PRODUCTS_PLATFORM)

package com.faire.catalogs.products.entities

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea

/**
 * Defines a set of [ProductOptionUpdateStatus] by [Token]. This is typically used when combined with
 * [ProductUpdateStatus].
 *
 * This is a simple wrapper around a [Map] that provides some convenience functions for merging.
 */
data class ProductOptionUpdateStatuses internal constructor(
    val updatedTokenSet: Set<Token<PRODUCT_OPTION>>,
) {

    operator fun plus(right: ProductOptionUpdateStatuses): ProductOptionUpdateStatuses {
        val newUpdatedTokenSet = updatedTokenSet union right.updatedTokenSet
        return from(newUpdatedTokenSet)
    }

    operator fun plus(updatedProductOptionToken: Token<PRODUCT_OPTION>): ProductOptionUpdateStatuses {
        val newUpdatedTokenSet = updatedTokenSet + updatedProductOptionToken
        return from(newUpdatedTokenSet)
    }

    fun isUpdated(token: Token<PRODUCT_OPTION>): Boolean = token in updatedTokenSet

    fun isEmpty(): Boolean = this == EMPTY

    companion object {
        // Small memory optimization to avoid recreating a reference
        val EMPTY = ProductOptionUpdateStatuses(setOf())

        fun from(optionUpdates: Map<Token<PRODUCT_OPTION>, ProductOptionUpdateStatus>): ProductOptionUpdateStatuses {
            return from(optionUpdates.filterOnlyUpdateKeys())
        }

        fun from(
            vararg optionUpdates: Pair<Token<PRODUCT_OPTION>, ProductOptionUpdateStatus>,
        ): ProductOptionUpdateStatuses = from(optionUpdates.toMap())

        fun from(updatedTokens: Set<Token<PRODUCT_OPTION>>): ProductOptionUpdateStatuses {
            return if (updatedTokens.isEmpty()) {
                EMPTY
            } else {
                ProductOptionUpdateStatuses(updatedTokens)
            }
        }

        inline fun <T : Any> Sequence<T>.associateToStatuses(
            transform: (value: T) -> Pair<Token<PRODUCT_OPTION>, ProductOptionUpdateStatus>,
        ): ProductOptionUpdateStatuses = asIterable().associateToStatuses(transform)

        inline fun <T : Any> Iterable<T>.associateToStatuses(
            transform: (value: T) -> Pair<Token<PRODUCT_OPTION>, ProductOptionUpdateStatus>,
        ): ProductOptionUpdateStatuses {
            return from(associate(transform))
        }

        fun buildUpdates(
            builderBlock: MutableMap<Token<PRODUCT_OPTION>, ProductOptionUpdateStatus>.() -> Unit,
        ): ProductOptionUpdateStatuses = from(buildMap { builderBlock() })

        fun merge(
            first: ProductOptionUpdateStatuses,
            vararg optionUpdateStatuses: ProductOptionUpdateStatuses,
        ): ProductOptionUpdateStatuses = merge(listOf(first, *optionUpdateStatuses))

        fun merge(statuses: Collection<ProductOptionUpdateStatuses>): ProductOptionUpdateStatuses {
            check(statuses.isNotEmpty()) { "Cannot merge an empty collection of statuses" }

            return from(statuses.asSequence().flatMap { it.updatedTokenSet }.toSet())
        }
    }
}

private fun <K : Any, V : EntityUpdateStatus<V>> Map<K, V>.filterOnlyUpdateKeys(): Set<K> {
    return entries.filter { (_, value) -> value.hasUpdates }.mapToSet { (key, _) -> key }
}
