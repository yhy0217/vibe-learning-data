package com.faire.shipping.persistence.entities

import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.products.inventory.InventoryLocationEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@TagProductArea(ProductArea.SHIPPING)
@Entity(name = "shipping_inventory_locations")
@Table(name = "inventory_locations")
class DbShippingInventoryLocation internal constructor() :
    DbTimestampedEntity(),
    DbExposedEntity<INVENTORY_LOCATION>,
    DbReplicatedEntity<InventoryLocationEvent> {

    @Transient
    override val id: Id<DbShippingInventoryLocation> = Id.of(0)

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @javax.persistence.Id
    @Column(nullable = false, updatable = false, unique = true, length = 32)
    override lateinit var token: Token<INVENTORY_LOCATION>
        protected set

    @Column(nullable = false, updatable = false, length = 32)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(nullable = true, length = 100)
    @Enumerated(EnumType.STRING)
    var managedBy: InventoryLocationManagedBy? = null
        protected set

    override fun sync(event: InventoryLocationEvent) {
        token = event.token
        brandToken = event.brandToken
        managedBy = event.managedBy
    }

    override fun initialize(session: WriteSession, event: InventoryLocationEvent) = Unit
}
