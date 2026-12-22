package com.faire.shipments.backend_views

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.AddressWireable
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.ReadOnlyEntity
import com.faire.users.DbShippingAddressView
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EntityListeners
import javax.persistence.Table

/**
 * Id-keyed mapping of `addresses` used for Hibernate joins on the monolith MySQL database during
 * the interim phase of shipping service extraction.
 *
 * CRDB `addresses` has no `id` column; token-keyed reads use [DbMigratingShippingAddressView].
 */
@TagProductArea(ProductArea.SHIPPING)
@EntityListeners(ReadOnlyEntity::class)
@YawnEntity
@Entity(name = "migrating_shipping_addresses_view_by_id")
@Table(name = "addresses")
class DbMigratingShippingAddressViewById :
    DbMigratingShippingAddressViewBase(),
    DbExposedEntity<ADDRESS>,
    DbShippingAddressView,
    AddressWireable {
    @Column
    @javax.persistence.Id
    override lateinit var id: Id<DbMigratingShippingAddressViewById>
        protected set

    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<ADDRESS>
        protected set
}
