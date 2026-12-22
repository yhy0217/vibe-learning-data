package com.faire.catalogs.money

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.CatalogsCurrencyConversionRateQueries
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.money.CurrencyConversionRateEvent
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test
import java.math.BigDecimal

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogsCurrencyConversionRateQueriesTest {
    @MiskTestModule
    val module = TestCatalogsAppModule

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun getSavedRateAtTime() {
        val day1 = clock.currentDateTime()
        /**
         *        USD CAD |  USD EUR
         * Day 1   1   1  |   1   1
         * Day 2   1  1.1 |   1  0.9
         * Day 3   1  1.2 |   1  0.8
         */
        for (i in 0..2) {
            eventBus.simulatePublish(
                CurrencyConversionRateEvent(
                    version = 1L,
                    fromCurrency = CurrencyUnit.USD,
                    toCurrency = CurrencyUnit.CAD,
                    effectiveAt = day1.plusDays(i),
                    rate = (1.0 + i / 10.0).toBigDecimal(),
                ),
            )
            eventBus.simulatePublish(
                CurrencyConversionRateEvent(
                    version = 1L,
                    fromCurrency = CurrencyUnit.USD,
                    toCurrency = CurrencyUnit.EUR,
                    effectiveAt = day1.plusDays(i),
                    rate = (1.0 - i / 10.0).toBigDecimal(),
                ),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val usdCadDay1 = CatalogsCurrencyConversionRateQueries.getSavedRateAtTime(
                session,
                CurrencyUnit.USD,
                CurrencyUnit.CAD,
                day1,
            )!!.rate
            assertThat(usdCadDay1).isEqualTo(BigDecimal("1.0000000000"))
            val usdCadDay3 = CatalogsCurrencyConversionRateQueries.getSavedRateAtTime(
                session,
                CurrencyUnit.USD,
                CurrencyUnit.CAD,
                day1.plusDays(2),
            )!!.rate
            assertThat(usdCadDay3).isEqualTo(BigDecimal("1.2000000000"))
            val usdEurDay2 = CatalogsCurrencyConversionRateQueries.getSavedRateAtTime(
                session,
                CurrencyUnit.USD,
                CurrencyUnit.EUR,
                day1.plusDays(1),
            )!!.rate
            assertThat(usdEurDay2).isEqualTo(BigDecimal("0.9000000000"))
        }
    }
}
