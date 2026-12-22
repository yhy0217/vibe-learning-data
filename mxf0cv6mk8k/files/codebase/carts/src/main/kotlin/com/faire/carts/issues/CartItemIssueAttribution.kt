package com.faire.carts.issues

internal enum class CartItemIssueTriggerSource {
    PRICE,
    INVENTORY,
    OTHER,
    MIXED,
}

internal enum class CartItemIssueLookupScope {
    DIRECT_OPTION,
    WIDENED_OPEN_SIZING_PRODUCT,
    WIDENED_PREPACK_PRODUCT,
    OTHER_DIRECT_ENTITY,
    UNKNOWN,
}

internal data class CartItemIssueOrigin(
    val source: CartItemIssueTriggerSource,
    val scope: CartItemIssueLookupScope,
)

internal data class CartItemIssueAttribution(
    val origin: CartItemIssueOrigin,
    val weight: Double,
) {
    companion object {
        fun combine(attributions: Iterable<CartItemIssueAttribution>): List<CartItemIssueAttribution> {
            val weightsByOrigin = mutableMapOf<CartItemIssueOrigin, Double>()
            for ((origin, weight) in attributions) {
                weightsByOrigin[origin] = (weightsByOrigin[origin] ?: 0.0) + weight
            }
            return weightsByOrigin.map { (origin, weight) -> CartItemIssueAttribution(origin, weight) }
        }
    }
}
