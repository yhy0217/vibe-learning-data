package com.faire.catalogs.products.inventory_signals

import com.faire.api.isIllegalStateException
import com.faire.catalogs.products.inventory_signals.service.OptionWeeklyDemandForecastCodec
import com.faire.catalogs.products.inventory_signals.service.OptionWeeklyDemandForecastDynamoBackedDataProvider
import com.faire.catalogs.products.inventory_signals.service.OptionWeeklyDemandForecastPayload
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.cache.FakeCaffeineProvider
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.metrics.FakeMetricsClient
import com.faire.vendor.amazon.dynamodb.DynamoDBItem
import com.faire.vendor.amazon.dynamodb.DynamoDBKey
import com.faire.vendor.amazon.dynamodb.DynamoDBKeySchema
import com.faire.vendor.amazon.dynamodb.FaireDynamoDBClient
import com.faire.vendor.amazon.dynamodb.FakeFaireDynamoDBClient
import com.google.gson.Gson
import com.google.inject.TypeLiteral
import io.opentracing.noop.NoopTracerFactory
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.LocalDate

private const val TABLE_NAME = "shared.option_weekly_demand_forecast"
private const val READ_FAILURE_MESSAGE = "dynamo read failed"
private val TABLE_SCHEMA = DynamoDBKeySchema("product_option_token")

@TagProductArea(ProductArea.INVENTORY)
internal class OptionWeeklyDemandForecastDynamoBackedDataProviderTest {
    private val gson = Gson()
    private val codec = OptionWeeklyDemandForecastCodec(gson, TestClock())
    private val productOptionToken = Token.generate<PRODUCT_OPTION>()
    private val weekStart = LocalDate.parse("2026-01-05")
    private val units = (1..20).map { it.toDouble() }

    @Test
    fun `round-trips a valid forecast through cache serialization`() {
        val dynamo = dynamoWithTable()
        dynamo.putForecast(productOptionToken, weeklyForecastUnitsJson = gson.toJson(units))
        val provider = wiredProvider(dynamo)

        val forecast = provider.getForecasts(listOf(productOptionToken)).getValue(productOptionToken)!!

        with(forecast) {
            assertThat(firstWeekStart).isEqualTo(weekStart)
            assertThat(weeklyUnits).isEqualTo(units)
            assertThat(asOfWeek).isEqualTo(weekStart)
            assertThat(modelVersion).isEqualTo("v1")
        }
    }

    @Test
    fun `returns null rather than an empty payload when no row exists`() {
        val provider = wiredProvider(dynamoWithTable())

        assertThat(provider.getForecasts(listOf(productOptionToken))).isEqualTo(mapOf(productOptionToken to null))
    }

    @Test
    fun `getForecasts returns the stored forecast and null for an option without a row`() {
        val missingToken = Token.generate<PRODUCT_OPTION>()
        val dynamo = dynamoWithTable()
        dynamo.putForecast(productOptionToken, weeklyForecastUnitsJson = gson.toJson(units))
        val provider = wiredProvider(dynamo)

        val forecasts = provider.getForecasts(listOf(productOptionToken, missingToken))

        with(forecasts) {
            assertThat(this).containsOnlyKeys(productOptionToken, missingToken)
            assertThat(getValue(productOptionToken)!!.weeklyUnits).isEqualTo(units)
            assertThat(getValue(missingToken)).isNull()
        }
    }

    @Test
    fun `getForecasts throws when the DynamoDB read fails`() {
        val provider = wiredProvider(FailingDynamoDBClient(dynamoWithTable()))

        assertThatThrownBy { provider.getForecasts(listOf(productOptionToken)) }
            .isIllegalStateException(READ_FAILURE_MESSAGE)
    }

    @Test
    fun `malformed json for one option does not drop a valid sibling row`() {
        val validToken = Token.generate<PRODUCT_OPTION>()
        val invalidToken = Token.generate<PRODUCT_OPTION>()
        val dynamo = dynamoWithTable()
        dynamo.putForecast(validToken, weeklyForecastUnitsJson = gson.toJson(units))
        dynamo.putForecast(invalidToken, weeklyForecastUnitsJson = "not-json")
        val provider = wiredProvider(dynamo)

        val payloads = provider.get(listOf(validToken, invalidToken))

        assertThat(codec.toForecast(payloads.getValue(validToken)!!)).isNotNull()
        assertThat(codec.toForecast(payloads.getValue(invalidToken)!!)).isNull()
    }

    private fun dynamoWithTable(): FakeFaireDynamoDBClient {
        return FakeFaireDynamoDBClient().apply { createTable(TABLE_NAME, TABLE_SCHEMA) }
    }

    private fun FakeFaireDynamoDBClient.putForecast(
        productOptionToken: Token<PRODUCT_OPTION>,
        weeklyForecastUnitsJson: String,
    ) {
        putItem(
            tableName = TABLE_NAME,
            key = DynamoDBKey("product_option_token" to productOptionToken.id),
            attributes = mapOf(
                "week_start" to weekStart.toString(),
                "weekly_forecast_units" to weeklyForecastUnitsJson,
                "as_of_week" to weekStart.toString(),
                "model_version" to "v1",
            ),
        )
    }

    private fun wiredProvider(dynamo: FaireDynamoDBClient): OptionWeeklyDemandForecastDynamoBackedDataProvider {
        return TestableProvider(codec).apply { wire(dynamo) }
    }

    private class FailingDynamoDBClient(
        delegate: FaireDynamoDBClient,
    ) : FaireDynamoDBClient by delegate {
        override fun batchGetItemsParallel(
            tableName: String,
            keys: Collection<DynamoDBKey>,
            timeoutMs: Int,
        ): Map<DynamoDBKey, DynamoDBItem> = error(READ_FAILURE_MESSAGE)
    }

    private class TestableProvider(
        codec: OptionWeeklyDemandForecastCodec,
    ) : OptionWeeklyDemandForecastDynamoBackedDataProvider(codec) {
        fun wire(client: FaireDynamoDBClient) {
            dynamoDBClient = client
            env = FakeEnv()
            metricsClient = FakeMetricsClient()
            tracer = NoopTracerFactory.create()
            caffeineProvider = FakeCaffeineProvider()
            keyTypeLiteral = object : TypeLiteral<Token<PRODUCT_OPTION>>() {}
            valueTypeLiteral = object : TypeLiteral<OptionWeeklyDemandForecastPayload>() {}
        }
    }
}
