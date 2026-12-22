package com.faire.shipments.geonames

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.GEONAMES_POSTAL_CODE_MAPPING
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.proto.data.StateOrProvince
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity(name = "geonames_postal_code_mappings")
@Table(name = "geonames_postal_code_mappings")
@LoggedEntity
@TagProductArea(ProductArea.SHIPPING)
class DbGeonamesPostalCodeMapping :
    DbTimestampedEntity,
    DbExposedEntity<GEONAMES_POSTAL_CODE_MAPPING> {
    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<GEONAMES_POSTAL_CODE_MAPPING>
        protected set

    @get:Transient
    override val id: Id<DbGeonamesPostalCodeMapping>
        get() = Id.of(0)

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var country: Country

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var stateOrProvince: StateOrProvince

    @Column(nullable = false)
    lateinit var geonamesPlaceName: String

    @Column(nullable = false)
    lateinit var postalCode: String

    @Column(nullable = false)
    var latitude: Double = 0.0

    @Column(nullable = false)
    var longitude: Double = 0.0

    @Column
    @Version
    var version: Long = 0

    private constructor(
        country: Country,
        stateOrProvince: StateOrProvince,
        geonamesPlaceName: String,
        postalCode: String,
        latitude: Double,
        longitude: Double,
    ) : super() {
        token = Token.generate()
        this.country = country
        this.stateOrProvince = stateOrProvince
        this.geonamesPlaceName = geonamesPlaceName
        this.postalCode = postalCode
        this.latitude = latitude
        this.longitude = longitude
    }

    object Factory {
        fun create(
            session: WriteSession,
            country: Country,
            stateOrProvince: StateOrProvince,
            geonamesPlaceName: String,
            postalCode: String,
            latitude: Double,
            longitude: Double,
        ): DbGeonamesPostalCodeMapping {
            return session.save(
                DbGeonamesPostalCodeMapping(
                    country = country,
                    stateOrProvince = stateOrProvince,
                    geonamesPlaceName = geonamesPlaceName,
                    postalCode = postalCode,
                    latitude = latitude,
                    longitude = longitude,
                ),
            )
        }
    }
}
