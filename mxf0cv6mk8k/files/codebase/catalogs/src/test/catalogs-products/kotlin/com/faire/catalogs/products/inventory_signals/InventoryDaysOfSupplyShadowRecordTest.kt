package com.faire.catalogs.products.inventory_signals

import com.faire.catalogs.inventory.api.OptionWeeklyDemandForecast
import com.faire.catalogs.inventory.api.ProductOptionInventoryStatus
import com.faire.catalogs.inventory.signals.service.ForecastDaysOfSupplyResult
import com.faire.catalogs.inventory.signals.service.ForecastDemandSource
import com.faire.catalogs.inventory.signals.service.InventorySignalComputationService.OptionInventorySignalInputs
import com.faire.catalogs.products.inventory_signals.service.InventoryDaysOfSupplyShadowRecord
import com.faire.catalogs.products.inventory_signals.service.OptionInventorySignalRecomputer
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.registerTypeAdapter
import com.faire.common.toToken
import com.faire.core.env.Env.Companion.PRERELEASE
import com.faire.core.env.Env.Companion.PRODUCTION
import com.faire.core.env.FakeEnv
import com.faire.core.gson.adapters.InstantISO8601TypeAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.products.inventory.InventoryQuantity
import com.faire.vendor.amazon.DeliveryStreamName
import com.faire.vendor.amazon.KinesisFirehoseClient
import com.faire.vendor.amazon.KinesisFirehoseClient.Companion.INVENTORY_DAYS_OF_SUPPLY_SHADOW_STREAM_NAME
import com.faire.vendor.amazon.KinesisFirehoseClient.Companion.PRERELEASE_INVENTORY_DAYS_OF_SUPPLY_SHADOW_STREAM_NAME
import com.google.gson.FieldNamingPolicy
import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate

/**
 * The columns declared in platform-configs
 * `custom_snowpipes/inventory_daysofsupply_shadow.json`. The pipe reads each one by literal
 * JSON path, so a key that drifts from this list lands its column NULL rather than failing.
 */
private val SNOWPIPE_COLUMNS = listOf(
    "computed_at",
    "product_option_token",
    "product_token",
    "available_units",
    "low_stock_lead_time_days",
    "existing_daily_velocity",
    "existing_days_of_supply",
    "existing_status",
    "forecast_days_of_supply",
    "forecast_status",
    "stockout_week_start",
    "demand_source",
    "forecast_as_of_week",
    "forecast_model_version",
)

private val TRAILING_SNOWPIPE_COLUMNS = listOf("existing_daily_velocity", "existing_days_of_supply")

private val COMPUTED_AT = Instant.parse("2026-09-08T22:00:00Z")
private const val PRODUCT_OPTION_TOKEN = "po_token"
private const val PRODUCT_TOKEN = "p_token"
private const val AS_OF_WEEK = "2026-09-07"
private const val STOCKOUT_WEEK_START = "2026-09-21"
private const val AVAILABLE_UNITS = 180L
private const val LOW_STOCK_LEAD_TIME_DAYS = 14
private val EXISTING_STATUS = ProductOptionInventoryStatus.IN_STOCK
private const val FORECAST_DAYS_OF_SUPPLY = 11.5
private val FORECAST_STATUS = ProductOptionInventoryStatus.LOW_STOCK
private val DEMAND_SOURCE = ForecastDemandSource.FORECAST
private const val FORECAST_MODEL_VERSION = "dos_weekly_v3"

@TagProductArea(ProductArea.INVENTORY)
internal class InventoryDaysOfSupplyShadowRecordTest {
    private val firehoseGson = GsonBuilder()
        .setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
        .registerTypeAdapter(InstantISO8601TypeAdapter())
        .create()

    @Test
    fun `serializes one snake_case key per snowpipe column except the trailing-sales ones`() {
        val json = parse(fullyPopulatedRecord())

        assertThat(json.keySet()).containsExactlyInAnyOrderElementsOf(SNOWPIPE_COLUMNS - TRAILING_SNOWPIPE_COLUMNS)
    }

