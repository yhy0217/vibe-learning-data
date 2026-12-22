package com.faire.layout.persistence

import com.faire.core.event.DbReplicatedEntity
import com.faire.money.CurrencyConversionRateEvent
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.Immutable
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import java.math.BigDecimal
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient

@YawnEntity
@Entity
@Immutable
@Table(name = "currency_conversion_rates")
internal class DbCurrencyConversionRate :
    DbReplicatedEntity<CurrencyConversionRateEvent>,
    DbCompositeKeyEntity<DbCurrencyConversionRate.CurrencyConversionRateId, DbCurrencyConversionRate> {
    @Embeddable
    internal data class CurrencyConversionRateId(
        @Column(name = "from_currency", updatable = false, nullable = false)
        var fromCurrency: CurrencyUnit,

        @Column(name = "to_currency", updatable = false, nullable = false)
        var toCurrency: CurrencyUnit,

        @Column(nullable = false, updatable = false)
        var effectiveAt: DateTime,
    ) : CompositeId<DbCurrencyConversionRate> {
        override val id: Id<DbCurrencyConversionRate>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: CurrencyConversionRateId
        protected set

    @Transient // Source entity is immutable
    override var sourceVersion: Long = 0L

    @Column(nullable = false, updatable = false)
    lateinit var rate: BigDecimal
        protected set

    override fun sync(event: CurrencyConversionRateEvent) {
        sourceVersion = event.version
        rate = event.rate
    }

    override fun initialize(session: WriteSession, event: CurrencyConversionRateEvent) {
        cid = CurrencyConversionRateId(
            fromCurrency = event.fromCurrency,
            toCurrency = event.toCurrency,
            effectiveAt = event.effectiveAt,
        )
    }
}
