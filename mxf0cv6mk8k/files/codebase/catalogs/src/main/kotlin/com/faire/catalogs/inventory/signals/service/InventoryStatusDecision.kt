package com.faire.catalogs.inventory.signals.service

import com.faire.catalogs.inventory.api.ProductOptionInventoryStatus

/**
 * @property demandSource the demand curve the status came from, or null when the status was settled
 *   before any demand was consulted (backordered, untracked, unorderable, or continue selling with no stock left).
 * @property forecastResult the forecast walk behind a [ForecastDemandSource.FORECAST] status, null otherwise.
 */
data class InventoryStatusDecision(
    val status: ProductOptionInventoryStatus,
    val demandSource: ForecastDemandSource?,
    val forecastResult: ForecastDaysOfSupplyResult?,
)