    @Test
    fun `writes each measure and status under its snowpipe column`() {
        val json = parse(fullyPopulatedRecord())

        with(json) {
            assertThat(get("available_units").asLong).isEqualTo(AVAILABLE_UNITS)
            assertThat(get("low_stock_lead_time_days").asInt).isEqualTo(LOW_STOCK_LEAD_TIME_DAYS)
            assertThat(get("existing_status").asString).isEqualTo("IN_STOCK")
            assertThat(get("forecast_days_of_supply").asDouble).isEqualTo(FORECAST_DAYS_OF_SUPPLY)
            assertThat(get("forecast_status").asString).isEqualTo("LOW_STOCK")
            assertThat(get("demand_source").asString).isEqualTo("FORECAST")
            assertThat(get("forecast_model_version").asString).isEqualTo(FORECAST_MODEL_VERSION)
        }
    }

    @Test
    fun `emits tokens and dates as json strings rather than objects`() {
        val json = parse(fullyPopulatedRecord())

        with(json) {
            assertThat(get("product_option_token").asJsonPrimitive.isString).isTrue()
            assertThat(get("product_option_token").asString).isEqualTo(PRODUCT_OPTION_TOKEN)
            assertThat(get("product_token").asJsonPrimitive.isString).isTrue()
            assertThat(get("product_token").asString).isEqualTo(PRODUCT_TOKEN)
            assertThat(get("stockout_week_start").asJsonPrimitive.isString).isTrue()
            assertThat(get("stockout_week_start").asString).isEqualTo(STOCKOUT_WEEK_START)
            assertThat(get("forecast_as_of_week").asJsonPrimitive.isString).isTrue()
            assertThat(get("forecast_as_of_week").asString).isEqualTo(AS_OF_WEEK)
            assertThat(get("computed_at").asJsonPrimitive.isString).isTrue()
            assertThat(get("computed_at").asString).isEqualTo(COMPUTED_AT.toString())
        }
    }

    @Test
    fun `omits optional fields instead of emitting the string null`() {
        val serialized = firehoseGson.toJson(recordWithNulls())

        with(JsonParser.parseString(serialized).asJsonObject) {
            assertThat(has("available_units")).isFalse()
            assertThat(has("forecast_days_of_supply")).isFalse()
            assertThat(has("forecast_status")).isFalse()
            assertThat(has("stockout_week_start")).isFalse()
            assertThat(has("forecast_as_of_week")).isFalse()
            assertThat(has("forecast_model_version")).isFalse()
        }
        assertThat(serialized).doesNotContain("\"null\"")
    }

    @Test
    fun `resolves the delivery stream in prerelease and production`() {
        val deliveryStreamName = DeliveryStreamName.withProduction(INVENTORY_DAYS_OF_SUPPLY_SHADOW_STREAM_NAME)
        val env = FakeEnv()

        env.of(PRERELEASE) {
            assertThat(deliveryStreamName.getDeliveryStreamName(env))
                .isEqualTo(PRERELEASE_INVENTORY_DAYS_OF_SUPPLY_SHADOW_STREAM_NAME)
        }
        env.of(PRODUCTION) {
            assertThat(deliveryStreamName.getDeliveryStreamName(env))
                .isEqualTo(INVENTORY_DAYS_OF_SUPPLY_SHADOW_STREAM_NAME)
        }

        assertThat(KinesisFirehoseClient.streamNamesEnabledOnPrerelease)
            .contains(PRERELEASE_INVENTORY_DAYS_OF_SUPPLY_SHADOW_STREAM_NAME)
    }

    @Test
    fun `from converts tokens and dates to the wire strings`() {
        val record = InventoryDaysOfSupplyShadowRecord.from(
            computedAt = COMPUTED_AT,
            recomputed = recomputed(
                demandSource = ForecastDemandSource.FORECAST,
                forecastResult = ForecastDaysOfSupplyResult(
                    daysOfSupply = FORECAST_DAYS_OF_SUPPLY,
                    stockoutWeekStart = LocalDate.parse(STOCKOUT_WEEK_START),
                ),
                forecast = forecast(),
            ),
            availableUnits = AVAILABLE_UNITS,
            demandSource = DEMAND_SOURCE,
        )

        assertThat(record).isEqualTo(fullyPopulatedRecord())
    }

