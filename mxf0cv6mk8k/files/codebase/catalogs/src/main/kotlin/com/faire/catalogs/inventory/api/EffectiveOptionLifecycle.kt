package com.faire.catalogs.inventory.api

import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.google.common.collect.ImmutableList

object EffectiveOptionLifecycle {
    data class OptionProductPair(
        val optionLifecycleState: LifecycleState,
        val productLifecycleState: LifecycleState,
    )

    fun of(
        productLifecycleState: LifecycleState,
        optionLifecycleState: LifecycleState,
    ): LifecycleState {
        if (optionLifecycleState == PUBLISHED) {
            when (productLifecycleState) {
                UNPUBLISHED -> return UNPUBLISHED
                DRAFT -> return DRAFT
                PUBLISHED,
                SOFT_DELETED,
                -> Unit
            }
        }
        return optionLifecycleState
    }

    private val ALL_OPTION_PRODUCT_PAIRS: ImmutableList<OptionProductPair> = ImmutableList.copyOf(
        LifecycleState.entries.flatMap { optionLifecycleState ->
            LifecycleState.entries.map { productLifecycleState ->
                OptionProductPair(
                    optionLifecycleState = optionLifecycleState,
                    productLifecycleState = productLifecycleState,
                )
            }
        },
    )

    fun allOptionProductPairs(): List<OptionProductPair> = ALL_OPTION_PRODUCT_PAIRS

    fun pairsMatching(targets: Set<LifecycleState>): List<OptionProductPair> {
        return allOptionProductPairs().filter { pair ->
            of(
                productLifecycleState = pair.productLifecycleState,
                optionLifecycleState = pair.optionLifecycleState,
            ) in targets
        }
    }
}
