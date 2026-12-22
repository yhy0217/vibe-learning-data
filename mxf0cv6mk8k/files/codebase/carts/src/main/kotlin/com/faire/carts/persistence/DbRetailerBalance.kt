package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.DbReplicatedEntity
import com.faire.orders.RetailerBalanceEvent
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.USD
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.IdClass
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@IdClass(DbRetailerBalance.PrimaryKey::class)
@Table(name = "retailer_balances")
internal class DbRetailerBalance :
    DbTimestampedEntity(),
    DbExposedEntity<RETAILER>,
    DbReplicatedEntity<RetailerBalanceEvent> {
    // This is a workaround so we can make `token` the primary key
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbRetailerBalance> {
        @Column(name = "token")
        private lateinit var token: Token<RETAILER>
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<RETAILER>
        protected set

    // We aren't using `id`. This exists only to play nice with `DbEntity`
    @Transient
    override val id: Id<DbRetailerBalance> = Id.of(0)

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column
    var availableBalanceMinor: Long = 0

    @Column
    var spentFromBalanceMinor: Long = 0

    @Column
    var currency: CurrencyUnit = USD

    override fun sync(event: RetailerBalanceEvent) {
        token = event.token
        availableBalanceMinor = event.availableBalanceMinor
        spentFromBalanceMinor = event.spentFromBalanceMinor
        currency = event.currency
    }

    override fun initialize(session: WriteSession, event: RetailerBalanceEvent) = Unit
}
