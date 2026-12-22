package com.faire.catalogs.products.admin.service

import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.inventory.api.ProductOptionInventoryStatus
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_LOW_STOCK_MIN_UNITS_SOLD_30D
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_LOW_STOCK_MIN_UNITS_SOLD_90D
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_SELLING_FAST_MIN_UNITS_SOLD_30D
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_SELLING_FAST_VELOCITY_RATIO
import com.faire.catalogs.inventory.signals.service.ForecastDemandSource
import com.faire.catalogs.inventory.signals.service.InventoryStatusDecision
import com.faire.catalogs.persistence.entities.DbCatalogProductInventorySignals
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionGmv
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionInventorySignals
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionUnitsSold
import com.faire.catalogs.products.admin.service.AdminOptionLowStockRuleEvaluator.OptionLowStockRuleEvaluation
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.money.MoneyChanger
import com.faire.persistence.ReadSession
import com.faire.products.inventory.toData
import com.faire.proto.admin.AdminProductInventoryInsightsResponse
import com.faire.proto.admin.AdminProductInventoryInsightsResponse.AppliedThresholds
import com.faire.proto.admin.AdminProductInventoryInsightsResponse.DemandSource
import com.faire.proto.admin.AdminProductInventoryInsightsResponse.ForecastMetrics
import com.faire.proto.admin.AdminProductInventoryInsightsResponse.InventoryStatus
import com.faire.proto.admin.AdminProductInventoryInsightsResponse.OptionInsight
import com.faire.proto.admin.AdminProductInventoryInsightsResponse.ProductInsight
import com.faire.proto.admin.AdminProductInventoryInsightsResponse.SalesMetrics
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductOptionInventoryQuantities
import com.faire.settings.Settings
import org.joda.money.CurrencyUnit
import kotlin.math.max

internal object AdminProductInventoryInsightsAssembler {

    private const val CENTS_PER_DOLLAR = 100L
    private const val USD_CURRENCY = "USD"

    fun assemble(
        session: ReadSession,
        optionTokens: Collection<Token<PRODUCT_OPTION>>,
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        productSignal: DbCatalogProductInventorySignals?,
        optionSignalsByToken: Map<Token<PRODUCT_OPTION>, DbCatalogProductOptionInventorySignals>,
        unitsSoldByToken: Map<Token<PRODUCT_OPTION>, DbCatalogProductOptionUnitsSold>,
        gmvByToken: Map<Token<PRODUCT_OPTION>, DbCatalogProductOptionGmv>,
        inventoryByToken: Map<Token<PRODUCT_OPTION>, ProductOptionInventoryQuantities>,
        lowStockRuleEvaluationsByToken: Map<Token<PRODUCT_OPTION>, OptionLowStockRuleEvaluation>,
        forecastReadFailed: Boolean,
        brandCurrency: CurrencyUnit,
        moneyChanger: MoneyChanger,
        settings: Settings,
        effectiveLowStockDaysOfSupplyThreshold: Double,
    ): AdminProductInventoryInsightsResponse {
        val optionInsights = optionTokens.map { optionToken ->
            buildOptionInsight(
                session = session,
                optionToken = optionToken,
                signal = optionSignalsByToken[optionToken],
                unitsSold = unitsSoldByToken[optionToken],
                gmv = gmvByToken[optionToken],
                inventory = inventoryByToken[optionToken],
                lowStockRuleEvaluation = lowStockRuleEvaluationsByToken[optionToken],
                brandCurrency = brandCurrency,
                moneyChanger = moneyChanger,
            )
        }

        val cumulativeSalesMetrics = buildCumulativeSalesMetrics(
            session = session,
            optionInsights = optionInsights,
            unitsSoldByToken = unitsSoldByToken,
            gmvByToken = gmvByToken,
            brandCurrency = brandCurrency,
            moneyChanger = moneyChanger,
        )

        val productInsight = ProductInsight(
            productToken = productToken.id,
            inventoryStatus = productSignal?.inventoryStatus?.toProto() ?: InventoryStatus.INVENTORY_STATUS_UNKNOWN,
            isSellingFast = productSignal?.isSellingFast ?: false,
            optionInsights = optionInsights,
            cumulativeSalesMetrics = cumulativeSalesMetrics,
            signalsUpdatedAt = productSignal?.updatedAt?.toString(),
            forecastReadFailed = forecastReadFailed,
        )

        return AdminProductInventoryInsightsResponse(
            brandToken = brandToken.id,
            productInsight = productInsight,
            appliedThresholds = buildAppliedThresholds(settings, effectiveLowStockDaysOfSupplyThreshold),
        )
    }

