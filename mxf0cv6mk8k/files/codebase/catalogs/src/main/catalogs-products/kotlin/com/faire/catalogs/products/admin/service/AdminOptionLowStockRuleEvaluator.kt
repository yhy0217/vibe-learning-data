package com.faire.catalogs.products.admin.service

import com.faire.catalogs.inventory.api.OptionWeeklyDemandForecast
import com.faire.catalogs.inventory.signals.service.ForecastDaysOfSupplyCalculator
import com.faire.catalogs.inventory.signals.service.ForecastDaysOfSupplyResult
import com.faire.catalogs.inventory.signals.service.InventorySignalComputationService
import com.faire.catalogs.inventory.signals.service.InventoryStatusDecision
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.products.inventory_signals.service.OptionInventorySignalRecomputer
import com.faire.catalogs.products.service.ProductBrandAvailabilityManager
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.core.time.Clock
import com.faire.persistence.ReadSession
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.Product.BrandAvailability.IN_STOCK
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Decides each option's low-stock status the way the recompute jobs do right now, so admin2 can
 * explain a badge with the rule that actually set it rather than with a past-sales approximation.
 *
 * It reuses [OptionInventorySignalRecomputer]'s inputs and lead time and calls the live
 * [InventorySignalComputationService.decideInventoryStatus] instead of re-deriving the rule: an
 * admin-side copy is how the page drifted from the recompute once the forecast started deciding.
 */
@Singleton
internal class AdminOptionLowStockRuleEvaluator @Inject constructor(
    private val optionInventorySignalRecomputer: OptionInventorySignalRecomputer,
    private val computationService: InventorySignalComputationService,
    private val productBrandAvailabilityManager: ProductBrandAvailabilityManager,
    private val settings: Settings,
    private val clock: Clock,
) {
    /**
     * Evaluates every non-deleted option of [dbProduct] as of today in UTC.
     *
     * [forecastsByToken] must be read before [session] opens, so no DynamoDB read holds the
     * session. An option missing from it is evaluated as having no forecast, which is also how a
     * failed forecast read or the killswitch being off reaches this method.
     */
    fun evaluate(
        session: ReadSession,
        dbProduct: DbCatalogProduct,
        forecastsByToken: Map<Token<PRODUCT_OPTION>, OptionWeeklyDemandForecast?>,
    ): Map<Token<PRODUCT_OPTION>, OptionLowStockRuleEvaluation> {
        val availabilitiesByToken = productBrandAvailabilityManager.computeOptionAvailabilities(session, dbProduct)
        val lowStockLeadTimeDays = optionInventorySignalRecomputer.resolveLowStockLeadTimeDays(
            brandLowStockLeadTimeDays = dbProduct.brand.lowStockLeadTimeDays,
            settings = settings,
        )
        val todayUtc = LocalDate.ofInstant(clock.currentInstant(), ZoneOffset.UTC)
        val dbProductOptions = dbProduct.getNonDeletedOptions()
        val signalSources = optionInventorySignalRecomputer.readSignalSources(
            session = session,
            productOptionTokens = dbProductOptions.mapToSet { it.token },
        )
        return dbProductOptions.associate { dbProductOption ->
            val inputs = optionInventorySignalRecomputer.buildInputs(
                session = session,
                dbProductOption = dbProductOption,
                dbProduct = dbProduct,
                isOrderable = availabilitiesByToken[dbProductOption.token] == IN_STOCK,
                sources = signalSources,
            )
            val forecast = forecastsByToken[dbProductOption.token]
            dbProductOption.token to OptionLowStockRuleEvaluation(
                decision = computationService.decideInventoryStatus(
                    inputs = inputs,
                    lowStockLeadTimeDays = lowStockLeadTimeDays,
                    forecast = forecast,
                ),
                forecast = forecast,
                forecastDaysOfSupply = forecast?.let {
                    computeForecastDaysOfSupply(inputs.availableQuantity, it, todayUtc)
                },
            )
        }
    }

    private fun computeForecastDaysOfSupply(
        availableQuantity: InventoryQuantity,
        forecast: OptionWeeklyDemandForecast,
        todayUtc: LocalDate,
    ): ForecastDaysOfSupplyResult? {
        val trackedQuantity = availableQuantity as? InventoryQuantity.Quantity ?: return null
        return ForecastDaysOfSupplyCalculator.computeDaysOfSupplyFromForecast(
            availableQuantity = trackedQuantity.quantity,
            forecast = forecast,
            todayUtc = todayUtc,
        )
    }

    /**
     * @property decision the status the rule gives today and the demand curve that decided it.
     * @property forecast the option's forecast, whether or not it decided the status.
     * @property forecastDaysOfSupply the forecast walk for today, or null without a forecast, with
     *   untracked stock, or when no forecast week is still open. It is computed even when the
     *   status was settled without demand, so admin2 can show what the forecast predicts.
     */
    internal data class OptionLowStockRuleEvaluation(
        val decision: InventoryStatusDecision,
        val forecast: OptionWeeklyDemandForecast?,
        val forecastDaysOfSupply: ForecastDaysOfSupplyResult?,
    )
}
