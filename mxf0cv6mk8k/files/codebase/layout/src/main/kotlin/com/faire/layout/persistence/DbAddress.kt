package com.faire.layout.persistence

import com.faire.address.AddressEvent
import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Address
import com.faire.proto.data.StateOrProvince
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType.STRING
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "addresses")
internal class DbAddress :
    DbReplicatedEntity<AddressEvent>,
    DbExposedEntity<ADDRESS> {
    override val id: Id<DbAddress>
        get() = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<ADDRESS>

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column(nullable = false)
    @Enumerated(value = STRING)
    lateinit var country: Country
        protected set

    @Column(nullable = false)
    lateinit var postalCode: String
        protected set

    @Column
    @Enumerated(value = STRING)
    var stateOrProvince: StateOrProvince? = null
        protected set

    @Column
    var latitude: Double? = null
        protected set

    @Column
    var longitude: Double? = null
        protected set

    @Column
    @Enumerated(STRING)
    var uspsType: Address.UspsType? = null
        protected set

    @Column
    var city: String? = null
        protected set

    @Column
    var retailerToken: Token<RETAILER>? = null
        protected set

    @Column
    var active: Boolean = false
        protected set

    private constructor(token: Token<ADDRESS>, address: Address) : super() {
        this.token = token
        sync(address)
    }

    override fun initialize(session: WriteSession, event: AddressEvent) {
        this.token = event.token
    }

    override fun sync(event: AddressEvent) {
        country = event.country
        postalCode = event.postalCode
        stateOrProvince = event.stateOrProvince
        latitude = event.latitude
        longitude = event.longitude
        uspsType = event.uspsType
        city = event.city
        sourceVersion = event.version
        retailerToken = event.retailerToken
        active = event.active
    }

    fun toAddressProto(): Address {
        return Address(
            token = token.id,
            active = active,
            country = country.iso3166alpha3.name,
            postalCode = postalCode,
            stateOrProvince = stateOrProvince,
            city = city,
            latitude = latitude,
            longitude = longitude,
            uspsType = uspsType,
        )
    }

    private fun sync(address: Address) {
        country = Country.from(address.country!!)!!
        postalCode = address.postalCode.orEmpty()
        stateOrProvince = address.stateOrProvince
        latitude = address.latitude
        longitude = address.longitude
        uspsType = address.uspsType
        city = address.city
        active = address.active ?: true
    }

    internal object Factory {
        fun getOrCreate(session: WriteSession, address: Address): DbAddress {
            val token = address.token!!.toToken<ADDRESS>()
            val existingEntity = session.createYawnCriteria(DbAddressTable) { addresses ->
                addEq(addresses.token, token)
            }.uniqueResult()
            if (existingEntity != null) {
                return existingEntity
            }

            return session.save(DbAddress(token = token, address = address))
        }
    }
}
