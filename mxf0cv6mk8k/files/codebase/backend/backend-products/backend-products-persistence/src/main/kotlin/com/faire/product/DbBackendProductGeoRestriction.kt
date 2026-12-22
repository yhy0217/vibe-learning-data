// WARN: backend-product-owners guarded — core product entity. Treat as read-only:
// change fields only to add replication fields from the source of truth. New product
// entities belong in `catalogs` unless purely retailer-only; product modeling
// otherwise lives in `catalogs`, not `backend`.

package com.faire.product

import com.faire.address.Country
import com.faire.catalogs.products.ProductGeoRestrictionEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.StateOrProvince
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.products.ProductGeoRestrictionScope
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@TagProductArea(ProductArea.PRODUCT_GEO_AVAILABILITY)
@Entity
@Table(name = "product_geo_restrictions")
class DbBackendProductGeoRestriction :
    DbTimestampedEntity(),
    DbEntity,
    DbReplicatedEntity<ProductGeoRestrictionEvent> {

    @javax.persistence.Id
    override lateinit var id: Id<DbBackendProductGeoRestriction>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column(nullable = false, updatable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column(nullable = false, updatable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(nullable = false, updatable = false)
    @Enumerated(EnumType.STRING)
    lateinit var country: Country
        protected set

    @Column(nullable = true, updatable = false)
    @Enumerated(EnumType.STRING)
    var stateOrProvince: StateOrProvince? = null
        protected set

    @Column(nullable = false)
    var isActive: Boolean = true
        protected set

    @Column(nullable = false, updatable = false)
    @Enumerated(EnumType.STRING)
    lateinit var restrictionScope: ProductGeoRestrictionScope
        protected set

    override fun sync(event: ProductGeoRestrictionEvent) {
        isActive = event.isActive
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: ProductGeoRestrictionEvent) {
        this.id = Id.generate()
        productToken = event.productToken
        brandToken = event.brandToken
        country = event.country
        stateOrProvince = event.stateOrProvince
        restrictionScope = event.restrictionScope
    }

    fun toGeoConstraint(): GeoConstraint {
        return GeoConstraint(
            country = country.iso3166alpha3,
            stateOrProvince = stateOrProvince?.takeIf { restrictionScope == ProductGeoRestrictionScope.STATE_OR_PROVINCE },
            countryGroup = null,
        )
    }
}
