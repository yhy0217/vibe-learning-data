package com.faire.catalogs.products.admin

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.inventory.api.ProductOptionInventoryStatus
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_FORECAST_DOS_ENABLED_260817
import com.faire.catalogs.persistence.entities.DbCatalogProductInventorySignals
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionGmv
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionInventorySignals
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionUnitsSold
import com.faire.catalogs.products.admin.service.AdminProductInventoryInsightsReadService
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.cache.ForWireCache
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.admin.AdminProductInventoryInsightsResponse.DemandSource
import com.faire.proto.admin.AdminProductInventoryInsightsResponse.ForecastMetrics
import com.faire.proto.admin.AdminProductInventoryInsightsResponse.InventoryStatus
import com.faire.proto.admin.AdminProductInventoryInsightsResponse.OptionInsight
import com.faire.settings.SettingsMutator
import com.faire.vendor.amazon.dynamodb.DynamoDBItem
import com.faire.vendor.amazon.dynamodb.DynamoDBKey
import com.faire.vendor.amazon.dynamodb.DynamoDBKeySchema
import com.faire.vendor.amazon.dynamodb.FaireDynamoDBClient
import com.faire.vendor.amazon.dynamodb.FakeFaireDynamoDBClient
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val AVAILABLE_UNITS = 20L
private const val UNITS_SOLD = 30L
private const val PAST_SALES_DAYS_OF_SUPPLY = 20.0
private const val FORECAST_TABLE_NAME = "shared.option_weekly_demand_forecast"
private const val FORECAST_PARTITION_KEY = "product_option_token"
private const val FORECAST_WEEK_COUNT = 20
private const val FORECAST_WEEKLY_UNITS = 70.0
private const val FORECAST_DAYS_OF_SUPPLY = 2.0
private const val FORECAST_MODEL_VERSION = "dos_weekly_v3"
private const val CURRENT_WEEK_START = "2026-10-26"
private const val FORECAST_READ_FAILURE_MESSAGE = "forecast read failed"
private val NOW = DateTime(2026, 10, 26, 12, 0, DateTimeZone.UTC)

/**
 * Makes the forecast read throw on demand while every other DynamoDB call behaves as usual.
 *
 * It delegates to the `@ForWireCache` client because that binding is built exactly like the default
 * one it replaces, including the check that fails DynamoDB calls inside a transaction. Keeping that
 * check means these tests also prove the forecast is read before the session opens.
 */
@Singleton
internal class ForecastReadFailingDynamoDBClient @Inject constructor(
    @ForWireCache private val delegate: FaireDynamoDBClient,
) : FaireDynamoDBClient by delegate {
    @Volatile
    var failForecastReads: Boolean = false

    override fun batchGetItemsParallel(
        tableName: String,
        keys: Collection<DynamoDBKey>,
        timeoutMs: Int,
    ): Map<DynamoDBKey, DynamoDBItem> {
        check(!failForecastReads || tableName != FORECAST_TABLE_NAME) { FORECAST_READ_FAILURE_MESSAGE }
        return delegate.batchGetItemsParallel(tableName, keys, timeoutMs)
    }
}

private object AdminProductInventoryInsightsReadServiceComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(
            Modules.override(TestCatalogsAppModule).with(
                object : KAbstractModule() {
                    override fun configure() {
                        bind<FaireDynamoDBClient>().to<ForecastReadFailingDynamoDBClient>()
                    }
                },
            ),
        )
    }
}

@MiskTest(startService = true)
@TagProductArea(ProductArea.INVENTORY)
internal class AdminProductInventoryInsightsReadServiceComponentTest {

    @MiskTestModule
    private val module = AdminProductInventoryInsightsReadServiceComponentTestModule

    @Inject
    private lateinit var dbInventorySignalsFactory: DbCatalogProductInventorySignals.Factory

    @Inject
    private lateinit var readService: AdminProductInventoryInsightsReadService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var faireDynamoDBClient: FakeFaireDynamoDBClient

    @Inject
    private lateinit var forecastReadFailingDynamoDBClient: ForecastReadFailingDynamoDBClient

    private lateinit var brand: BrandEvent
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var optionToken: Token<PRODUCT_OPTION>

