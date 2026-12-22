package com.faire.catalogs.persistence.entities

/**
 * Outcome recorded on a [DbProductInventoryStatusTransition] row when the brand inventory alert digest job
 * resolves it — either [SENT] when a push notification was emitted, or the reason the alert was suppressed.
 */
enum class ProductInventoryStatusTransitionReason {
    SENT,
    EXPERIMENT_CONTROL,
    DELIVERY_DISABLED,
    STALE,
    RECOVERED,
    UNPUBLISHED,
    BACKORDERED,
    DUPLICATE,
    SUPERSEDED,
}
