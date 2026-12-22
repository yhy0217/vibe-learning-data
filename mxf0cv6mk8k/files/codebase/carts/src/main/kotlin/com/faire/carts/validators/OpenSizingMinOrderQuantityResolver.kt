package com.faire.carts.validators

import com.faire.carts.v2.CartProductCustomization

internal object OpenSizingMinOrderQuantityResolver {
    fun resolve(
        perStyleMinOrderQuantity: Long,
        appliedCustomizations: Collection<CartProductCustomization>,
    ): Long {
        return customizationMinOrderQuantity(appliedCustomizations) ?: perStyleMinOrderQuantity
    }

    private fun customizationMinOrderQuantity(appliedCustomizations: Collection<CartProductCustomization>): Long? {
        return appliedCustomizations
            .filterNot { it.required }
            .maxOfOrNull { it.minOrderQuantity }
    }
}
