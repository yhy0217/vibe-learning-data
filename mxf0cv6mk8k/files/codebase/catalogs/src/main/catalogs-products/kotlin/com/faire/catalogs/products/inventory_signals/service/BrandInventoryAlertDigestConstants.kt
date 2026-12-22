package com.faire.catalogs.products.inventory_signals.service

import com.faire.catalogs.persistence.entities.ProductInventoryStatusTransitionReason.EXPERIMENT_CONTROL
import com.faire.catalogs.persistence.entities.ProductInventoryStatusTransitionReason.SENT

internal object BrandInventoryAlertDigestConstants {
    const val WINDOW_MINUTES = 15L
    const val DEDUPE_DAYS = 7
    const val MAX_PENDING_AGE_HOURS = 6
    const val MAX_PENDING_ROWS = 500
    val NOTIFIED_REASONS = listOf(SENT, EXPERIMENT_CONTROL)
}
