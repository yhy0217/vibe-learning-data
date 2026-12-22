package com.faire.shipping.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.retailers.RetailerEvent
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

/**
 * Shipping's CockroachDB copy of the monolith's `retailers` table, kept up to date by
 * [com.faire.shipments.event_consumers.ShippingRetailerBatchReplicatedEntityEventConsumer].
 *
 * Keyed on `token` because the CRDB table has no `id` column; the monolith remains source of truth.
 */
@YawnEntity
@TagProductArea(ProductArea.SHIPPING)
@Entity(name = "shipping_retailers")
@Table(name = "retailers")
class DbShippingRetailer :
    DbShippingRetailerBase(),
    DbExposedEntity<RETAILER>,
    DbReplicatedEntity<RetailerEvent> {

    @Transient
    override val id: Id<DbShippingRetailer> = Id.of(0)

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @javax.persistence.Id
    @Column(updatable = false)
    override lateinit var token: Token<RETAILER>
        protected set

    override fun sync(event: RetailerEvent) {
        token = event.token
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: RetailerEvent) = Unit
}
