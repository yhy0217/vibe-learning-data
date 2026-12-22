package com.faire.layout.money

import com.faire.core.event.TestEventBus
import com.faire.core.time.Clock
import com.faire.money.CurrencyConversionRateEvent
import com.faire.money.MoneyUtils
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.junit.jupiter.api.extension.BeforeEachCallback
import org.junit.jupiter.api.extension.ExtensionContext
import kotlin.toBigDecimal

/** Seed the DB with currency conversion related data before each test runs. */
@Singleton
internal class LayoutTestConversionRateSeeder @Inject constructor(
    private val clock: Clock,
    private val eventBus: TestEventBus,
) : BeforeEachCallback {
    override fun beforeEach(context: ExtensionContext) {
        for (rate in MoneyUtils.DEFAULT_FAKE_RATES) {
            val fromCurrency = rate.key.first
            val toCurrency = rate.key.second
            val event = CurrencyConversionRateEvent(
                version = 1L,
                fromCurrency = fromCurrency,
                toCurrency = toCurrency,
                effectiveAt = clock.currentDateTime().minusSeconds(1),
                rate = rate.value.toBigDecimal(),
            )
            eventBus.simulatePublish(event)
        }
    }
}
