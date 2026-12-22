package com.faire.catalogs.inventory.service

import com.faire.catalogs.inventory.api.EffectiveOptionLifecycle
import com.faire.proto.data.Product.LifecycleState

/**
 * Derives option lifecycle shown to brands so that an option never appears more "live" than its
 * parent product (e.g. option PUBLISHED while the product is UNPUBLISHED or DRAFT).
 */
internal object InventoryProductOptionForInventoryWire {
    fun effectiveOptionLifecycleState(
        productLifecycleState: LifecycleState,
        optionLifecycleState: LifecycleState,
    ): LifecycleState {
        return EffectiveOptionLifecycle.of(
            productLifecycleState = productLifecycleState,
            optionLifecycleState = optionLifecycleState,
        )
    }
}