    @BeforeEach
    fun setUp() {
        clock.setNow(NOW)
        forecastReadFailingDynamoDBClient.failForecastReads = false
        settingsMutator.writeSingleValue(INVENTORY_SIGNAL_FORECAST_DOS_ENABLED_260817, true)
        faireDynamoDBClient.createTable(FORECAST_TABLE_NAME, DynamoDBKeySchema(FORECAST_PARTITION_KEY))
        brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .setAvailableUnits(AVAILABLE_UNITS)
            .build(brand)
        productToken = product.token!!.toToken()
        optionToken = product.options.single().token!!.toToken()
    }

    @Test
    fun `returns INVENTORY_STATUS_UNKNOWN when no signals are persisted`() {
        val response = readService.fetch(productToken)

        assertThat(response.brandToken).isEqualTo(brand.token.id)
        val productInsight = requireNotNull(response.productInsight)
        assertThat(productInsight.productToken).isEqualTo(productToken.id)
        assertThat(productInsight.inventoryStatus).isEqualTo(InventoryStatus.INVENTORY_STATUS_UNKNOWN)
        assertThat(productInsight.isSellingFast).isFalse()
        assertThat(productInsight.optionInsights).hasSize(1)

        val optionInsight = productInsight.optionInsights.single()
        assertThat(optionInsight.optionToken).isEqualTo(optionToken.id)
        assertThat(optionInsight.inventoryStatus).isEqualTo(InventoryStatus.INVENTORY_STATUS_UNKNOWN)
        assertThat(optionInsight.availableQuantity).isEqualTo(20L)
        assertThat(optionInsight.salesMetrics).isNull()
    }

    @Test
    fun `returns persisted signals when option is LOW_STOCK and selling fast`() {
        transactor.callPrimary { session ->
            dbInventorySignalsFactory.create(
                session = session,
                productToken = productToken,
                inventoryStatus = ProductInventoryStatus.LOW_STOCK,
                isSellingFast = true,
            )
            session.save(
                DbCatalogProductOptionInventorySignals(
                    productOptionToken = optionToken,
                    inventoryStatus = ProductOptionInventoryStatus.LOW_STOCK,
                    isSellingFast = true,
                ),
            )
            session.save(
                DbCatalogProductOptionUnitsSold(
                    productOptionToken = optionToken,
                    unitsSold7d = 7L,
                    unitsSold30d = 30L,
                    unitsSold90d = 90L,
                ),
            )
            session.save(
                DbCatalogProductOptionGmv(
                    productOptionToken = optionToken,
                    last30DGmv = 100.0,
                    last180DGmv = 500.0,
                ),
            )
        }

        val response = readService.fetch(productToken)

        val productInsight = requireNotNull(response.productInsight)
        assertThat(productInsight.inventoryStatus).isEqualTo(InventoryStatus.LOW_STOCK)
        assertThat(productInsight.isSellingFast).isTrue()

        val optionInsight = productInsight.optionInsights.single()
        assertThat(optionInsight.inventoryStatus).isEqualTo(InventoryStatus.LOW_STOCK)
        assertThat(optionInsight.isSellingFast).isTrue()
        assertThat(optionInsight.availableQuantity).isEqualTo(20L)

        val salesMetrics = requireNotNull(optionInsight.salesMetrics)
        assertThat(salesMetrics.unitsSold7d).isEqualTo(7L)
        assertThat(salesMetrics.unitsSold30d).isEqualTo(30L)
        assertThat(salesMetrics.unitsSold90d).isEqualTo(90L)
        assertThat(salesMetrics.gmv30d?.currency).isEqualTo("USD")
        assertThat(salesMetrics.gmv30d?.amountCents).isEqualTo(10_000L)
        assertThat(salesMetrics.gmv180d?.amountCents).isEqualTo(50_000L)
        assertThat(salesMetrics.daysOfSupply).isNotNull()

        val thresholds = requireNotNull(response.appliedThresholds)
        assertThat(thresholds.lowStockDaysOfSupplyThreshold).isPositive()
        assertThat(thresholds.lowStockMinUnitsSold30d).isPositive()
        assertThat(thresholds.sellingFastVelocityRatio).isPositive()
    }

