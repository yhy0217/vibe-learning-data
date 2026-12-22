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
import javax.persistence.Transient

@TagProductArea(ProductArea.SHIPPING)
@EntityListeners(ReadOnlyEntity::class)
@YawnEntity
@Entity(name = "migrating_shipping_addresses_view")
@Table(name = "addresses")
class DbMigratingShippingAddressView :
    DbMigratingShippingAddressViewBase(),
    DbExposedEntity<ADDRESS>,
    DbShippingAddressView,
    AddressWireable {
    @Transient
    override val id: Id<DbMigratingShippingAddressView> = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<ADDRESS>
        protected set
}
