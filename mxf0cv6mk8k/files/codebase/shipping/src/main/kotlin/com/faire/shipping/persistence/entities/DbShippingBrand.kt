package com.faire.shipping.persistence.entities

import com.faire.brands.BrandEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

/**
 * Shipping's CockroachDB copy of the monolith's `brands` table, kept up to date by
 * [com.faire.shipments.event_consumers.ShippingBrandBatchReplicatedEntityEventConsumer].
 *
 * This is the CockroachDB equivalent of [com.faire.shipping.backend_views.DbTestShippingBrand]. It allows shipping to
 * write to the CockroachDB table while we prepare for the shipping service to move from reading the MySQL database
 * over to Cockroach.
 */
@YawnEntity
@TagProductArea(ProductArea.SHIPPING)
@Entity(name = "shipping_brands")
@Table(name = "brands")
class DbShippingBrand :
    DbShippingBrandBase(),
    DbExposedEntity<BRAND>,
    DbReplicatedEntity<BrandEvent> {

    @Transient
    override val id: Id<DbShippingBrand> = Id.of(0)

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @javax.persistence.Id
    @Column(updatable = false)
    override lateinit var token: Token<BRAND>
        protected set

    override fun sync(event: BrandEvent) {
        token = event.token
        applyBrandFields(event)
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: BrandEvent) = Unit
}
