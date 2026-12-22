package com.faire.product_based_collections

/**
 * Range covered by a batch of ordering moves: the smallest old/newIndex seen and the largest.
 */
internal data class ProductBasedCollectionOrderingRange(
    val orderingStart: Int,
    val orderingEnd: Int,
)
