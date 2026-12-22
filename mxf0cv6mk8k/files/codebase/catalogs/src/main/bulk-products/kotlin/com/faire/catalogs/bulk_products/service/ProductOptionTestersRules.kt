package com.faire.catalogs.bulk_products.service

import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.ProductOption
import com.faire.xlsx.columns.EditablePriceColumn.Companion.BLANK

internal object ProductOptionTestersRules {
    fun hasTesters(
        testerPrice: FaireMoney?,
        canadianTesterPrice: FaireMoney?,
        ukTesterPrice: FaireMoney?,
        euTesterPrice: FaireMoney?,
        australianTesterPrice: FaireMoney?,
        mexicanTesterPrice: FaireMoney?,
        existingHasTesters: Boolean?,
    ): Boolean {
        return (testerPrice != null && testerPrice != BLANK) ||
            (canadianTesterPrice != null && canadianTesterPrice != BLANK) ||
            (ukTesterPrice != null && ukTesterPrice != BLANK) ||
            (euTesterPrice != null && euTesterPrice != BLANK) ||
            (australianTesterPrice != null && australianTesterPrice != BLANK) ||
            (mexicanTesterPrice != null && mexicanTesterPrice != BLANK) ||
            (
                testerPrice == null &&
                    canadianTesterPrice == null &&
                    ukTesterPrice == null &&
                    euTesterPrice == null &&
                    australianTesterPrice == null &&
                    mexicanTesterPrice == null &&
                    existingHasTesters == true
                )
    }

    fun mixedTesterStateErrorKey(
        existingOptions: List<ProductOption>,
        newOptions: List<ProductOption>,
    ): String? {
        val newOptionsHasTesters = newOptions.asSequence()
            .filter { it.lifecycleState != SOFT_DELETED }
            .associate { it.key() to it.hasTesters }
        val existingOptionsHasTesters = existingOptions.asSequence()
            .filter { it.lifecycleState != SOFT_DELETED }
            .associate { it.key() to it.hasTesters }
            .toMutableMap()
        existingOptionsHasTesters.putAll(newOptionsHasTesters)
        return if (existingOptionsHasTesters.values.toSet().size > 1) {
            "xlsx_bulk_uploader.error.must_include_all_options_for_testers"
        } else {
            null
        }
    }
}
