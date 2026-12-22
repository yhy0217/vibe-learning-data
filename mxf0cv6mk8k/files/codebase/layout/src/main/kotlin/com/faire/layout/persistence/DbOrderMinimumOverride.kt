package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.orders.events.OrderMinimumOverrideEvent
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "order_minimum_overrides")
internal class DbOrderMinimumOverride :
    DbEntity,
    DbCompositeKeyEntity<DbOrderMinimumOverride.OrderMinimumOverrideId, DbOrderMinimumOverride> {
    @Embeddable
    internal data class OrderMinimumOverrideId(
        @Column(name = "retailer_token", updatable = false, nullable = false)
        var retailerToken: Token<RETAILER>,

        @Column(name = "brand_token", updatable = false, nullable = false)
        var brandToken: Token<BRAND>,

        @Transient
        override val id: Id<DbOrderMinimumOverride> = Id.of(0),
    ) : CompositeId<DbOrderMinimumOverride>

    @EmbeddedId
    override lateinit var cid: OrderMinimumOverrideId
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column(nullable = false)
    lateinit var createdAt: DateTime

    private constructor(event: OrderMinimumOverrideEvent) : super() {
        cid = OrderMinimumOverrideId(event.retailerToken, event.brandToken)
        createdAt = event.createdAt
    }

    internal object Factory {
        fun insert(
            session: WriteSession,
            event: OrderMinimumOverrideEvent,
        ): DbOrderMinimumOverride {
            return session.save(DbOrderMinimumOverride(event))
        }
    }
}
