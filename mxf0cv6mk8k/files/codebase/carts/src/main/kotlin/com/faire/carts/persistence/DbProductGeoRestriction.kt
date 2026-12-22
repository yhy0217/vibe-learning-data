package com.faire.carts.persistence

import com.faire.address.Country
import com.faire.catalogs.products.ProductGeoRestrictionEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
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
@Entity
@Table(name = "product_geo_restrictions")
@LoggedEntity
internal class DbProductGeoRestriction internal constructor() :
    DbEntity,
    DbReplicatedEntity<ProductGeoRestrictionEvent> {
    @javax.persistence.Id
    override lateinit var id: Id<DbProductGeoRestriction>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(name = "source_version")
    override var sourceVersion: Long = 0

    @Column(name = "product_token", nullable = false, updatable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column(name = "brand_token", nullable = false, updatable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(nullable = false, updatable = false)
    @Enumerated(EnumType.STRING)
    lateinit var country: Country
        protected set

    @Column(name = "state_or_province", nullable = true, updatable = false)
    @Enumerated(EnumType.STRING)
    var stateOrProvince: StateOrProvince? = null
        protected set

    @Column(name = "is_active", nullable = false)
    var isActive: Boolean = true
        protected set

    @Column(name = "restriction_scope", nullable = false, updatable = false)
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
