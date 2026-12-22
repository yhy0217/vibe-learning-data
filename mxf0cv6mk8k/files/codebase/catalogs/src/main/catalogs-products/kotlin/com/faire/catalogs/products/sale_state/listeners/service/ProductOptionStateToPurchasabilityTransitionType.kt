package com.faire.catalogs.products.sale_state.listeners.service

import com.faire.proto.data.Product.State

internal enum class ProductOptionStateToPurchasabilityTransitionType {
    BECAME_UNPURCHASABLE,
    BECAME_PURCHASABLE,
    UNMONITORED_TRANSITION,
    ;

    companion object {
        fun of(fromState: State, toState: State): ProductOptionStateToPurchasabilityTransitionType {
            return when (fromState to toState) {
                State.FOR_SALE to State.SALES_PAUSED,
                State.FOR_SALE to State.NOT_FOR_SALE,
                -> BECAME_UNPURCHASABLE
                State.SALES_PAUSED to State.FOR_SALE,
                State.NOT_FOR_SALE to State.FOR_SALE,
                -> BECAME_PURCHASABLE
                else -> UNMONITORED_TRANSITION
            }
        }
    }
}
