package com.faire.layout.persistence

import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.CountryGroup
import com.faire.proto.geo.GeoConstraint
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Version
private const val UNKNOWN_COUNTRY_GROUP_VALUE = "0"

/**
 * Stores forbidden states or geos (countries & country groups) where a brand's products cannot be sold
 */
@YawnEntity
@Entity
@Table(name = "restricted_geos")
internal class DbRestrictedGeo : DbCompositeKeyEntity<DbRestrictedGeo.RestrictedGeoId, DbRestrictedGeo> {
    @Embeddable
    data class RestrictedGeoId(
        @Column(name = "brand_token", nullable = false)
        var brandToken: Token<BRAND>,

        @Column(name = "country")
        var country: String = "",

        @Column(name = "country_group")
        // This column stores only numbers, but since the column is VARCHAR on DB, we just keep the string here for now
        var countryGroup: String = UNKNOWN_COUNTRY_GROUP_VALUE,

        @Column(name = "state")
        var state: String = "",
    ) : CompositeId<DbRestrictedGeo> {
        override val id: Id<DbRestrictedGeo>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: RestrictedGeoId
        protected set

    @Column
    @Version
    var version: Long = 0

    private constructor(restrictedGeoId: RestrictedGeoId) : super() {
        cid = restrictedGeoId
    }

    val countryGroup: CountryGroup?
        get() = CountryGroup.fromValue(cid.countryGroup.toInt())

    val country: Country?
        get() = Country.fromIsoCode(cid.country)

    val state: LegacyStateOrProvince?
        get() = LegacyStateOrProvince.from(cid.state)

    val geoConstraint: GeoConstraint?
        get() = if (cid.country.isNotEmpty() || cid.countryGroup != UNKNOWN_COUNTRY_GROUP_VALUE) {
            GeoConstraint(
                countryGroup = countryGroup,
                country = country?.iso3166alpha3,
            )
        } else {
            null
        }

    internal object Factory {
        fun create(
            session: WriteSession,
            restrictedGeoId: RestrictedGeoId,
        ): DbRestrictedGeo {
            return session.save(DbRestrictedGeo(restrictedGeoId))
        }

        fun getRestrictedGeoId(
            brandToken: Token<BRAND>,
            geoConstraint: GeoConstraint,
        ): RestrictedGeoId {
            return RestrictedGeoId(
                brandToken = brandToken,
                countryGroup = geoConstraint.countryGroup?.value?.toString() ?: UNKNOWN_COUNTRY_GROUP_VALUE,
                country = geoConstraint.country?.name ?: "",
                state = "",
            )
        }

        fun getRestrictedGeoId(
            brandToken: Token<BRAND>,
            state: String,
        ): RestrictedGeoId = RestrictedGeoId(
            brandToken = brandToken,
            country = "",
            countryGroup = UNKNOWN_COUNTRY_GROUP_VALUE,
            state = state,
        )
    }
}