    @Test
    fun `from leaves the week and lineage columns null when no forecast was read`() {
        val record = InventoryDaysOfSupplyShadowRecord.from(
            computedAt = COMPUTED_AT,
            recomputed = recomputed(demandSource = ForecastDemandSource.FALLBACK_FLAT, forecastResult = null, forecast = null),
            availableUnits = AVAILABLE_UNITS,
            demandSource = ForecastDemandSource.FALLBACK_FLAT,
        )

        with(record) {
            assertThat(forecastDaysOfSupply).isNull()
            assertThat(forecastStatus).isNull()
            assertThat(stockoutWeekStart).isNull()
            assertThat(forecastAsOfWeek).isNull()
            assertThat(forecastModelVersion).isNull()
            assertThat(demandSource).isEqualTo(ForecastDemandSource.FALLBACK_FLAT)
        }
    }

    private fun recomputed(
        demandSource: ForecastDemandSource,
        forecastResult: ForecastDaysOfSupplyResult?,
        forecast: OptionWeeklyDemandForecast?,
    ): OptionInventorySignalRecomputer.RecomputedSignal = OptionInventorySignalRecomputer.RecomputedSignal(
        productOptionToken = PRODUCT_OPTION_TOKEN.toToken<PRODUCT_OPTION>(),
        productToken = PRODUCT_TOKEN.toToken<PRODUCT>(),
        inputs = OptionInventorySignalInputs(
            availableQuantity = InventoryQuantity.Quantity.get(AVAILABLE_UNITS),
            unitsSold7d = 0,
            unitsSold30d = 0,
            unitsSold90d = 0,
            backorderedUntilDate = null,
            isOrderable = true,
            allowSalesWhenOutOfStock = false,
        ),
        lowStockLeadTimeDays = LOW_STOCK_LEAD_TIME_DAYS,
        inventoryStatus = EXISTING_STATUS,
        isSellingFast = false,
        changed = true,
        demandSource = demandSource,
        forecastResult = forecastResult,
        forecast = forecast,
    )

    private fun forecast(): OptionWeeklyDemandForecast {
        return OptionWeeklyDemandForecast(
            firstWeekStart = LocalDate.parse(AS_OF_WEEK),
            weeklyUnits = listOf(FORECAST_DAYS_OF_SUPPLY),
            asOfWeek = LocalDate.parse(AS_OF_WEEK),
            modelVersion = FORECAST_MODEL_VERSION,
        )
    }

    private fun parse(record: InventoryDaysOfSupplyShadowRecord): JsonObject {
        return JsonParser.parseString(firehoseGson.toJson(record)).asJsonObject
    }

    private fun recordWithNulls(): InventoryDaysOfSupplyShadowRecord {
        return InventoryDaysOfSupplyShadowRecord(
            computedAt = COMPUTED_AT,
            productOptionToken = PRODUCT_OPTION_TOKEN,
            productToken = PRODUCT_TOKEN,
            availableUnits = null,
            lowStockLeadTimeDays = LOW_STOCK_LEAD_TIME_DAYS,
            existingStatus = EXISTING_STATUS,
            forecastDaysOfSupply = null,
            forecastStatus = null,
            stockoutWeekStart = null,
            demandSource = DEMAND_SOURCE,
            forecastAsOfWeek = null,
            forecastModelVersion = null,
        )
    }

    private fun fullyPopulatedRecord(): InventoryDaysOfSupplyShadowRecord {
        return recordWithNulls().copy(
            availableUnits = AVAILABLE_UNITS,
            forecastDaysOfSupply = FORECAST_DAYS_OF_SUPPLY,
            forecastStatus = FORECAST_STATUS,
            stockoutWeekStart = STOCKOUT_WEEK_START,
            forecastAsOfWeek = AS_OF_WEEK,
            forecastModelVersion = FORECAST_MODEL_VERSION,
        )
    }
}
