package com.faire.catalogs.products.inventory_signals.service

import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_FORECAST_DOS_ENABLED_260817
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_FORECAST_DOS_SHADOW_SAMPLE_RATE
import com.faire.catalogs.products.inventory_signals.metrics.ForecastShadowEligibilityMetric
import com.faire.catalogs.products.inventory_signals.metrics.ForecastShadowEligibilityMetric.Decision
import com.faire.catalogs.products.inventory_signals.service.OptionInventorySignalRecomputer.RecomputedSignal
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.products.inventory.InventoryQuantity
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Builds one low-stock decision record from a recompute that already happened, or null when this
 * recompute should not emit. Knows nothing about where recomputes come from, reads nothing remote,
 * and has no write side effects.
 *
 * Gate order is killswitch, orderability, tracked inventory, continue selling, then sample. Sampling
 * last makes the cohort exactly [INVENTORY_SIGNAL_FORECAST_DOS_SHADOW_SAMPLE_RATE] of the options
 * whose status depends on demand. The low-stock sales floors are deliberately not a gate: options
 * too quiet for the badge to rate are where the forecast and the floor differ most.
 */
@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class ForecastShadowComparisonBuilder @Inject constructor(
    private val settings: Settings,
    private val clock: Clock,
) {
    fun build(recomputed: RecomputedSignal): InventoryDaysOfSupplyShadowRecord? {
        if (!settings.get(INVENTORY_SIGNAL_FORECAST_DOS_ENABLED_260817)) return reject(Decision.KILLSWITCH_OFF)

        val inputs = recomputed.inputs
        if (inputs.backorderedUntilDate != null || !inputs.isOrderable) return reject(Decision.NOT_ORDERABLE)

        val availableUnits = (inputs.availableQuantity as? InventoryQuantity.Quantity)?.quantity
            ?: return reject(Decision.INVENTORY_NOT_TRACKED)
        if (inputs.allowSalesWhenOutOfStock) return reject(Decision.CONTINUE_SELLING)

        val sampleRate = settings.get(INVENTORY_SIGNAL_FORECAST_DOS_SHADOW_SAMPLE_RATE)
        if (!ForecastDosShadowSampler.isSampled(recomputed.productOptionToken.id, sampleRate)) {
            return reject(Decision.NOT_SAMPLED)
        }

        val demandSource = checkNotNull(recomputed.demandSource) {
            "An orderable, tracked, non-continue-selling option's low-stock decision always consults demand"
        }
        ForecastShadowEligibilityMetric.record(Decision.EMITTED)
        return InventoryDaysOfSupplyShadowRecord.from(
            computedAt = clock.currentInstant(),
            recomputed = recomputed,
            availableUnits = availableUnits,
            demandSource = demandSource,
        )
    }

    private fun reject(decision: Decision): InventoryDaysOfSupplyShadowRecord? {
        ForecastShadowEligibilityMetric.record(decision)
        return null
    }
}
