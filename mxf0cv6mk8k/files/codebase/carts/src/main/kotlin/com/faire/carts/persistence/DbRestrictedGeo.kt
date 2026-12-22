package com.faire.carts.persistence

import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.CountryGroup
import com.faire.proto.geo.GeoConstraint
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@Embeddable
internal data class RestrictedGeoId(
    @Column(name = "brand_token", updatable = false, nullable = false)
    var brandToken: Token<BRAND>,

    @Column(name = "country")
    var country: String,

    @Column(name = "country_group")
    var countryGroup: Int,

    @Column(name = "state")
    var state: String,

    @Transient
    override val id: Id<DbRestrictedGeo> = Id.of(0),
) : CompositeId<DbRestrictedGeo>

@YawnEntity
@Entity
@Table(name = "restricted_geos")
internal class DbRestrictedGeo :
    DbEntity,
    DbCompositeKeyEntity<RestrictedGeoId, DbRestrictedGeo>,
    Syncable<RestrictedGeoId> {
    @EmbeddedId
    override lateinit var cid: RestrictedGeoId
        protected set

    @Column
    @Version
    var version: Long = 0

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "brand_token", referencedColumnName = "token", insertable = false, updatable = false)
    lateinit var brand: DbBrand
        protected set

    val countryGroup: CountryGroup?
        get() = CountryGroup.fromValue(cid.countryGroup)

    val country: Country?
        get() = Country.fromIsoCode(cid.country)

    val state: LegacyStateOrProvince?
        get() = LegacyStateOrProvince.from(cid.state)

    val geoConstraint: GeoConstraint?
        get() = if (country != null || countryGroup != null) {
            GeoConstraint(
                countryGroup = countryGroup,
                country = country?.iso3166alpha3,
            )
        } else {
            null
        }

    override fun sync(session: WriteSession, event: RestrictedGeoId) {
        // No-op, because the fields of a RestrictedGeo are all part of the primary key for the entity.
    }

    internal object Factory {
        fun create(
            session: WriteSession,
            dbBrand: DbBrand,
            cid: RestrictedGeoId,
        ): DbRestrictedGeo {
            require(cid.country != "" || cid.countryGroup != 0 || cid.state != "")

            val dbRestrictedGeo = DbRestrictedGeo()
            dbRestrictedGeo.cid = cid
            dbRestrictedGeo.brand = dbBrand

            session.save(dbRestrictedGeo)
            return dbRestrictedGeo
        }
    }
}
