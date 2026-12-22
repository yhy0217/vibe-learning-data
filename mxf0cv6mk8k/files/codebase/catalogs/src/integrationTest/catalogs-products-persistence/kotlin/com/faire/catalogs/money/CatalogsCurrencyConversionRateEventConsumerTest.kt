package com.faire.catalogs.money

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.replicated.entities.DbCatalogCurrencyConversionRateTable
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.money.CurrencyConversionRateEvent
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import java.math.BigDecimal

@MiskTest(startService = true)
@TagProductArea(ProductArea.CURRENCY_CONVERSION)
internal class CatalogsCurrencyConversionRateEventConsumerTest {
    @MiskTestModule
    val module = TestCatalogsAppModule

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `syncing currency conversion rate works`() {
        val dateTime = DateTime(2021, 1, 1, 0, 0)
        eventBus.simulatePublish(
            CurrencyConversionRateEvent(
                version = 1L,
                fromCurrency = CurrencyUnit.USD,
                toCurrency = CurrencyUnit.CAD,
                effectiveAt = dateTime,
                rate = 1.3.toBigDecimal(),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbCatalogCurrencyConversionRate = session.withoutIndexChecking {
                session.createYawnCriteria(DbCatalogCurrencyConversionRateTable) { rate ->
                    addEq(rate.fromCurrency, CurrencyUnit.USD)
                    addEq(rate.toCurrency, CurrencyUnit.CAD)
                }.uniqueResult()!!
            }
            with(dbCatalogCurrencyConversionRate) {
                assertThat(rate).isEqualTo(BigDecimal("1.3000000000"))
                assertThat(effectiveAt).isEqualTo(dateTime)
            }
        }

        val anotherDateTime = DateTime(2022, 2, 2, 0, 0)
        eventBus.simulatePublish(
            CurrencyConversionRateEvent(
                version = 2L,
                fromCurrency = CurrencyUnit.USD,
                toCurrency = CurrencyUnit.CAD,
                effectiveAt = anotherDateTime,
                rate = 1.2.toBigDecimal(),
            ),
        )
        transactor.callPrimaryReadOnly { session ->
            val dbCatalogCurrencyConversionRate = session.withoutIndexChecking {
                session.createYawnCriteria(DbCatalogCurrencyConversionRateTable) { rate ->
                    addEq(rate.fromCurrency, CurrencyUnit.USD)
                    addEq(rate.toCurrency, CurrencyUnit.CAD)
                    addEq(rate.effectiveAt, anotherDateTime)
                }.uniqueResult()!!
            }
            assertThat(dbCatalogCurrencyConversionRate.rate).isEqualTo(BigDecimal("1.2000000000"))
        }
    }
}
