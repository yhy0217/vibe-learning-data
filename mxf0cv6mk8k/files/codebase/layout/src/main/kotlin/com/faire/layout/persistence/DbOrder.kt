package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.ORDER
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.DbReplicatedEntity
import com.faire.orders.events.OrderSnapshotEvent
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.Order
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "orders")
internal class DbOrder : DbReplicatedEntity<OrderSnapshotEvent>, DbExposedEntity<ORDER> {
    @Transient
    override val id: Id<DbOrder> = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<ORDER>

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column(nullable = false)
    lateinit var retailerToken: Token<RETAILER>

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var state: Order.State
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var platform: Order.Platform? = null
        protected set

    @Column
    var sourceCreatedAt: DateTime? = null
        protected set

    override fun sync(event: OrderSnapshotEvent) {
        retailerToken = event.retailerToken
        state = event.state
        platform = event.platform
        sourceCreatedAt = event.createdAt ?: sourceCreatedAt
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: OrderSnapshotEvent) {
        token = event.token
    }
}
