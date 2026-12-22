package com.faire.product.inventory

import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.products.inventory.InventoryLocationEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SHIPPING_ORIGIN
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@TagProductArea(ProductArea.INVENTORY)
@Entity
@Table(name = "inventory_locations")
@LoggedEntity
class DbBackendInventoryLocation protected constructor() :
    DbTimestampedEntity(),
    SerializableForHibernateBugHHH7668,
    DbExposedEntity<INVENTORY_LOCATION>,
    DbReplicatedEntity<InventoryLocationEvent> {

    @Column(updatable = false, insertable = true, nullable = false)
    override lateinit var id: Id<DbBackendInventoryLocation>
        protected set

    @javax.persistence.Id
    @Column(nullable = false, updatable = false, unique = true, length = 32)
    override lateinit var token: Token<INVENTORY_LOCATION>
        protected set

    @Column(nullable = false, updatable = false, length = 32)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(nullable = true, length = 32)
    var brandShippingOriginToken: Token<BRAND_SHIPPING_ORIGIN>? = null
        protected set

    @Column(nullable = false, length = 255)
    lateinit var displayName: String
        protected set

    @Column(nullable = true, length = 100)
    @Enumerated(EnumType.STRING)
    var managedBy: InventoryLocationManagedBy? = null
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0L

    override fun sync(event: InventoryLocationEvent) {
        this.token = event.token
        this.brandToken = event.brandToken
        this.brandShippingOriginToken = event.brandShippingOriginToken
        this.displayName = event.displayName
        this.managedBy = event.managedBy
    }

    override fun initialize(session: WriteSession, event: InventoryLocationEvent) {
        this.id = Id.generate()
    }
}
