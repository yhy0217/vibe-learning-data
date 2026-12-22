package com.faire.shipments.backend_views

import com.faire.common.Token
import com.faire.common.TokenType.TRACKED_DATA_SHIPPING_RATE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadOnlyEntity
import com.faire.shipments.DbTrackedDataShippingRateBase
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EntityListeners
import javax.persistence.Table
import javax.persistence.Transient

/**
 * Read-only view of the `tracked_data_shipping_rates` table, bound in both the monolith and the shipping service so
 * shared `shipping-migrating` code can read rates regardless of which application it runs in.
 *
 * The monolith owns writes through [com.faire.shipments.DbTrackedDataShippingRate], and shipping's CockroachDB copy is
 * written only by replication through `DbShippingTrackedDataShippingRate`. Keyed on `token` so the same mapping works
 * against both stores: the CockroachDB table has no `id` column.
 */
@EntityListeners(ReadOnlyEntity::class)
@YawnEntity
@Entity(name = "migrating_shipping_tracked_data_shipping_rates_view")
@Table(name = "tracked_data_shipping_rates")
@TagProductArea(ProductArea.SHIPPING)
class DbShippingTrackedDataShippingRateView : DbTrackedDataShippingRateBase() {
    @Transient
    override val id: Id<DbShippingTrackedDataShippingRateView> = Id.of(0)

    @javax.persistence.Id
    @Column(nullable = false, updatable = false)
    lateinit var token: Token<TRACKED_DATA_SHIPPING_RATE>
        protected set
}
