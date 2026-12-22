package com.faire.catalogs.product_change_history.service

import com.faire.proto.data.ProductFieldChange.ChangeOperation

internal object ProductChangeOperationResolver {
    fun resolveChangeOperation(oldValue: Any?, newValue: Any?): ChangeOperation = when {
        oldValue == null -> ChangeOperation.ADDED
        newValue == null -> ChangeOperation.REMOVED
        else -> ChangeOperation.MODIFIED
    }
}
