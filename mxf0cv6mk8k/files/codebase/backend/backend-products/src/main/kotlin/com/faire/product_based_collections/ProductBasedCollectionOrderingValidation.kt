package com.faire.product_based_collections

import com.faire.api.requireRequest
import com.faire.api.requireRequestNotNull
import com.faire.proto.data.ProductBasedCollectionOrderingRequest.ProductBasedCollectionOrdering
import kotlin.math.max
import kotlin.math.min

internal fun Map<String, ProductBasedCollectionOrdering>.validateAndGetRange(
    validateToken: (token: String) -> Unit,
): ProductBasedCollectionOrderingRange {
    val seenDestination = mutableSetOf<Int>()

    var orderingStart = Int.MAX_VALUE
    var orderingEnd = Int.MIN_VALUE

    for ((token, ordering) in this) {
        validateToken(token)

        val oldIndex = requireRequestNotNull(ordering.oldIndex) {
            "both oldIndex and newIndex must be provided for each ordering"
        }
        val newIndex = requireRequestNotNull(ordering.newIndex) {
            "both oldIndex and newIndex must be provided for each ordering"
        }

        requireRequest(oldIndex != newIndex) {
            "oldIndex and newIndex must be different"
        }

        requireRequest(seenDestination.add(newIndex)) {
            "newIndex must be unique"
        }

        orderingStart = min(orderingStart, min(oldIndex, newIndex))
        orderingEnd = max(orderingEnd, max(oldIndex, newIndex))
    }

    requireRequest(orderingStart < orderingEnd) {
        "orderingStart must be less than orderingEnd"
    }

    return ProductBasedCollectionOrderingRange(
        orderingStart = orderingStart,
        orderingEnd = orderingEnd,
    )
}
