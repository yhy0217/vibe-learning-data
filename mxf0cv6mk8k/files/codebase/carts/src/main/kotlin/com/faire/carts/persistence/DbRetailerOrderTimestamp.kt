package com.faire.carts.persistence

import com.faire.api.requireRequest
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.retailers.RetailerOrderTimestampEvent
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Version

@Entity
@YawnEntity
@Table(name = "retailer_order_timestamps")
internal class DbRetailerOrderTimestamp : DbEntity, DbReplicatedEntity<RetailerOrderTimestampEvent> {
    @javax.persistence.Id
    override lateinit var id: Id<DbRetailerOrderTimestamp>
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column(nullable = false, updatable = false)
    lateinit var retailerToken: Token<RETAILER>

    @Column
    var firstConfirmedOrderAt: DateTime? = null
        protected set

    @Column
    var firstConfirmedMarketplaceOrderAt: DateTime? = null
        protected set

    @Column
    var firstFaireDirectOrderAt: DateTime? = null
        protected set

    @Column
    lateinit var createdAt: DateTime

    @Column
    lateinit var updatedAt: DateTime

    override fun sync(event: RetailerOrderTimestampEvent) {
        requireRequest(
            event.firstConfirmedOrderAt != null
                || event.firstConfirmedMarketplaceOrderAt != null
                || event.firstFaireDirectOrderAt != null,
        ) {
            "At least one of firstConfirmedOrderAt, firstConfirmedMarketplaceOrderAt, or firstFaireDirectOrderAt is sent."
        }

        retailerToken = event.retailerToken
        firstConfirmedOrderAt = event.firstConfirmedOrderAt
        firstConfirmedMarketplaceOrderAt = event.firstConfirmedMarketplaceOrderAt
        firstFaireDirectOrderAt = event.firstFaireDirectOrderAt
        createdAt = event.createdAt
        updatedAt = event.updatedAt
        version = event.version
    }

    override fun initialize(session: WriteSession, event: RetailerOrderTimestampEvent) {
        this.id = Id.generate()
    }
}
