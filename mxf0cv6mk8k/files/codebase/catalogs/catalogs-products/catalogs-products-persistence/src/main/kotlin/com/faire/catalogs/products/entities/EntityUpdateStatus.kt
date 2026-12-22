package com.faire.catalogs.products.entities

/**
 * Provides a base set of common features for implementing update statuses e.g. [ProductUpdateStatus],
 * [ProductOptionUpdateStatus]
 */
interface EntityUpdateStatus<T> where T : EntityUpdateStatus<T> {
    val hasUpdates: Boolean

    operator fun plus(right: T): T

    companion object {
        fun <T : EntityUpdateStatus<T>> merge(first: T, vararg remaining: T): T {
            return merge(setOf(first, *remaining))
        }

        fun <T : EntityUpdateStatus<T>> merge(statuses: Collection<T>): T {
            check(statuses.isNotEmpty()) { "Cannot merge an empty collection of statuses" }

            return statuses.reduce { left, right -> left + right }
        }
    }
}