    private fun buildOptionInsight(
        session: ReadSession,
        optionToken: Token<PRODUCT_OPTION>,
        signal: DbCatalogProductOptionInventorySignals?,
        unitsSold: DbCatalogProductOptionUnitsSold?,
        gmv: DbCatalogProductOptionGmv?,
        inventory: ProductOptionInventoryQuantities?,
        lowStockRuleEvaluation: OptionLowStockRuleEvaluation?,
        brandCurrency: CurrencyUnit,
        moneyChanger: MoneyChanger,
    ): OptionInsight {
        val availableQty = inventory?.availableQuantity?.toData()?.getQuantityOrNull()
        val salesMetrics = buildSalesMetrics(
            session = session,
            unitsSold = unitsSold,
            gmv = gmv,
            availableQty = availableQty,
            brandCurrency = brandCurrency,
            moneyChanger = moneyChanger,
        )
        return OptionInsight(
            optionToken = optionToken.id,
            inventoryStatus = signal?.inventoryStatus?.toProto() ?: InventoryStatus.INVENTORY_STATUS_UNKNOWN,
            isSellingFast = signal?.isSellingFast ?: false,
            availableQuantity = availableQty,
            salesMetrics = salesMetrics,
            signalsUpdatedAt = signal?.updatedAt?.toString(),
            forecastMetrics = lowStockRuleEvaluation?.let(::buildForecastMetrics),
            demandSource = lowStockRuleEvaluation?.decision?.toDemandSourceProto(),
            currentRuleInventoryStatus = lowStockRuleEvaluation?.decision?.status?.toProto(),
        )
    }

    private fun buildForecastMetrics(evaluation: OptionLowStockRuleEvaluation): ForecastMetrics? {
        val forecast = evaluation.forecast ?: return null
        return ForecastMetrics(
            asOfWeek = forecast.asOfWeek.toString(),
            modelVersion = forecast.modelVersion,
            firstWeekStart = forecast.firstWeekStart.toString(),
            weeklyUnits = forecast.weeklyUnits,
            daysOfSupply = evaluation.forecastDaysOfSupply?.daysOfSupply,
            stockoutWeekStart = evaluation.forecastDaysOfSupply?.stockoutWeekStart?.toString(),
        )
    }

    private fun buildSalesMetrics(
        session: ReadSession,
        unitsSold: DbCatalogProductOptionUnitsSold?,
        gmv: DbCatalogProductOptionGmv?,
        availableQty: Long?,
        brandCurrency: CurrencyUnit,
        moneyChanger: MoneyChanger,
    ): SalesMetrics? {
        if (unitsSold == null && gmv == null) return null
        val daysOfSupply = computeDaysOfSupply(
            availableQty = availableQty,
            unitsSold30d = unitsSold?.unitsSold30d,
            unitsSold90d = unitsSold?.unitsSold90d,
        )
        return SalesMetrics(
            unitsSold7d = unitsSold?.unitsSold7d,
            unitsSold30d = unitsSold?.unitsSold30d,
            unitsSold90d = unitsSold?.unitsSold90d,
            gmv30d = gmv?.last30DGmv?.toConvertedFaireMoney(brandCurrency, moneyChanger),
            gmv180d = gmv?.last180DGmv?.toConvertedFaireMoney(brandCurrency, moneyChanger),
            daysOfSupply = daysOfSupply,
            updatedAt = unitsSold?.updatedAt?.toString() ?: gmv?.updatedAt?.toString(),
        )
    }

