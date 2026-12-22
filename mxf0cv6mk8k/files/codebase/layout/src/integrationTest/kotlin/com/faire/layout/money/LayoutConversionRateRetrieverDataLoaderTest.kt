package com.faire.layout.money

import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppWithRealConversionRateModule
import com.faire.money.CurrencyConversionRateEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Disabled
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.CURRENCY_CONVERSION)
internal class LayoutConversionRateRetrieverDataLoaderTest {
    // using real conversion rate retriever to also bootstrap rates in the DB
    @MiskTestModule
    val module = TestLayoutAppWithRealConversionRateModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var conversionRateRetrieverDataLoader: LayoutConversionRateRetrieverDataLoader

    private lateinit var bootstrapDate: DateTime

    @BeforeEach
    fun setup() {
        bootstrapDate = clock.currentDateTime().minusSeconds(1) // we minus 1 second in TestConversionRateSeeder for the consumer to work
        // Advance the clock to add new rates without overlapping with rates added by TestConversionRateSeeder
        clock.advance(1, TimeUnit.MINUTES)
    }

    @Disabled("Temporarily until we can investigate the cache issue")
    @Test
    fun `data loader loads data from layout conversion table correctly`() {
        val currentDate = clock.currentDateTime()
        val event = CurrencyConversionRateEvent(
            version = 2L,
            fromCurrency = CurrencyUnit.USD,
            toCurrency = CurrencyUnit.EUR,
            effectiveAt = currentDate,
            rate = (1.2).toBigDecimal(),
        )
        clock.advance(1, TimeUnit.SECONDS)

        eventBus.simulatePublish(event)

        // verify that we load the newest rate that is effective before the query date even if there are newer rates
        val conversionRateAtBootstrapDate = conversionRateRetrieverDataLoader.getSavedRateAtTime(
            fromCurrency = CurrencyUnit.USD,
            toCurrency = CurrencyUnit.EUR,
            effectiveTime = bootstrapDate,
        )
        assertThat(conversionRateAtBootstrapDate?.rate).isEqualTo(BigDecimal("0.8000000000"))
        assertThat(conversionRateAtBootstrapDate?.effectiveAt).isEqualTo(bootstrapDate)

        // query again using the advanced clock date to verify that we get the rate we added
        val conversionRateSavedAtTime = conversionRateRetrieverDataLoader.getSavedRateAtTime(
            fromCurrency = CurrencyUnit.USD,
            toCurrency = CurrencyUnit.EUR,
            effectiveTime = currentDate,
        )
        assertThat(conversionRateSavedAtTime?.rate).isEqualTo(BigDecimal("1.2000000000"))
        assertThat(conversionRateSavedAtTime?.effectiveAt).isEqualTo(currentDate)
    }
}
