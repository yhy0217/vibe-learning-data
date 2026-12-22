package com.faire.layout.replication

import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.DbCurrencyConversionRateTable
import com.faire.money.CurrencyConversionRateEvent
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.CURRENCY_CONVERSION)
internal class CurrencyConversionRateEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `syncing currency conversion rate works`() {
        val currentTime = clock.currentDateTime()
        clock.advance(1, TimeUnit.SECONDS)
        eventBus.simulatePublish(
            CurrencyConversionRateEvent(
                version = 1L,
                fromCurrency = CurrencyUnit.USD,
                toCurrency = CurrencyUnit.CAD,
                effectiveAt = currentTime,
                rate = 1.3.toBigDecimal(),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbCurrencyConversionRate = session.createYawnCriteria(DbCurrencyConversionRateTable) { conversion ->
                addEq(conversion.cid.fromCurrency, CurrencyUnit.USD)
                addEq(conversion.cid.toCurrency, CurrencyUnit.CAD)
            }.uniqueResult()!!

            with(dbCurrencyConversionRate) {
                assertThat(rate).isEqualTo(BigDecimal("1.3000000000"))
                assertThat(cid.effectiveAt).isEqualTo(currentTime)
            }
        }

        val currentTime2 = clock.currentDateTime()
        clock.advance(1, TimeUnit.SECONDS)
        eventBus.simulatePublish(
            CurrencyConversionRateEvent(
                version = 2L,
                fromCurrency = CurrencyUnit.USD,
                toCurrency = CurrencyUnit.CAD,
                effectiveAt = currentTime2,
                rate = 1.2.toBigDecimal(),
            ),
        )
        transactor.callPrimaryReadOnly { session ->
            val dbCurrencyConversionRate = session.createYawnCriteria(DbCurrencyConversionRateTable) { conversion ->
                addEq(conversion.cid.fromCurrency, CurrencyUnit.USD)
                addEq(conversion.cid.toCurrency, CurrencyUnit.CAD)
                addEq(conversion.cid.effectiveAt, currentTime2)
            }.uniqueResult()!!

            assertThat(dbCurrencyConversionRate.rate).isEqualTo(BigDecimal("1.2000000000"))
        }
    }
}
