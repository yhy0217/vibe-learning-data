package com.faire.catalogs.products.backfill

internal object RequiredCustomizationMinOrderQuantityResolver {
    fun resolve(minimums: ProductMinimums): Resolution {
        val target = if (minimums.perStyleMinOrderQuantity > 0) 0L else minimums.productMinOrderQuantity
        if (minimums.requiredCustomizationMinOrderQuantities.all { it == target }) {
            return Resolution.AlreadyConsistent
        }
        if (minimums.unitMultiplier > 1 && target % minimums.unitMultiplier != 0L) {
            return Resolution.NotMultipleOfCaseSize(target)
        }
        return Resolution.Reconcile(target)
    }

    data class ProductMinimums(
        val productMinOrderQuantity: Long,
        val perStyleMinOrderQuantity: Long,
        val unitMultiplier: Long,
        val requiredCustomizationMinOrderQuantities: List<Long>,
    )

    sealed interface Resolution {
        data object AlreadyConsistent : Resolution

        data class NotMultipleOfCaseSize(val targetMinOrderQuantity: Long) : Resolution

        data class Reconcile(val targetMinOrderQuantity: Long) : Resolution
    }
}
