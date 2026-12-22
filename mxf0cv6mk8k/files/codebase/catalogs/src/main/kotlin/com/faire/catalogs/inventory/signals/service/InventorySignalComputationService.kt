package com.faire.catalogs.inventory.signals.service

import com.faire.catalogs.inventory.api.OptionWeeklyDemandForecast
import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.inventory.api.ProductOptionInventoryStatus
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_LOW_STOCK_MIN_UNITS_SOLD_30D
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_LOW_STOCK_MIN_UNITS_SOLD_90D
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_SELLING_FAST_MIN_UNITS_SOLD_30D
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_SELLING_FAST_VELOCITY_RATIO
import com.faire.core.time.Clock
import com.faire.products.inventory.InventoryQuantity
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Pure computation of inventory insight signals (low stock, selling fast) for catalog options and products.
 * Does not persist or trigger search reindex — callers handle side effects.
 *
 * [decideInventoryStatus] takes low stock from the forecast walk in [ForecastDaysOfSupplyCalculator]
 * when the option has a forecast, and from trailing sales otherwise. The walk has no settings to
 * read and so stays outside this service.
 */
@Singleton
class InventorySignalComputationService @Inject internal constructor(
    private val settings: Settings,
    private val clock: Clock,
) {

    fun computeSellingFast(unitsSold7d: Long, unitsSold30d: Long): Boolean {
        if (unitsSold30d < settings.get(INVENTORY_SIGNAL_SELLING_FAST_MIN_UNITS_SOLD_30D)) return false

        val avgDailyUnitsSoldL7D = unitsSold7d / 7.0
        val avgDailyUnitsSoldP23 = (unitsSold30d - unitsSold7d) / 23.0
        return avgDailyUnitsSoldL7D > settings.get(INVENTORY_SIGNAL_SELLING_FAST_VELOCITY_RATIO) * avgDailyUnitsSoldP23
    }

    /**
     * Decides an option's inventory status. The first matching rule wins: backordered, untracked,
     * unorderable and sold-through continue-selling options are settled before demand is consulted; a forecast
     * with an open week decides on its own; anything else takes the trailing-sales rule.
     */
    fun decideInventoryStatus(
        inputs: OptionInventorySignalInputs,
        lowStockLeadTimeDays: Int,
        forecast: OptionWeeklyDemandForecast?,
    ): InventoryStatusDecision {
        if (inputs.backorderedUntilDate != null) return decidedWithoutDemand(ProductOptionInventoryStatus.OUT_OF_STOCK)

        val availableQuantity = inputs.availableQuantity as? InventoryQuantity.Quantity
            ?: return decidedWithoutDemand(ProductOptionInventoryStatus.IN_STOCK)
        if (!inputs.isOrderable) return decidedWithoutDemand(ProductOptionInventoryStatus.OUT_OF_STOCK)

        if (inputs.allowSalesWhenOutOfStock && !availableQuantity.isAvailable) {
            return decidedWithoutDemand(ProductOptionInventoryStatus.IN_STOCK)
        }

        return forecast?.let { decideFromForecast(availableQuantity, inputs, lowStockLeadTimeDays, it) }
            ?: decideFromTrailingSales(availableQuantity, inputs, lowStockLeadTimeDays)
    }

    fun recomputeInventoryStatusForProduct(
        optionStatuses: Collection<ProductOptionInventoryStatus>,
    ): ProductInventoryStatus = when {
        optionStatuses.isEmpty() -> ProductInventoryStatus.UNKNOWN
        optionStatuses.any { it == ProductOptionInventoryStatus.IN_STOCK } -> ProductInventoryStatus.IN_STOCK
        optionStatuses.any { it == ProductOptionInventoryStatus.LOW_STOCK } -> ProductInventoryStatus.LOW_STOCK
        else -> ProductInventoryStatus.OUT_OF_STOCK
    }

    fun recomputeSellingFastForProduct(optionSellingFast: Collection<Boolean>): Boolean =
        optionSellingFast.any { it }

    /**
     * The trailing daily sales rate the trailing-sales rule runs on, or null when the option has
     * not sold enough for that rate to mean anything. The floors keep it from badging a product off
     * a handful of units.
     */
    fun computeDailyVelocityBasedOnPastSales(inputs: OptionInventorySignalInputs): Double? =
        if (meetsLowStockSalesFloor(inputs)) computeDailyVelocityIgnoringFloors(inputs) else null

    fun meetsLowStockSalesFloor(inputs: OptionInventorySignalInputs): Boolean =
        inputs.unitsSold30d >= settings.get(INVENTORY_SIGNAL_LOW_STOCK_MIN_UNITS_SOLD_30D) ||
            inputs.unitsSold90d >= settings.get(INVENTORY_SIGNAL_LOW_STOCK_MIN_UNITS_SOLD_90D)

    private fun decideFromForecast(
        availableQuantity: InventoryQuantity.Quantity,
        inputs: OptionInventorySignalInputs,
        lowStockLeadTimeDays: Int,
        forecast: OptionWeeklyDemandForecast,
    ): InventoryStatusDecision? {
        val forecastResult = ForecastDaysOfSupplyCalculator.computeDaysOfSupplyFromForecast(
            availableQuantity = availableQuantity.quantity,
            forecast = forecast,
            todayUtc = LocalDate.ofInstant(clock.currentInstant(), ZoneOffset.UTC),
        ) ?: return null

        val daysOfSupply = forecastResult.daysOfSupply
        val isLowStock = meetsLowStockSalesFloor(inputs) && daysOfSupply != null && daysOfSupply < lowStockLeadTimeDays
        return InventoryStatusDecision(
            status = if (isLowStock) ProductOptionInventoryStatus.LOW_STOCK else ProductOptionInventoryStatus.IN_STOCK,
            demandSource = ForecastDemandSource.FORECAST,
            forecastResult = forecastResult,
        )
    }

    private fun decideFromTrailingSales(
        availableQuantity: InventoryQuantity.Quantity,
        inputs: OptionInventorySignalInputs,
        lowStockLeadTimeDays: Int,
    ): InventoryStatusDecision = InventoryStatusDecision(
        status = statusFromTrailingSales(availableQuantity, inputs, lowStockLeadTimeDays),
        demandSource = ForecastDemandSource.FALLBACK_FLAT,
        forecastResult = null,
    )

    private fun statusFromTrailingSales(
        availableQuantity: InventoryQuantity.Quantity,
        inputs: OptionInventorySignalInputs,
        lowStockLeadTimeDays: Int,
    ): ProductOptionInventoryStatus {
        val dailyVelocity = computeDailyVelocityBasedOnPastSales(inputs) ?: return ProductOptionInventoryStatus.IN_STOCK
        val daysOfSupply = availableQuantity.quantity / dailyVelocity
        return if (daysOfSupply < lowStockLeadTimeDays) {
            ProductOptionInventoryStatus.LOW_STOCK
        } else {
            ProductOptionInventoryStatus.IN_STOCK
        }
    }

    private fun computeDailyVelocityIgnoringFloors(inputs: OptionInventorySignalInputs): Double? =
        maxOf(inputs.unitsSold30d / 30.0, inputs.unitsSold90d / 90.0).takeIf { it > 0.0 }

    private fun decidedWithoutDemand(status: ProductOptionInventoryStatus): InventoryStatusDecision =
        InventoryStatusDecision(status = status, demandSource = null, forecastResult = null)

    /**
     * @property isOrderable whether a retailer can actually buy this option, taken from the option's
     *   `brandAvailability`. That is the one place the per-option order minimum is resolved for every selling
     *   method — case pack, per-option MOQ, open sizing, and prepack — so this signal reads it rather than
     *   re-deriving it and risking a verdict that contradicts the storefront.
     * @property allowSalesWhenOutOfStock the product's continue-selling setting: retailers can order past zero stock.
     */
    data class OptionInventorySignalInputs(
        val availableQuantity: InventoryQuantity,
        val unitsSold7d: Long,
        val unitsSold30d: Long,
        val unitsSold90d: Long,
        val backorderedUntilDate: DateTime?,
        val isOrderable: Boolean,
        val allowSalesWhenOutOfStock: Boolean,
    )
}
