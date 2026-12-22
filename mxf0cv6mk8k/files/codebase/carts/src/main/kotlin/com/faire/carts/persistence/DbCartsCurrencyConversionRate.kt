package com.faire.carts.persistence

import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.money.CurrencyConversionRateEvent
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.Immutable
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import java.math.BigDecimal
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient

@YawnEntity
@Entity
@Immutable
@Table(name = "currency_conversion_rates")
@TagProductArea(ProductArea.CART)
internal class DbCartsCurrencyConversionRate : DbReplicatedEntity<CurrencyConversionRateEvent> {
    @javax.persistence.Id
    override lateinit var id: Id<DbCartsCurrencyConversionRate>
        protected set

    @Transient
    override var sourceVersion: Long = 0L

    @Column(nullable = false, updatable = false)
    lateinit var fromCurrency: CurrencyUnit
        protected set

    @Column(nullable = false, updatable = false)
    lateinit var toCurrency: CurrencyUnit
        protected set

    @Column(nullable = false, updatable = false)
    lateinit var rate: BigDecimal
        protected set

    @Column(nullable = false, updatable = false)
    lateinit var effectiveAt: DateTime
        protected set

    override fun sync(event: CurrencyConversionRateEvent) {
        fromCurrency = event.fromCurrency
        toCurrency = event.toCurrency
        rate = event.rate
        effectiveAt = event.effectiveAt
    }

    override fun initialize(session: WriteSession, event: CurrencyConversionRateEvent) {
        id = Id.generate()
    }
}
