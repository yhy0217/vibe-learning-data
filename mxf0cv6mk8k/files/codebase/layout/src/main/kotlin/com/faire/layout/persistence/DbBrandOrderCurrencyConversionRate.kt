package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.orders.events.brand_orders.BrandOrderCurrencyConversionRateEvent
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.BrandOrder
import com.faire.yawn.YawnEntity
import org.joda.money.CurrencyUnit
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

/**
 * A currency conversion rate the monolith recorded against a brand order at one [BrandOrder.ConversionRate.Event],
 * replicated from [com.faire.orders.events.BrandOrderEvent.currencyConversionRates].
 *
 * Keyed on (brand order, event) because the source is: the monolith's factory creates or updates by that pair, so a
 * brand order holds at most one rate per event.
 */
@YawnEntity
@Entity
@Table(name = "brand_order_currency_conversion_rates")
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class DbBrandOrderCurrencyConversionRate :
    DbCompositeKeyEntity<
        DbBrandOrderCurrencyConversionRate.BrandOrderCurrencyConversionRateId,
        DbBrandOrderCurrencyConversionRate,
        > {
    @Embeddable
    internal data class BrandOrderCurrencyConversionRateId(
        @Column(name = "brand_order_token", updatable = false, nullable = false)
        var brandOrderToken: Token<BRAND_ORDER>,

        @Column(updatable = false, nullable = false)
        @Enumerated(EnumType.STRING)
        var event: BrandOrder.ConversionRate.Event,
    ) : CompositeId<DbBrandOrderCurrencyConversionRate> {
        override val id: Id<DbBrandOrderCurrencyConversionRate>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: BrandOrderCurrencyConversionRateId
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column(nullable = false)
    lateinit var fromCurrency: CurrencyUnit
        protected set

    @Column(nullable = false)
    lateinit var toCurrency: CurrencyUnit
        protected set

    @Column(nullable = false)
    var rate: Double = 0.0
        protected set

    fun initialize(brandOrderToken: Token<BRAND_ORDER>, event: BrandOrderCurrencyConversionRateEvent) {
        cid = BrandOrderCurrencyConversionRateId(brandOrderToken = brandOrderToken, event = event.event)
    }

    fun sync(session: WriteSession, event: BrandOrderCurrencyConversionRateEvent) {
        val currencyConversionRate = event.currencyConversionRate
        fromCurrency = CurrencyUnit.of(currencyConversionRate.fromCurrency!!)
        toCurrency = CurrencyUnit.of(currencyConversionRate.toCurrency!!)
        rate = currencyConversionRate.rate!!
        session.save(this)
    }
}
