package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.ORDER
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.DbReplicatedEntity
import com.faire.orders.events.OrderSnapshotEvent
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.proto.data.Order
import com.faire.proto.data.Order.State
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.EnumType.STRING
import javax.persistence.Enumerated
import javax.persistence.IdClass
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@LoggedEntity
@Entity
@Table(name = "orders")
@IdClass(DbOrder.PrimaryKey::class)
internal class DbOrder :
    DbReplicatedEntity<OrderSnapshotEvent>,
    DbExposedEntity<ORDER> {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbOrder> {
        @Column(name = "token")
        private lateinit var token: Token<ORDER>
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<ORDER>
        protected set

    @Transient
    override val id: Id<DbOrder> = Id.of(0)

    @Column
    @Version
    var version: Long = 0

    @Column
    lateinit var retailerToken: Token<RETAILER>

    @Column
    override var sourceVersion: Long = 0

    @Column
    @Enumerated(STRING)
    lateinit var state: State
        protected set

    @Column
    @Enumerated(STRING)
    var platform: Order.Platform? = null
        protected set

    override fun sync(event: OrderSnapshotEvent) {
        this.token = event.token
        this.retailerToken = event.retailerToken
        this.state = event.state
        this.platform = event.platform
    }

    override fun initialize(session: WriteSession, event: OrderSnapshotEvent) = Unit
}
