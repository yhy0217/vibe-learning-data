package com.faire.money

import com.faire.carts.TestCartsAppModule
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartsConversionRateRetrieverDataLoaderTest {
    // turning off the fake will also bootstrap rates in the DB
    @MiskTestModule
    val module = TestCartsAppModule(
        useFakeConversionRateRetriever = false,
    )

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var cartsConversionRateRetrieverDataLoader: CartsConversionRateRetrieverDataLoader

    private lateinit var bootstrapDate: DateTime

    @BeforeEach
    fun setup() {
        bootstrapDate = clock.currentDateTime()
        // Advance the clock to add new rates without overlapping with rates added by TestConversionRateSeeder
        clock.advance(1, TimeUnit.MINUTES)
    }

    @Test
    fun `data loader loads data from carts table correctly`() {
        val currentDate = clock.currentDateTime()

        eventBus.simulatePublish(
            CurrencyConversionRateEvent(
                version = 2L,
                fromCurrency = CurrencyUnit.USD,
                toCurrency = CurrencyUnit.EUR,
                effectiveAt = currentDate,
                rate = (1.2).toBigDecimal(),
            ),
        )

        // verify that we load the newest rate that is effective before the query date even if there are newer rates
        val conversionRateAtBootstrapDate = cartsConversionRateRetrieverDataLoader.getSavedRateAtTime(
            fromCurrency = CurrencyUnit.USD,
            toCurrency = CurrencyUnit.EUR,
            effectiveTime = bootstrapDate,
        )
        assertThat(conversionRateAtBootstrapDate?.rate).isEqualTo(BigDecimal("0.8000000000"))
        assertThat(conversionRateAtBootstrapDate?.effectiveAt).isEqualTo(bootstrapDate)

        // query again using the advanced clock date to verify that we get the rate we added
        val conversionRateSavedAtTime = cartsConversionRateRetrieverDataLoader.getSavedRateAtTime(
            fromCurrency = CurrencyUnit.USD,
            toCurrency = CurrencyUnit.EUR,
            effectiveTime = currentDate,
        )
        assertThat(conversionRateSavedAtTime?.rate).isEqualTo(BigDecimal("1.2000000000"))
        assertThat(conversionRateSavedAtTime?.effectiveAt).isEqualTo(currentDate)
    }
}
