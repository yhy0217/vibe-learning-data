package com.faire.catalogs.products.admin.service

import com.faire.api.ApiException.Companion.notFound
import com.faire.catalogs.inventory.api.OptionWeeklyDemandForecast
import com.faire.catalogs.inventory.api.ProductOptionInventoryQueryableFetcher
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_LOW_STOCK_DAYS_OF_SUPPLY_THRESHOLD
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.persistence.queries.CatalogProductOptionGmvQueries
import com.faire.catalogs.persistence.queries.ProductInventorySignalsQueries
import com.faire.catalogs.persistence.queries.ProductOptionInventorySignalsQueries
import com.faire.catalogs.persistence.queries.ProductOptionUnitsSoldQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.inventory_signals.service.OptionForecastLoader
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.money.MoneyChanger
import com.faire.persistence.Transactor
import com.faire.product.DefaultBrandPriceService
import com.faire.product.OwningBrandCache
import com.faire.product.ProductsCache
import com.faire.proto.admin.AdminProductInventoryInsightsResponse
import com.faire.proto.data.ProductOptionInventoryQuantities
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.INVENTORY)

@Singleton
internal class AdminProductInventoryInsightsReadService @Inject constructor(
    private val productsCache: ProductsCache,
    private val owningBrandCache: OwningBrandCache,
    private val transactor: Transactor,
    private val brandPriceDataLoader: DefaultBrandPriceService.DataLoader,
    private val inventoryFetcher: ProductOptionInventoryQueryableFetcher,
    private val moneyChanger: MoneyChanger,
    private val settings: Settings,
    private val forecastLoader: OptionForecastLoader,
    private val lowStockRuleEvaluator: AdminOptionLowStockRuleEvaluator,
) {

    /**
     * Builds admin2's inventory insights for one product: the stored signals, the past-sales
     * metrics, and the status the live rule gives today together with the forecast behind it.
     *
     * Forecasts are read before the read-only transaction opens, in the order the recompute jobs
     * use. A failed forecast read does not fail the page: every option is evaluated without a
     * forecast and the response sets `forecastReadFailed`.
     *
     * @throws com.faire.api.ApiException not found when the product does not exist.
     */
    fun fetch(productToken: Token<PRODUCT>): AdminProductInventoryInsightsResponse {
        val optionTokens = productsCache.getOptionTokensByProduct(setOf(productToken))[productToken]
            ?: throw notFound(entityToken = productToken, message = "Product not found")
        val brandToken = owningBrandCache.getOwningBrand(productToken)

        val brandCurrency = brandPriceDataLoader.getBrandShopCurrency(brandToken)
        val forecastsByToken = loadForecastsOrNull(productToken, optionTokens)

        return transactor.callPrimaryReadOnly { session ->
            val inventoryByToken: Map<Token<PRODUCT_OPTION>, ProductOptionInventoryQuantities> =
                if (optionTokens.isEmpty()) {
                    mapOf()
                } else {
                    inventoryFetcher.getForProductOptionTokens(session, brandToken, optionTokens)
                }

            val productSignal = ProductInventorySignalsQueries.findByTokenOrNull(session, productToken)
            val optionSignalsByToken = ProductOptionInventorySignalsQueries.findByTokens(session, optionTokens)
                .associateBy { it.token }
            val unitsSoldByToken = ProductOptionUnitsSoldQueries.findByTokens(session, optionTokens)
                .associateBy { it.token }
            val gmvByToken = CatalogProductOptionGmvQueries.findByTokens(session, optionTokens)
                .associateBy { it.productOptionToken }
            val brandLowStockLeadTimeDays = BrandQueries.findByTokenOrNull(session, brandToken)
                ?.lowStockLeadTimeDays
            val effectiveLowStockDaysOfSupplyThreshold: Double = brandLowStockLeadTimeDays?.toDouble()
                ?: settings.get(INVENTORY_SIGNAL_LOW_STOCK_DAYS_OF_SUPPLY_THRESHOLD)
            val lowStockRuleEvaluationsByToken = ProductQueries.findByTokenOrNull(session, productToken)
                ?.let { dbProduct ->
                    lowStockRuleEvaluator.evaluate(
                        session = session,
                        dbProduct = dbProduct,
                        forecastsByToken = forecastsByToken.orEmpty(),
                    )
                }
                .orEmpty()

            AdminProductInventoryInsightsAssembler.assemble(
                session = session,
                optionTokens = optionTokens,
                productToken = productToken,
                brandToken = brandToken,
                productSignal = productSignal,
                optionSignalsByToken = optionSignalsByToken,
                unitsSoldByToken = unitsSoldByToken,
                gmvByToken = gmvByToken,
                inventoryByToken = inventoryByToken,
                lowStockRuleEvaluationsByToken = lowStockRuleEvaluationsByToken,
                forecastReadFailed = forecastsByToken == null,
                brandCurrency = brandCurrency,
                moneyChanger = moneyChanger,
                settings = settings,
                effectiveLowStockDaysOfSupplyThreshold = effectiveLowStockDaysOfSupplyThreshold,
            )
        }
    }

    /** Null only when the read failed, so the caller can tell a failure from options without a forecast. */
    private fun loadForecastsOrNull(
        productToken: Token<PRODUCT>,
        optionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, OptionWeeklyDemandForecast?>? = try {
        forecastLoader.load(optionTokens)
    } catch (thrown: Exception) {
        logger.warn(
            throwable = thrown,
            message = "Failed to read demand forecasts for admin inventory insights",
            metadata = mapOf(LogMetadataKeys.PRODUCT_TOKEN to productToken.id),
        )
        null
    }
}
