package com.faire.catalogs.products.inventory_signals.service

import com.faire.catalogs.inventory.api.CombinedInventoryQuantityReader
import com.faire.catalogs.inventory.api.OptionWeeklyDemandForecast
import com.faire.catalogs.inventory.api.ProductOptionInventoryStatus
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_LOW_STOCK_DAYS_OF_SUPPLY_THRESHOLD
import com.faire.catalogs.inventory.signals.service.ForecastDaysOfSupplyResult
import com.faire.catalogs.inventory.signals.service.ForecastDemandSource
import com.faire.catalogs.inventory.signals.service.InventorySignalComputationService
import com.faire.catalogs.inventory.signals.service.InventorySignalComputationService.OptionInventorySignalInputs
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionUnitsSold
import com.faire.catalogs.persistence.queries.ProductOptionUnitsSoldQueries
import com.faire.catalogs.persistence.service.ProductOptionInventorySignalsWriter
import com.faire.catalogs.products.inventory_signals.metrics.LowStockDemandSourceMetric
import com.faire.catalogs.products.inventory_signals.metrics.RecomputeOptionInventorySignalsMetric
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.products.inventory.InventoryQuantity
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.INVENTORY)

@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class OptionInventorySignalRecomputer @Inject constructor(
    private val combinedInventoryQuantityReader: CombinedInventoryQuantityReader,
) {
    /**
     * Reads the rows signal inputs come from, units sold and available inventory, for every option in
     * [productOptionTokens] at once. Callers recomputing several options read these once up front instead of
     * once per option.
     */
    fun readSignalSources(
        session: ReadSession,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): OptionSignalSources = OptionSignalSources(
        productOptionTokens = productOptionTokens,
        unitsSoldByToken = ProductOptionUnitsSoldQueries.findByTokens(session, productOptionTokens)
            .associate { dbUnitsSold ->
                dbUnitsSold.token to OptionUnitsSold(
                    unitsSold7d = dbUnitsSold.unitsSold7d,
                    unitsSold30d = dbUnitsSold.unitsSold30d,
                    unitsSold90d = dbUnitsSold.unitsSold90d,
                )
            },
        availableQuantitiesByToken = combinedInventoryQuantityReader
            .getCombinedQuantitiesInSession(session = session, productOptionTokens = productOptionTokens)
            .mapValues { (_, quantities) -> quantities.available },
    )

    /**
     * [forecast] must be read before the caller's transaction opens, so no DynamoDB read holds
     * a Hibernate session open. [sources] must come from [readSignalSources] in [session] and cover
     * [dbProductOption].
     */
    fun recomputeAndUpsert(
        session: WriteSession,
        dbProductOption: DbCatalogProductOption,
        dbProduct: DbCatalogProduct,
        computationService: InventorySignalComputationService,
        settings: Settings,
        isOrderable: Boolean,
        forecast: OptionWeeklyDemandForecast?,
        sources: OptionSignalSources,
    ): RecomputedSignal {
        val inputs = buildInputs(
            session = session,
            dbProductOption = dbProductOption,
            dbProduct = dbProduct,
            isOrderable = isOrderable,
            sources = sources,
        )
        val lowStockLeadTimeDays = resolveLowStockLeadTimeDays(dbProduct.brand.lowStockLeadTimeDays, settings)
        val decision = computationService.decideInventoryStatus(
            inputs = inputs,
            lowStockLeadTimeDays = lowStockLeadTimeDays,
            forecast = forecast,
        )
        val newSellingFast = computationService.computeSellingFast(
            unitsSold7d = inputs.unitsSold7d,
            unitsSold30d = inputs.unitsSold30d,
        )
        val result = ProductOptionInventorySignalsWriter.upsert(
            session = session,
            productOptionToken = dbProductOption.token,
            inventoryStatus = decision.status,
            isSellingFast = newSellingFast,
        )
        RecomputeOptionInventorySignalsMetric.record(skipIfUnchanged = !result.changed)
        return RecomputedSignal(
            productOptionToken = dbProductOption.token,
            productToken = dbProduct.token,
            inputs = inputs,
            lowStockLeadTimeDays = lowStockLeadTimeDays,
            inventoryStatus = decision.status,
            isSellingFast = newSellingFast,
            changed = result.changed,
            demandSource = decision.demandSource,
            forecastResult = decision.forecastResult,
            forecast = decision.forecastResult?.let { forecast },
        )
    }

    /**
     * Counts the decision's demand source and records its shadow row, for a recompute that already
     * happened.
     *
     * Call only after the write transaction commits: `callPrimary` retries would otherwise count one
     * decision several times, and a Firehose failure must not roll back a brand's inventory write.
     * Failures are swallowed for the same reason.
     *
     * Eligibility is the builder's decision; re-checking it at a call site splits one gate in two.
     */
    fun recordAfterCommit(
        recomputed: RecomputedSignal,
        shadowComparisonBuilder: ForecastShadowComparisonBuilder,
        shadowRecorder: InventoryDaysOfSupplyShadowKinesisRecorder,
    ) {
        try {
            val demandSource = recomputed.demandSource
            if (demandSource != null) LowStockDemandSourceMetric.record(demandSource)
            val shadowRecord = shadowComparisonBuilder.build(recomputed) ?: return
            shadowRecorder.addRecord(shadowRecord)
        } catch (thrown: Exception) {
            logger.warn(
                throwable = thrown,
                message = "Failed to record the low-stock decision after commit",
                metadata = mapOf("productOptionToken" to recomputed.productOptionToken),
            )
        }
    }

    /**
     * The lead time an option's days of supply is compared against: the brand's override, else the
     * global threshold. Shared with admin2 so the page states the threshold the recompute applied.
     */
    fun resolveLowStockLeadTimeDays(brandLowStockLeadTimeDays: Int?, settings: Settings): Int =
        brandLowStockLeadTimeDays ?: settings.get(INVENTORY_SIGNAL_LOW_STOCK_DAYS_OF_SUPPLY_THRESHOLD).toInt()

    /**
     * The one place an option's signal inputs are assembled, used by the recompute and by admin2's
     * live evaluation so the two cannot disagree on what the rule sees.
     *
     * @param isOrderable whether a retailer can buy the option now, computed by the caller from
     *   current inventory rather than the stored availability column.
     * @param sources rows from [readSignalSources] in [session] covering [dbProductOption].
     */
    fun buildInputs(
        session: ReadSession,
        dbProductOption: DbCatalogProductOption,
        dbProduct: DbCatalogProduct,
        isOrderable: Boolean,
        sources: OptionSignalSources,
    ): OptionInventorySignalInputs {
        val unitsSold = sources.unitsSold(dbProductOption.token)
        return OptionInventorySignalInputs(
            availableQuantity = sources.availableQuantity(dbProductOption.token),
            unitsSold7d = unitsSold.unitsSold7d,
            unitsSold30d = unitsSold.unitsSold30d,
            unitsSold90d = unitsSold.unitsSold90d,
            backorderedUntilDate = dbProductOption.states.backorderedUntilDate,
            isOrderable = isOrderable,
            allowSalesWhenOutOfStock = dbProduct.brandAvailability.allowSalesWhenOutOfStock,
        )
    }

    /**
     * Units sold and available inventory for the options [readSignalSources] was asked for. Reading an option
     * outside that set throws, since a missing row would otherwise read as no sales and untracked inventory.
     */
    internal class OptionSignalSources(
        private val productOptionTokens: Set<Token<PRODUCT_OPTION>>,
        private val unitsSoldByToken: Map<Token<PRODUCT_OPTION>, OptionUnitsSold>,
        private val availableQuantitiesByToken: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
    ) {
        fun unitsSold(productOptionToken: Token<PRODUCT_OPTION>): OptionUnitsSold {
            requireRead(productOptionToken)
            return unitsSoldByToken[productOptionToken] ?: OptionUnitsSold.NONE
        }

        fun availableQuantity(productOptionToken: Token<PRODUCT_OPTION>): InventoryQuantity {
            requireRead(productOptionToken)
            return availableQuantitiesByToken[productOptionToken] ?: InventoryQuantity.Untracked
        }

        private fun requireRead(productOptionToken: Token<PRODUCT_OPTION>) {
            require(productOptionToken in productOptionTokens) {
                "Signal sources were not read for $productOptionToken"
            }
        }
    }

    /**
     * An option's trailing sales, copied out of [DbCatalogProductOptionUnitsSold]. Options with no row have sold none.
     */
    internal data class OptionUnitsSold(
        val unitsSold7d: Long,
        val unitsSold30d: Long,
        val unitsSold90d: Long,
    ) {
        companion object {
            val NONE = OptionUnitsSold(unitsSold7d = 0L, unitsSold30d = 0L, unitsSold90d = 0L)
        }
    }

    /**
     * Carries what the live computation used and persisted. A comparison built from re-derived
     * inputs or a re-read status would read as method disagreement that never happened.
     *
     * @property forecast the forecast behind [forecastResult], null whenever [forecastResult] is.
     */
    internal data class RecomputedSignal(
        val productOptionToken: Token<PRODUCT_OPTION>,
        val productToken: Token<PRODUCT>,
        val inputs: OptionInventorySignalInputs,
        val lowStockLeadTimeDays: Int,
        val inventoryStatus: ProductOptionInventoryStatus,
        val isSellingFast: Boolean,
        val changed: Boolean,
        val demandSource: ForecastDemandSource?,
        val forecastResult: ForecastDaysOfSupplyResult?,
        val forecast: OptionWeeklyDemandForecast?,
    )
}
