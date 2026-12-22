// WARN: backend-product-owners guarded — core product entity. Treat as read-only:
// change fields only to add replication fields from the source of truth. New product
// entities belong in `catalogs` unless purely retailer-only; product modeling
// otherwise lives in `catalogs`, not `backend`.

package com.faire.product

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
import javax.persistence.Id as JpaId

/**
 * Backend mirror of [com.faire.catalogs.persistence.DbProductLeadTime].
 * Replicated from catalogs via [ProductLeadTimeEvent]; this is the entity backend-orders reads.
 *
 * Product-level lead-time override bounds. A bound may be null when only the other bound is
 * overridden. [deleted] is the canonical deletion signal; deleted rows are excluded from read-path
 * queries but retained so that a subsequent restore event can update the same row. Bounds are
 * preserved on deleted rows (they reflect the last-known values, not null).
 */
@YawnEntity
@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
@Entity
@Table(name = "product_lead_time")
class DbBackendProductLeadTime internal constructor() :
    DbTimestampedEntity(),
    DbReplicatedEntity<ProductLeadTimeEvent> {

    @Transient
    override val id: Id<DbBackendProductLeadTime> = Id.of(0)

    @JpaId
    @Column(name = "product_token", updatable = false, nullable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column(name = "lower_bound_lead_time_days", nullable = true)
    var lowerBoundLeadTimeDays: Long? = null
        protected set

    @Column(name = "upper_bound_lead_time_days", nullable = true)
    var upperBoundLeadTimeDays: Long? = null
        protected set

    @Column
    var deleted: Boolean = false
        protected set

    override fun sync(event: ProductLeadTimeEvent) {
        sourceVersion = event.version
        deleted = event.deleted
        lowerBoundLeadTimeDays = event.lowerBoundLeadTimeDays
        upperBoundLeadTimeDays = event.upperBoundLeadTimeDays
    }

    override fun initialize(session: WriteSession, event: ProductLeadTimeEvent) {
        productToken = event.productToken
    }
}
