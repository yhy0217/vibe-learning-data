package com.faire.catalogs.products

import com.faire.common.toDateTime
import com.faire.product.ProductLifecycleStateSanitizer
import com.faire.proto.data.Product
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate

fun ProductEvent.sanitizeProductState(): ProductEvent {
    val stateData = ProductLifecycleStateSanitizer.computeStateFromLifecycleState(
        merchandisingType = merchandisingType,
        lifecycleState = lifecycleState,
        saleState = state,
        backorderedUntilDate = backorderedUntilDate?.millis,
    )
    val calculatedSaleState = stateData.saleState ?: calculateSaleState(lifecycleState, state)

    return copy(
        state = calculatedSaleState,
        lifecycleState = stateData.lifecycleState ?: lifecycleState,
    )
}

fun ProductOptionEvent.sanitizeOptionStates(): ProductOptionEvent {
    val stateData = ProductLifecycleStateSanitizer.computeStateFromLifecycleState(
        merchandisingType = null,
        lifecycleState = lifecycleState,
        saleState = state,
        backorderedUntilDate = extraDataForCatalogSync?.backorderedUntilDate?.millis,
    )

    // the lifecycle state sanitizer is intended to be applied on the incoming payload BEFORE updates, so it doesn't
    // actually simulate the logic in ProductManager to manage states.
    // The actual logic is spread between service and DB layer and it's a mess. Hopefully this is a close enough
    // approximation. If you need more accurate state, maybe the test should move to catalogs.
    val calculatedSaleState = stateData.saleState ?: calculateSaleState(lifecycleState, state)

    return copy(
        state = calculatedSaleState,
        lifecycleState = stateData.lifecycleState ?: lifecycleState,
        extraDataForCatalogSync = stateData.backorderedUntilDate?.toDateTime()?.let {
            extraDataForCatalogSync?.copy(backorderedUntilDate = it)
        }
            ?: extraDataForCatalogSync,
    )
}

fun BrandProductUpdate.calculatedSaleState(): Product.State {
    return calculateSaleState(
        lifecycleState = lifecycleState,
        currentState = state ?: Product.State.FOR_SALE,
    )
}

fun BrandProductOptionUpdate.calculatedSaleState(): Product.State {
    return calculateSaleState(
        lifecycleState = lifecycleState,
        currentState = state ?: Product.State.FOR_SALE,
    )
}

private fun calculateSaleState(
    lifecycleState: Product.LifecycleState?,
    currentState: Product.State,
): Product.State {
    return when (lifecycleState) {
        Product.LifecycleState.PUBLISHED -> Product.State.FOR_SALE
        Product.LifecycleState.UNPUBLISHED -> Product.State.NOT_FOR_SALE
        Product.LifecycleState.DRAFT -> Product.State.NOT_FOR_SALE
        Product.LifecycleState.SOFT_DELETED -> Product.State.DELETED
        null -> currentState
    }
}
