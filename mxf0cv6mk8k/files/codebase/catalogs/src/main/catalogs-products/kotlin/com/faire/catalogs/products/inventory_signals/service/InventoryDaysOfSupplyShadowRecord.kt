package com.faire.catalogs.products.inventory_signals.service

import com.faire.catalogs.inventory.api.ProductOptionInventoryStatus
import com.faire.catalogs.inventory.signals.service.ForecastDemandSource
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.vendor.amazon.KinesisRecord
import java.time.Instant
import com.faire.products.proto.InventoryDaysOfSupplyShadowRecord as InventoryDaysOfSupplyShadowRecordProto

/**
 * One option's low-stock decision, written to the `inventory_daysofsupply_shadow` stream. The
 * persisted status and the forecast walk behind it sit on one row, so the analysis needs no joins.
 *
 * Field names are the snake_case Snowpipe columns after the Firehose Gson's
 * LOWER_CASE_WITH_UNDERSCORES policy; the pipe reads each column by literal JSON path, so renaming
 * a field lands its column NULL rather than failing. The pipe's `existing_daily_velocity` and
 * `existing_days_of_supply` columns have no field and load as NULL.
 *
 * Build one with [from] rather than the constructor, so the string conversions below stay here.
 */
internal data class InventoryDaysOfSupplyShadowRecord(
    val computedAt: Instant,
    // Token string ids ("po_..." / "p_..."). The Firehose Gson has no Token adapter and reflects
    // Token<*> into {"token_type":{...},"id":"..."}, which the pipe reads as NULL, silently.
    val productOptionToken: String,
    val productToken: String,
    val availableUnits: Long?,
    val lowStockLeadTimeDays: Int,
    // The persisted verdict, which applies the low-stock sales floors; forecastStatus does not.
    val existingStatus: ProductOptionInventoryStatus,
    val forecastDaysOfSupply: Double?,
    val forecastStatus: ProductOptionInventoryStatus?,
    // ISO-8601 dates (yyyy-MM-dd) as strings. The Firehose Gson has no LocalDate adapter, and
    // reflecting java.time on JDK 21 throws, which drops the whole batch rather than one field.
    val stockoutWeekStart: String?,
    val demandSource: ForecastDemandSource,
    val forecastAsOfWeek: String?,
    val forecastModelVersion: String?,
) : KinesisRecord, Wireable<InventoryDaysOfSupplyShadowRecordProto> {
    override fun toWire(wireAdapter: WireAdapter): InventoryDaysOfSupplyShadowRecordProto {
        return InventoryDaysOfSupplyShadowRecordProto(
            computed_at = computedAt.toEpochMilli(),
            product_option_token = productOptionToken,
            product_token = productToken,
            available_units = availableUnits,
            low_stock_lead_time_days = lowStockLeadTimeDays,
            existing_status = existingStatus.name,
            forecast_days_of_supply = forecastDaysOfSupply,
            forecast_status = forecastStatus?.name,
            stockout_week_start = stockoutWeekStart,
            demand_source = demandSource.name,
            forecast_as_of_week = forecastAsOfWeek,
            forecast_model_version = forecastModelVersion,
        )
    }

    companion object {
        /**
         * Fills the forecast columns only when the forecast decided [recomputed], so no forecast
         * column can be attributed to a forecast that did not produce the status.
         */
        fun from(
            computedAt: Instant,
            recomputed: OptionInventorySignalRecomputer.RecomputedSignal,
            availableUnits: Long,
            demandSource: ForecastDemandSource,
        ): InventoryDaysOfSupplyShadowRecord {
            val forecastResult = recomputed.forecastResult
            return InventoryDaysOfSupplyShadowRecord(
                computedAt = computedAt,
                productOptionToken = recomputed.productOptionToken.id,
                productToken = recomputed.productToken.id,
                availableUnits = availableUnits,
                lowStockLeadTimeDays = recomputed.lowStockLeadTimeDays,
                existingStatus = recomputed.inventoryStatus,
                forecastDaysOfSupply = forecastResult?.daysOfSupply,
                forecastStatus = forecastResult?.let { rawForecastStatus(it.daysOfSupply, recomputed.lowStockLeadTimeDays) },
                stockoutWeekStart = forecastResult?.stockoutWeekStart?.toString(),
                demandSource = demandSource,
                forecastAsOfWeek = recomputed.forecast?.asOfWeek?.toString(),
                forecastModelVersion = recomputed.forecast?.modelVersion,
            )
        }

        private fun rawForecastStatus(daysOfSupply: Double?, lowStockLeadTimeDays: Int): ProductOptionInventoryStatus =
            if (daysOfSupply != null && daysOfSupply < lowStockLeadTimeDays) {
                ProductOptionInventoryStatus.LOW_STOCK
            } else {
                ProductOptionInventoryStatus.IN_STOCK
            }
    }
}
