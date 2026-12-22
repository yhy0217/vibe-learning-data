package com.faire.carts.persistence

import com.faire.catalogs.products.ProductLeadTimeEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

/**
 * Replicated product-level lead-time override bounds from the catalogs service. Keyed 1:1 by
 * [productToken] for any product. [deleted] is the canonical deletion signal; deleted rows are
 * excluded from read-path queries but retained so that a subsequent restore event can update the
 * same row. Bounds are preserved on deleted rows (they reflect the last-known values, not null).
 */
@YawnEntity
@Entity
@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
@Table(name = "product_lead_time")
internal class DbProductLeadTime protected constructor() :
    DbTimestampedEntity(), DbReplicatedEntity<ProductLeadTimeEvent> {

    @Transient
    override val id: Id<DbProductLeadTime> = Id.of(0)

    @javax.persistence.Id
    @Column(name = "product_token", updatable = false, nullable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column(nullable = true)
    var lowerBoundLeadTimeDays: Long? = null
        protected set

    @Column(nullable = true)
    var upperBoundLeadTimeDays: Long? = null
        protected set

    @Column
    var deleted: Boolean = false
        protected set

    override fun sync(event: ProductLeadTimeEvent) {
        productToken = event.productToken
        sourceVersion = event.version
        deleted = event.deleted
        lowerBoundLeadTimeDays = event.lowerBoundLeadTimeDays
        upperBoundLeadTimeDays = event.upperBoundLeadTimeDays
    }

    override fun initialize(session: WriteSession, event: ProductLeadTimeEvent) = Unit
}
