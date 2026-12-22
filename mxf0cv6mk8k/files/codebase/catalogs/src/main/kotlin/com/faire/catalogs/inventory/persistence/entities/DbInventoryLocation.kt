package com.faire.catalogs.inventory.persistence.entities

import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.products.inventory.InventoryLocationEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SHIPPING_ORIGIN
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.core.cache.WireAdapter
import com.faire.core.event.PublishableEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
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
class DbInventoryLocation :
    DbTimestampedEntity,
    DbExposedEntity<INVENTORY_LOCATION>,
    PublishableEntity<InventoryLocationEvent> {

    internal constructor(
        brandToken: Token<BRAND>,
        brandShippingOriginToken: Token<BRAND_SHIPPING_ORIGIN>?,
        displayName: String,
        managedBy: InventoryLocationManagedBy,
    ) : super() {
        id = Id.generate()
        token = Token.generate()
        this.brandToken = brandToken
        this.brandShippingOriginToken = brandShippingOriginToken
        this.displayName = displayName
        this.managedBy = managedBy
    }

    @Column(updatable = false, insertable = true, nullable = false)
    override lateinit var id: Id<DbInventoryLocation>
        protected set

    @javax.persistence.Id
    @Column(nullable = false, updatable = false, unique = true, length = 32)
    override lateinit var token: Token<INVENTORY_LOCATION>
        protected set

    @Column(nullable = false, updatable = false, length = 32)
    lateinit var brandToken: Token<BRAND>
        protected set

    /**
     * May be null if the brand has not yet created any shipping origins.
     * At most one location for a brand will ever have a null shipping origin.
     */
    @Column(nullable = true, length = 32)
    var brandShippingOriginToken: Token<BRAND_SHIPPING_ORIGIN>? = null
        protected set

    @Column(nullable = false, length = 100)
    @Enumerated(EnumType.STRING)
    var managedBy: InventoryLocationManagedBy = InventoryLocationManagedBy.BRAND
        protected set

    @Column(nullable = false, length = 255)
    lateinit var displayName: String
        protected set

    @Column
    @Version
    override var version: Long = 0
        protected set

    override fun getEvent(wireAdapter: WireAdapter): InventoryLocationEvent {
        return InventoryLocationEvent(
            token = token,
            version = version,
            brandToken = brandToken,
            brandShippingOriginToken = brandShippingOriginToken,
            displayName = displayName,
            managedBy = managedBy,
        )
    }

    internal fun remapBrandShippingOrigin(brandShippingOriginToken: Token<BRAND_SHIPPING_ORIGIN>) {
        this.brandShippingOriginToken = brandShippingOriginToken
    }

    @Singleton
    internal class Factory @Inject constructor() {
        fun create(
            session: WriteSession,
            brandToken: Token<BRAND>,
            brandShippingOriginToken: Token<BRAND_SHIPPING_ORIGIN>? = null,
            displayName: String,
            managedBy: InventoryLocationManagedBy = InventoryLocationManagedBy.BRAND,
        ): DbInventoryLocation {
            return session.save(
                DbInventoryLocation(
                    brandToken = brandToken,
                    brandShippingOriginToken = brandShippingOriginToken,
                    displayName = displayName,
                    managedBy = managedBy,
                ),
            )
        }
    }
}
