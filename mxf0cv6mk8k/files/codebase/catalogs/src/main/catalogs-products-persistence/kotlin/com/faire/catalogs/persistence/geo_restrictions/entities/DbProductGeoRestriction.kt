package com.faire.catalogs.persistence.geo_restrictions.entities

import com.faire.address.Country
import com.faire.catalogs.products.ProductGeoRestrictionEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireAdapter
import com.faire.core.event.PublishableEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.proto.data.StateOrProvince
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.products.ProductGeoRestrictionScope
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

/**
 * This entity tracks geo-restrictions at the product level.
 */
@YawnEntity
@TagProductArea(ProductArea.PRODUCT_GEO_AVAILABILITY)
@Entity
@Table(name = "product_geo_restrictions")
@LoggedEntity
internal class DbProductGeoRestriction protected constructor() :
    DbTimestampedEntity(),
    PublishableEntity<ProductGeoRestrictionEvent> {
    @javax.persistence.Id
    override lateinit var id: Id<DbProductGeoRestriction>
        protected set

    @Column
    @Version
    override var version: Long = 0
        protected set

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

    private constructor(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        country: Country,
        stateOrProvince: StateOrProvince?,
        restrictionScope: ProductGeoRestrictionScope,
        isActive: Boolean = true,
    ) : this() {
        this.id = Id.generate()
        this.productToken = productToken
        this.brandToken = brandToken
        this.country = country
        this.stateOrProvince = stateOrProvince
        this.restrictionScope = restrictionScope
        this.isActive = isActive
    }

    fun updateIsActive(isActive: Boolean) {
        this.isActive = isActive
    }

    fun toGeoConstraint(): GeoConstraint {
        return GeoConstraint(
            country = country.iso3166alpha3,
            stateOrProvince = stateOrProvince?.takeIf { restrictionScope == ProductGeoRestrictionScope.STATE_OR_PROVINCE },
            countryGroup = null,
        )
    }

    override fun getEvent(wireAdapter: WireAdapter): ProductGeoRestrictionEvent {
        return ProductGeoRestrictionEvent(
            version = version,
            productToken = productToken,
            brandToken = brandToken,
            country = country,
            stateOrProvince = stateOrProvince,
            restrictionScope = restrictionScope,
            isActive = isActive,
        )
    }

    @Singleton
    internal class Factory @Inject constructor() {
        fun createForCountry(
            session: WriteSession,
            productToken: Token<PRODUCT>,
            brandToken: Token<BRAND>,
            country: Country,
            isActive: Boolean = true,
        ): DbProductGeoRestriction {
            val dbEntity = DbProductGeoRestriction(
                productToken = productToken,
                brandToken = brandToken,
                country = country,
                stateOrProvince = null,
                restrictionScope = ProductGeoRestrictionScope.COUNTRY,
                isActive = isActive,
            )
            return session.save(dbEntity)
        }

        fun createForStateOrProvince(
            session: WriteSession,
            productToken: Token<PRODUCT>,
            brandToken: Token<BRAND>,
            country: Country,
            stateOrProvince: StateOrProvince,
            isActive: Boolean = true,
        ): DbProductGeoRestriction {
            val dbEntity = DbProductGeoRestriction(
                productToken = productToken,
                brandToken = brandToken,
                country = country,
                stateOrProvince = stateOrProvince,
                restrictionScope = ProductGeoRestrictionScope.STATE_OR_PROVINCE,
                isActive = isActive,
            )
            return session.save(dbEntity)
        }
    }
}
