package com.faire.catalogs.inventory.service

import com.faire.proto.data.GetOptionInventoriesRequest.State
import com.faire.proto.data.GetOptionInventoriesRequest.State.AVAILABILITY_IN_STOCK
import com.faire.proto.data.GetOptionInventoriesRequest.State.AVAILABILITY_UNPUBLISHED
import com.faire.proto.data.GetOptionInventoriesRequest.State.ORDERABILITY_PREORDER
import com.faire.proto.data.RequestFilters.BooleanFilter

internal object DormantProductsFilterResolver {
    fun resolveFilter(
        isDormantEligibilityAvailableForBrand: Boolean,
        requestedFilter: BooleanFilter,
    ): BooleanFilter {
        if (!isDormantEligibilityAvailableForBrand || requestedFilter == BooleanFilter.BOOLEAN_FILTER_UNKNOWN) {
            return BooleanFilter.ALL
        }
        return requestedFilter
    }

    fun resolveRowFilter(
        filter: BooleanFilter,
        state: State?,
        isPreorderItsOwnBucket: Boolean,
        isUnpublishedItsOwnBucket: Boolean,
    ): BooleanFilter {
        return when (filter) {
            BooleanFilter.ALL, BooleanFilter.BOOLEAN_FILTER_UNKNOWN -> BooleanFilter.ALL
            BooleanFilter.ONLY_TRUE -> BooleanFilter.ONLY_TRUE
            BooleanFilter.ONLY_FALSE -> if (
                exclusionCannotRemoveARow(state, isPreorderItsOwnBucket, isUnpublishedItsOwnBucket)
            ) {
                BooleanFilter.ALL
            } else {
                BooleanFilter.ONLY_FALSE
            }
        }
    }

    private fun exclusionCannotRemoveARow(
        state: State?,
        isPreorderItsOwnBucket: Boolean,
        isUnpublishedItsOwnBucket: Boolean,
    ): Boolean {
        return when (state) {
            AVAILABILITY_IN_STOCK -> true
            ORDERABILITY_PREORDER -> isPreorderItsOwnBucket
            AVAILABILITY_UNPUBLISHED -> isUnpublishedItsOwnBucket
            else -> false
        }
    }
}