    @Test
    fun `cumulative sales metrics sum across options`() {
        val product = productBuilderProvider.get()
            .addProductOptionVariant("Size", "S")
            .addProductOptionVariant("Size", "M")
            .setAvailableUnits(10L)
            .build(brand)
        val pToken = product.token!!.toToken<PRODUCT>()
        val optTokens = product.options.map { it.token!!.toToken<PRODUCT_OPTION>() }
        require(optTokens.size == 2) { "need 2 options" }

        transactor.callPrimary { session ->
            session.save(
                DbCatalogProductOptionUnitsSold(
                    productOptionToken = optTokens[0],
                    unitsSold7d = 5L,
                    unitsSold30d = 20L,
                    unitsSold90d = 60L,
                ),
            )
            session.save(
                DbCatalogProductOptionUnitsSold(
                    productOptionToken = optTokens[1],
                    unitsSold7d = 3L,
                    unitsSold30d = 10L,
                    unitsSold90d = 30L,
                ),
            )
        }

        val response = readService.fetch(pToken)

        val cumulative = requireNotNull(response.productInsight?.cumulativeSalesMetrics)
        assertThat(cumulative.unitsSold7d).isEqualTo(8L)
        assertThat(cumulative.unitsSold30d).isEqualTo(30L)
        assertThat(cumulative.unitsSold90d).isEqualTo(90L)
    }

    @Test
    fun `an option whose forecast has an open week is decided by the forecast`() {
        seedUnitsSold(optionToken)
        seedForecast(optionToken)

        val productInsight = requireNotNull(readService.fetch(productToken).productInsight)

        assertThat(productInsight.forecastReadFailed).isFalse()
        val optionInsight = productInsight.optionInsights.single()
        assertThat(optionInsight.forecastMetrics).isEqualTo(
            ForecastMetrics(
                asOfWeek = CURRENT_WEEK_START,
                modelVersion = FORECAST_MODEL_VERSION,
                firstWeekStart = CURRENT_WEEK_START,
                weeklyUnits = List(FORECAST_WEEK_COUNT) { FORECAST_WEEKLY_UNITS },
                daysOfSupply = FORECAST_DAYS_OF_SUPPLY,
                stockoutWeekStart = CURRENT_WEEK_START,
            ),
        )
        assertThat(optionInsight.demandSource).isEqualTo(DemandSource.FORECAST)
        assertThat(optionInsight.currentRuleInventoryStatus).isEqualTo(InventoryStatus.LOW_STOCK)
        assertThat(optionInsight.inventoryStatus).isEqualTo(InventoryStatus.INVENTORY_STATUS_UNKNOWN)
        assertThat(optionInsight.salesMetrics?.daysOfSupply).isEqualTo(PAST_SALES_DAYS_OF_SUPPLY)
    }

    @Test
    fun `an option without a forecast is decided by past sales`() {
        seedUnitsSold(optionToken)

        val response = readService.fetch(productToken)

        val optionInsight = response.productInsight!!.optionInsights.single()
        assertThat(optionInsight.forecastMetrics).isNull()
        assertThat(optionInsight.demandSource).isEqualTo(DemandSource.PAST_SALES)
        assertThat(optionInsight.currentRuleInventoryStatus).isEqualTo(InventoryStatus.IN_STOCK)
        assertThat(response.productInsight!!.forecastReadFailed).isFalse()
    }

    @Test
    fun `an untracked option is settled without consulting demand`() {
        val untrackedProduct = productBuilderProvider.get().build(brand)
        val untrackedOptionToken = untrackedProduct.options.single().token!!.toToken<PRODUCT_OPTION>()
        seedUnitsSold(untrackedOptionToken)
        seedForecast(untrackedOptionToken)

        val optionInsight = readService.fetch(untrackedProduct.token!!.toToken())
            .productInsight!!.optionInsights.single()

        assertThat(optionInsight.demandSource).isEqualTo(DemandSource.NOT_CONSULTED)
        assertThat(optionInsight.currentRuleInventoryStatus).isEqualTo(InventoryStatus.IN_STOCK)
        with(requireNotNull(optionInsight.forecastMetrics)) {
            assertThat(weeklyUnits).hasSize(FORECAST_WEEK_COUNT)
            assertThat(daysOfSupply).isNull()
            assertThat(stockoutWeekStart).isNull()
        }
    }

