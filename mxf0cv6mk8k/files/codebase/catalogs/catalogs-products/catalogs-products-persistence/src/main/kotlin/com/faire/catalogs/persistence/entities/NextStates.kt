package com.faire.catalogs.persistence.entities

import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.State
import org.joda.time.DateTime

/**
 * Represents the computed next states for a product or product option when the lifecycle state changes.
 */
data class NextStates(
    val lifecycleState: LifecycleState,
    val saleState: State?,
    val backorderedUntilDateUpdate: BackorderedUntilDateUpdate,
) {
    sealed interface BackorderedUntilDateUpdate {
        object Clear : BackorderedUntilDateUpdate
        object NoAction : BackorderedUntilDateUpdate
        data class SetValue(val backorderedUntilDate: DateTime) : BackorderedUntilDateUpdate
    }

    companion object {
        fun computeNextStates(lifecycleState: LifecycleState): NextStates {
            val (state, backorderedUntilDateUpdate) = when (lifecycleState) {
                LifecycleState.SOFT_DELETED -> State.DELETED to BackorderedUntilDateUpdate.NoAction
                LifecycleState.UNPUBLISHED -> State.NOT_FOR_SALE to BackorderedUntilDateUpdate.Clear
                // treat draft as NOT_FOR_SALE
                LifecycleState.DRAFT -> State.NOT_FOR_SALE to BackorderedUntilDateUpdate.Clear
                LifecycleState.PUBLISHED -> null to BackorderedUntilDateUpdate.NoAction
            }
            return NextStates(lifecycleState, state, backorderedUntilDateUpdate)
        }
    }
}
