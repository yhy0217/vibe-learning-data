package com.faire.catalogs.products.inventory_signals

import com.faire.catalogs.products.inventory_signals.metrics.ForecastAsOfAgeMetric
import com.faire.catalogs.products.inventory_signals.metrics.ForecastAsOfAgeMetric.ModelVersionClass
import com.faire.catalogs.products.inventory_signals.metrics.OptionWeeklyDemandForecastDecodeMetric
import com.faire.catalogs.products.inventory_signals.metrics.OptionWeeklyDemandForecastDecodeMetric.Labels
import com.faire.catalogs.products.inventory_signals.metrics.OptionWeeklyDemandForecastDecodeMetric.Outcome
import com.faire.catalogs.products.inventory_signals.service.OptionWeeklyDemandForecastCodec
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toDateTime
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.time.TestClock
import com.faire.vendor.amazon.dynamodb.DynamoDBItem
import com.faire.vendor.amazon.dynamodb.DynamoDBKey
import com.google.gson.Gson
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.time.Instant
import java.time.LocalDate

private val READ_AT = Instant.parse("2026-01-15T00:00:00Z")

@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.INVENTORY)
internal class OptionWeeklyDemandForecastCodecTest {
    private val gson = Gson()
    private val clock = TestClock(READ_AT.toDateTime())
    private val codec = OptionWeeklyDemandForecastCodec(gson, clock)
    private val productOptionToken = Token.generate<PRODUCT_OPTION>()
    private val weekStart = LocalDate.parse("2026-01-05")
    private val units = (1..20).map { it.toDouble() }

    @Test
    fun `maps a dynamo item onto an anchored weekly series`() {
        val forecast = decode(forecastItem())!!

        with(forecast) {
            assertThat(firstWeekStart).isEqualTo(weekStart)
            assertThat(weeklyUnits).isEqualTo(units)
            assertThat(asOfWeek).isEqualTo(weekStart)
            assertThat(modelVersion).isEqualTo("v1")
        }
    }

    @Test
    fun `anchors the series so that week i starts seven times i days after the first week`() {
        val forecast = decode(forecastItem())!!

        val weekStarts = forecast.weeklyUnits.indices.map { forecast.firstWeekStart.plusWeeks(it.toLong()) }

        assertThat(weekStarts.first()).isEqualTo(weekStart)
        assertThat(weekStarts.last()).isEqualTo(weekStart.plusDays(133))
        assertThat(weekStarts).isEqualTo((0 until 20).map { weekStart.plusDays(7L * it) })
    }

    @Test
    fun `counts a row that satisfies the contract so rejections have a denominator`() {
        decode(forecastItem())

        assertOutcomeCount(Outcome.DECODED, 1)
        assertAsOfAge(ageDays = 10, modelVersionClass = ModelVersionClass.PRODUCTION)
    }

    @Test
    fun `records as_of_week age in days for a mock model version separately from production`() {
        decode(forecastItem(modelVersion = ForecastAsOfAgeMetric.MOCK_MODEL_VERSION))

        assertAsOfAge(ageDays = 10, modelVersionClass = ModelVersionClass.MOCK)
    }

    @Test
    fun `records as_of_week age with ABSENT when model_version is null`() {
        decode(forecastItem(modelVersion = null))

        assertAsOfAge(ageDays = 10, modelVersionClass = ModelVersionClass.ABSENT)
    }