    @Test
    fun `a stored forecast is ignored when the killswitch is off`() {
        seedUnitsSold(optionToken)
        seedForecast(optionToken)
        settingsMutator.writeSingleValue(INVENTORY_SIGNAL_FORECAST_DOS_ENABLED_260817, false)

        val optionInsight = fetchSingleOptionInsight()

        assertThat(optionInsight.forecastMetrics).isNull()
        assertThat(optionInsight.demandSource).isEqualTo(DemandSource.PAST_SALES)
        assertThat(optionInsight.currentRuleInventoryStatus).isEqualTo(InventoryStatus.IN_STOCK)
    }

    @Test
    fun `a failed forecast read still returns the sales data and flags the failure`() {
        seedUnitsSold(optionToken)
        seedGmv(optionToken)
        seedForecast(optionToken)
        forecastReadFailingDynamoDBClient.failForecastReads = true

        val response = readService.fetch(productToken)

        val productInsight = requireNotNull(response.productInsight)
        assertThat(productInsight.forecastReadFailed).isTrue()
        val optionInsight = productInsight.optionInsights.single()
        assertThat(optionInsight.availableQuantity).isEqualTo(AVAILABLE_UNITS)
        with(requireNotNull(optionInsight.salesMetrics)) {
            assertThat(unitsSold7d).isEqualTo(UNITS_SOLD)
            assertThat(unitsSold30d).isEqualTo(UNITS_SOLD)
            assertThat(unitsSold90d).isEqualTo(UNITS_SOLD)
            assertThat(gmv30d?.amountCents).isEqualTo(10_000L)
            assertThat(gmv180d?.amountCents).isEqualTo(50_000L)
            assertThat(daysOfSupply).isEqualTo(PAST_SALES_DAYS_OF_SUPPLY)
        }
        assertThat(productInsight.cumulativeSalesMetrics?.unitsSold30d).isEqualTo(UNITS_SOLD)
        assertThat(response.appliedThresholds).isNotNull()
        assertThat(optionInsight.forecastMetrics).isNull()
        assertThat(optionInsight.demandSource).isEqualTo(DemandSource.PAST_SALES)
        assertThat(TestErrorAppender.takeEntries().map { it.throwable?.message })
            .isNotEmpty()
            .containsOnly(FORECAST_READ_FAILURE_MESSAGE)
    }

    private fun fetchSingleOptionInsight(): OptionInsight =
        readService.fetch(productToken).productInsight!!.optionInsights.single()

    private fun seedUnitsSold(optionToken: Token<PRODUCT_OPTION>) {
        transactor.callPrimary { session ->
            session.save(
                DbCatalogProductOptionUnitsSold(
                    productOptionToken = optionToken,
                    unitsSold7d = UNITS_SOLD,
                    unitsSold30d = UNITS_SOLD,
                    unitsSold90d = UNITS_SOLD,
                ),
            )
        }
    }

    private fun seedGmv(optionToken: Token<PRODUCT_OPTION>) {
        transactor.callPrimary { session ->
            session.save(
                DbCatalogProductOptionGmv(
                    productOptionToken = optionToken,
                    last30DGmv = 100.0,
                    last180DGmv = 500.0,
                ),
            )
        }
    }

    private fun seedForecast(optionToken: Token<PRODUCT_OPTION>) {
        faireDynamoDBClient.putItem(
            tableName = FORECAST_TABLE_NAME,
            key = DynamoDBKey(FORECAST_PARTITION_KEY to optionToken.id),
            attributes = mapOf(
                "week_start" to CURRENT_WEEK_START,
                "weekly_forecast_units" to List(FORECAST_WEEK_COUNT) { FORECAST_WEEKLY_UNITS }
                    .joinToString(prefix = "[", postfix = "]"),
                "as_of_week" to CURRENT_WEEK_START,
                "model_version" to FORECAST_MODEL_VERSION,
            ),
        )
    }
}