    private fun buildCumulativeSalesMetrics(
        session: ReadSession,
        optionInsights: List<OptionInsight>,
        unitsSoldByToken: Map<Token<PRODUCT_OPTION>, DbCatalogProductOptionUnitsSold>,
        gmvByToken: Map<Token<PRODUCT_OPTION>, DbCatalogProductOptionGmv>,
        brandCurrency: CurrencyUnit,
        moneyChanger: MoneyChanger,
    ): SalesMetrics? {
        val optionTokens = optionInsights.mapNotNull { it.optionToken?.toToken<PRODUCT_OPTION>() }
        val allUnitsSold = optionTokens.mapNotNull { unitsSoldByToken[it] }
        val allGmv = optionTokens.mapNotNull { gmvByToken[it] }
        if (allUnitsSold.isEmpty() && allGmv.isEmpty()) return null

        val totalUnitsSold30d = allUnitsSold.sumOf { it.unitsSold30d }
        val totalUnitsSold90d = allUnitsSold.sumOf { it.unitsSold90d }

        // Only include options with tracked inventory in the days-of-supply ratio.
        // Using total sales as the denominator while the numerator only counts tracked inventory
        // would understate supply for products where some options have no inventory row.
        val trackedOptionTokens = optionInsights
            .filter { it.availableQuantity != null }
            .mapNotNullToSet { it.optionToken?.toToken<PRODUCT_OPTION>() }
        val totalAvailableQty: Long? = optionInsights
            .mapNotNull { it.availableQuantity }
            .let { qtys -> if (qtys.isEmpty()) null else qtys.sum() }
        val unitsSoldForTracked = trackedOptionTokens.mapNotNull { unitsSoldByToken[it] }
        val daysOfSupply = computeDaysOfSupply(
            availableQty = totalAvailableQty,
            unitsSold30d = unitsSoldForTracked.sumOf { it.unitsSold30d }.takeIf { unitsSoldForTracked.isNotEmpty() },
            unitsSold90d = unitsSoldForTracked.sumOf { it.unitsSold90d }.takeIf { unitsSoldForTracked.isNotEmpty() },
        )

        return SalesMetrics(
            unitsSold7d = allUnitsSold.sumOf { it.unitsSold7d }.takeIf { allUnitsSold.isNotEmpty() },
            unitsSold30d = totalUnitsSold30d.takeIf { allUnitsSold.isNotEmpty() },
            unitsSold90d = totalUnitsSold90d.takeIf { allUnitsSold.isNotEmpty() },
            gmv30d = allGmv.sumOf { it.last30DGmv }.takeIf { allGmv.isNotEmpty() }
                ?.toConvertedFaireMoney(brandCurrency, moneyChanger),
            gmv180d = allGmv.sumOf { it.last180DGmv }.takeIf { allGmv.isNotEmpty() }
                ?.toConvertedFaireMoney(brandCurrency, moneyChanger),
            daysOfSupply = daysOfSupply,
        )
    }

    private fun computeDaysOfSupply(
        availableQty: Long?,
        unitsSold30d: Long?,
        unitsSold90d: Long?,
    ): Double? {
        if (availableQty == null) return null
        val unitsSoldPerDay = max(
            (unitsSold30d ?: 0L) / 30.0,
            (unitsSold90d ?: 0L) / 90.0,
        )
        if (unitsSoldPerDay <= 0.0) return null
        return availableQty / unitsSoldPerDay
    }

    private fun Double.toConvertedFaireMoney(targetCurrency: CurrencyUnit, moneyChanger: MoneyChanger): FaireMoney {
        val usd = FaireMoney(
            amountCents = Math.round(this * CENTS_PER_DOLLAR),
            currency = USD_CURRENCY,
        )
        return if (targetCurrency.code == USD_CURRENCY) usd else moneyChanger.convert(usd, targetCurrency)
    }

    private fun buildAppliedThresholds(
        settings: Settings,
        effectiveLowStockDaysOfSupplyThreshold: Double,
    ): AppliedThresholds = AppliedThresholds(
        lowStockDaysOfSupplyThreshold = effectiveLowStockDaysOfSupplyThreshold,
        lowStockMinUnitsSold30d = settings.get(INVENTORY_SIGNAL_LOW_STOCK_MIN_UNITS_SOLD_30D),
        lowStockMinUnitsSold90d = settings.get(INVENTORY_SIGNAL_LOW_STOCK_MIN_UNITS_SOLD_90D),
        sellingFastMinUnitsSold30d = settings.get(INVENTORY_SIGNAL_SELLING_FAST_MIN_UNITS_SOLD_30D),
        sellingFastVelocityRatio = settings.get(INVENTORY_SIGNAL_SELLING_FAST_VELOCITY_RATIO),
    )

    private fun ProductOptionInventoryStatus.toProto(): InventoryStatus = when (this) {
        ProductOptionInventoryStatus.IN_STOCK -> InventoryStatus.IN_STOCK
        ProductOptionInventoryStatus.LOW_STOCK -> InventoryStatus.LOW_STOCK
        ProductOptionInventoryStatus.OUT_OF_STOCK -> InventoryStatus.OUT_OF_STOCK
    }

    private fun InventoryStatusDecision.toDemandSourceProto(): DemandSource = when (demandSource) {
        ForecastDemandSource.FORECAST -> DemandSource.FORECAST
        ForecastDemandSource.FALLBACK_FLAT -> DemandSource.PAST_SALES
        null -> DemandSource.NOT_CONSULTED
    }

    private fun ProductInventoryStatus.toProto(): InventoryStatus = when (this) {
        ProductInventoryStatus.IN_STOCK -> InventoryStatus.IN_STOCK
        ProductInventoryStatus.LOW_STOCK -> InventoryStatus.LOW_STOCK
        ProductInventoryStatus.OUT_OF_STOCK -> InventoryStatus.OUT_OF_STOCK
        ProductInventoryStatus.UNKNOWN -> InventoryStatus.INVENTORY_STATUS_UNKNOWN
    }
}