    @Test
    fun `does not count an option with no forecast row as a contract violation`() {
        val noRow = DynamoDBItem.generateItem(
            key = DynamoDBKey("product_option_token" to productOptionToken.id),
            attributes = mapOf(),
        )

        assertThat(decode(noRow)).isNull()
        assertThatMetric(OptionWeeklyDemandForecastDecodeMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `returns null when week_start is missing`() {
        assertThat(decode(forecastItem(weekStart = null))).isNull()

        assertOutcomeCount(Outcome.MISSING_WEEK_START, 1)
    }

    @Test
    fun `returns null when week_start is unparseable`() {
        assertThat(decode(forecastItem(weekStart = "not-a-date"))).isNull()

        assertOutcomeCount(Outcome.MALFORMED_WEEK_START, 1)
    }

    @Test
    fun `returns null when week_start is not ISO-8601 yyyy-MM-dd`() {
        assertThat(decode(forecastItem(weekStart = "01/05/2026"))).isNull()
        assertThat(decode(forecastItem(weekStart = "05-01-2026"))).isNull()
        assertThat(decode(forecastItem(weekStart = "2026-01-05T00:00:00"))).isNull()

        assertOutcomeCount(Outcome.MALFORMED_WEEK_START, 3)
    }

    @Test
    fun `returns null when week_start is not a Monday`() {
        assertThat(decode(forecastItem(weekStart = "2026-01-06", asOfWeek = "2026-01-06"))).isNull()

        assertOutcomeCount(Outcome.WEEK_START_NOT_MONDAY, 1)
    }

    @Test
    fun `returns null when as_of_week is missing`() {
        assertThat(decode(forecastItem(asOfWeek = null))).isNull()

        assertOutcomeCount(Outcome.MISSING_AS_OF_WEEK, 1)
    }

    @Test
    fun `returns null when as_of_week is unparseable`() {
        assertThat(decode(forecastItem(asOfWeek = "not-a-date"))).isNull()

        assertOutcomeCount(Outcome.MALFORMED_AS_OF_WEEK, 1)
    }

    @Test
    fun `returns null when a weekly unit is null`() {
        val unitsWithNull = units.mapIndexed { index, value -> if (index == 1) null else value }

        assertThat(decode(forecastItem(weeklyForecastUnitsJson = gson.toJson(unitsWithNull)))).isNull()

        assertOutcomeCount(Outcome.NULL_WEEKLY_UNIT, 1)
    }

    @Test
    fun `accepts a 16 week series`() {
        val sixteenWeeks = units.take(16)

        val forecast = decode(forecastItem(weeklyForecastUnitsJson = gson.toJson(sixteenWeeks)))!!

        assertThat(forecast.weeklyUnits).isEqualTo(sixteenWeeks)
        assertOutcomeCount(Outcome.DECODED, 1)
    }

    @Test
    fun `accepts a 20 week series`() {
        val forecast = decode(forecastItem(weeklyForecastUnitsJson = gson.toJson(units)))!!

        assertThat(forecast.weeklyUnits).hasSize(20)
        assertOutcomeCount(Outcome.DECODED, 1)
    }

    @Test
    fun `returns null when the weekly units list has fewer than 16 or more than 20 elements`() {
        assertThat(decode(forecastItem(weeklyForecastUnitsJson = gson.toJson(listOf<Double>())))).isNull()
        assertThat(decode(forecastItem(weeklyForecastUnitsJson = gson.toJson(units.take(15))))).isNull()
        assertThat(decode(forecastItem(weeklyForecastUnitsJson = gson.toJson(units + 21.0)))).isNull()
        assertThat(decode(forecastItem(weeklyForecastUnitsJson = gson.toJson(units + null)))).isNull()

        assertOutcomeCount(Outcome.WRONG_WEEK_COUNT, 4)
    }

    @Test
    fun `returns null without throwing when weekly_forecast_units json is malformed`() {
        val item = forecastItem(weeklyForecastUnitsJson = "not-json")

        assertThatCode { codec.decodeDynamoItem(item) }.doesNotThrowAnyException()
        assertThat(decode(item)).isNull()

        assertOutcomeCount(Outcome.MALFORMED_UNITS_JSON, 2)
    }

    @Test
    fun `encodes a payload back to the ISO-8601 columns it was decoded from`() {
        val attributes = codec.encodeDynamoAttributes(codec.decodeDynamoItem(forecastItem()))

        assertThat(attributes).isEqualTo(
            mapOf(
                "week_start" to "2026-01-05",
                "weekly_forecast_units" to gson.toJson(units),
                "as_of_week" to "2026-01-05",
                "model_version" to "v1",
            ),
        )
    }

    @Test
    fun `encodes an absent forecast without week columns`() {
        val attributes = codec.encodeDynamoAttributes(codec.decodeDynamoItem(forecastItem(weekStart = null)))

        assertThat(attributes).isEqualTo(mapOf("weekly_forecast_units" to "[]"))
    }

    private fun assertOutcomeCount(outcome: Outcome, count: Int) {
        assertThatMetric(OptionWeeklyDemandForecastDecodeMetric)
            .withLabels(Labels.OUTCOME withValue outcome)
            .hasCountOf(count)
            .recordedNoOtherMetrics()
    }

    private fun assertAsOfAge(ageDays: Long, modelVersionClass: ModelVersionClass) {
        assertThatMetric(ForecastAsOfAgeMetric)
            .withLabels(ForecastAsOfAgeMetric.Labels.MODEL_VERSION_CLASS withValue modelVersionClass)
            .hasMinValueOf(ageDays)
            .hasMaxValueOf(ageDays)
            .recordedNoOtherMetrics()
    }

    private fun decode(item: DynamoDBItem) = codec.toForecast(codec.decodeDynamoItem(item))

    private fun forecastItem(
        weeklyForecastUnitsJson: String = gson.toJson(units),
        weekStart: String? = this.weekStart.toString(),
        asOfWeek: String? = this.weekStart.toString(),
        modelVersion: String? = "v1",
    ): DynamoDBItem {
        return DynamoDBItem.generateItem(
            key = DynamoDBKey("product_option_token" to productOptionToken.id),
            attributes = buildMap {
                if (weekStart != null) {
                    put("week_start", weekStart)
                }
                put("weekly_forecast_units", weeklyForecastUnitsJson)
                if (asOfWeek != null) {
                    put("as_of_week", asOfWeek)
                }
                if (modelVersion != null) {
                    put("model_version", modelVersion)
                }
            },
        )
    }
}
