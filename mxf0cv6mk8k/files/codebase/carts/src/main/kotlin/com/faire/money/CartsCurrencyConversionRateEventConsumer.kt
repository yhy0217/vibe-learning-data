package com.faire.money

import com.faire.carts.persistence.DbCartsCurrencyConversionRate
import com.faire.carts.persistence.DbCartsCurrencyConversionRateTable
import com.faire.core.event.ImmutableReplicatedEntityEventConsumer
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.CART)

@Singleton
@TagProductArea(ProductArea.CART)
internal class CartsCurrencyConversionRateEventConsumer @Inject constructor(
    private val conversionRateCacheInvalidator: ConversionRateCacheInvalidator,
) : ImmutableReplicatedEntityEventConsumer<DbCartsCurrencyConversionRate, CurrencyConversionRateEvent>(logger) {
    override fun getEntityOrNull(
        session: ReadSession,
        event: CurrencyConversionRateEvent,
    ): DbCartsCurrencyConversionRate? {
        return session.createYawnCriteria(DbCartsCurrencyConversionRateTable) { rates ->
            addEq(rates.fromCurrency, event.fromCurrency)
            addEq(rates.toCurrency, event.toCurrency)
            addEq(rates.effectiveAt, event.effectiveAt)
        }
            .uniqueResult()
    }

    override fun consume(event: CurrencyConversionRateEvent) {
        super.consume(event)
        conversionRateCacheInvalidator.invalidateCachedRates(event.fromCurrency, event.toCurrency)
    }
}
