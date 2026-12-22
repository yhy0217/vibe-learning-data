package com.faire.catalogs.inventory.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SHIPPING_ORIGIN
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.shipments.BrandShippingOriginEvent
import com.faire.shipments.ShippingOriginManagedBy
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@TagProductArea(ProductArea.INVENTORY)
@Entity
@Table(name = "brand_shipping_origins")
class DbCatalogsBrandShippingOrigin internal constructor() :
    DbTimestampedEntity(),
    DbExposedEntity<BRAND_SHIPPING_ORIGIN>,
    DbReplicatedEntity<BrandShippingOriginEvent> {

    @Column(updatable = false, insertable = true, nullable = false)
    override lateinit var id: Id<DbCatalogsBrandShippingOrigin>
        protected set

    @javax.persistence.Id
    @Column(nullable = false, updatable = false, unique = true, length = 32)
    override lateinit var token: Token<BRAND_SHIPPING_ORIGIN>
        protected set

    @Column(nullable = false, length = 32)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(nullable = false)
    var isDefault: Boolean = false
        protected set

    @Column(nullable = false, length = 100)
    @Enumerated(EnumType.STRING)
    lateinit var managedBy: ShippingOriginManagedBy
        protected set

    @Column
    var deletedAt: DateTime? = null
        protected set

    @Column(nullable = false)
    lateinit var sourceCreatedAt: DateTime
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    override fun sync(event: BrandShippingOriginEvent) {
        brandToken = event.brandToken
        isDefault = event.isDefault
        managedBy = event.managedByEnum
        deletedAt = event.deletedAt
        sourceCreatedAt = event.createdAt
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: BrandShippingOriginEvent) {
        id = Id.generate()
        token = event.token
    }
}
