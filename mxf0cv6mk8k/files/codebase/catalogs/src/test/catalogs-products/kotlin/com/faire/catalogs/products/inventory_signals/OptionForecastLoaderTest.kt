package com.faire.catalogs.products.inventory_signals

import com.faire.api.isIllegalStateException
import com.faire.catalogs.inventory.api.OptionWeeklyDemandForecast
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_FORECAST_DOS_ENABLED_260817
import com.faire.catalogs.products.inventory_signals.service.OptionForecastLoader
import com.faire.catalogs.products.inventory_signals.service.OptionWeeklyDemandForecastDynamoBackedDataProvider
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.LocalDate

private const val FORECAST_WEEK_START = "2026-09-07"
private const val FORECAST_MODEL_VERSION = "v1"
private const val READ_FAILURE_MESSAGE = "dynamo read failed"

@TagProductArea(ProductArea.INVENTORY)
internal class OptionForecastLoaderTest {
    private val settings: Settings = mockk()
    private val forecastProvider: OptionWeeklyDemandForecastDynamoBackedDataProvider = mockk()
    private val loader = OptionForecastLoader(
        settings = settings,
        forecastProvider = forecastProvider,
    )

    private val forecastToken = Token.generate<PRODUCT_OPTION>()
    private val unforecastToken = Token.generate<PRODUCT_OPTION>()
    private val storedForecasts = mapOf(
        forecastToken to OptionWeeklyDemandForecast(
            firstWeekStart = LocalDate.parse(FORECAST_WEEK_START),
            weeklyUnits = listOf(10.0, 20.0),
            asOfWeek = LocalDate.parse(FORECAST_WEEK_START),
            modelVersion = FORECAST_MODEL_VERSION,
        ),
        unforecastToken to null,
    )
    private val forecastReads = mutableListOf<Collection<Token<PRODUCT_OPTION>>>()

    @BeforeEach
    fun setUp() {
        every { settings.get(INVENTORY_SIGNAL_FORECAST_DOS_ENABLED_260817) } returns true
        every { forecastProvider.getForecasts(any()) } answers {
            forecastReads.add(firstArg())
            storedForecasts
        }
    }

    @Test
    fun `killswitch off returns no forecast for any option without a read`() {
        every { settings.get(INVENTORY_SIGNAL_FORECAST_DOS_ENABLED_260817) } returns false

        assertLoad(expected = mapOf(forecastToken to null, unforecastToken to null), readCount = 0)
    }

    @Test
    fun `returns every option's stored forecast from one read`() {
        assertLoad(expected = storedForecasts, readCount = 1)
    }

    @Test
    fun `a failed read propagates`() {
        every { forecastProvider.getForecasts(any()) } throws IllegalStateException(READ_FAILURE_MESSAGE)

        assertThatThrownBy { loader.load(listOf(forecastToken, unforecastToken)) }
            .isIllegalStateException(READ_FAILURE_MESSAGE)
    }

    @Test
    fun `no options means no read`() {
        assertThat(loader.load(listOf())).isEmpty()
        assertThat(forecastReads).isEmpty()
    }

    private fun assertLoad(expected: Map<Token<PRODUCT_OPTION>, OptionWeeklyDemandForecast?>, readCount: Int) {
        assertThat(loader.load(listOf(forecastToken, unforecastToken))).isEqualTo(expected)
        assertThat(forecastReads).hasSize(readCount)
    }
}
