package com.faire.carts.persistence

import com.faire.address.AddressEvent
import com.faire.address.Country
import com.faire.address.LatLong
import com.faire.carts.proto.AddressCacheable
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.RETAILER
import com.faire.common.nullIfEmpty
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Address
import com.faire.proto.data.Address.UspsType
import com.faire.proto.data.StateOrProvince
import com.faire.shipments.data.ShippingCostAddressData
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.EnumType.STRING
import javax.persistence.Enumerated
import javax.persistence.IdClass
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

/**
 * Addresses are synced as child entities of brands and retailers.
 *
 * This works because on backend, UserAddressUpdater also updates DbUser,
 * and the associated DbBrand and DbRetailer are parent entities of DbUser.
 *
 * We only store one shipping address per brand, which is the same as Brand#shipsFromAddress.
 * We only store one shipping address per retailer, which is the same as AddressUtils#bestLocation(Retailer).
 */
@YawnEntity
@Entity
@Table(name = "addresses")
@IdClass(DbAddress.PrimaryKey::class)
internal class DbAddress :
    DbReplicatedEntity<AddressEvent>,
    DbExposedEntity<ADDRESS>,
    Wireable<AddressCacheable> {
    // This is a workaround so we can make `token` the primary key
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbAddress> {
        @Column(name = "token")
        private lateinit var token: Token<ADDRESS>
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<ADDRESS>

    // We aren't using `id`. This exists only to play nice with `DbEntity`
    @Transient
    override val id: Id<DbAddress> = Id.of(0)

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
    var uspsType: UspsType? = null

    @Column
    var city: String? = null
        protected set

    @Column
    var retailerToken: Token<RETAILER>? = null

    @Column
    var active: Boolean = false

    fun sync(address: Address) {
        country = Country.from(address.country!!)!!
        postalCode = address.postalCode.orEmpty()
        stateOrProvince = address.stateOrProvince
        latitude = address.latitude
        longitude = address.longitude
        uspsType = address.uspsType
        city = address.city
        // defaulting to true since this is considered the "best address". An event sync can change this.
        active = address.active ?: true
    }

    override fun initialize(session: WriteSession, event: AddressEvent) = Unit

    override fun sync(event: AddressEvent) {
        token = event.token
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

    fun toShippingCostAddress(): ShippingCostAddressData {
        return ShippingCostAddressData(
            token = token,
            country = country,
            state = stateOrProvince,
            city = city,
            postalCode = postalCode,
            latLong = if (latitude != null && longitude != null) {
                LatLong(latitude, longitude)
            } else {
                null
            },
            uspsType = uspsType,
        )
    }

    internal object Factory {
        /**
         * Materializes an inline [Address] snapshot, creating the row only when it is absent.
         *
         * The authoritative writer of these columns is the versioned `AddressEvent` stream, replicated by the
         * `BatchReplicatedExposedEntityEventConsumer<DbAddress, AddressEvent, ADDRESS>` in `CartsReplicationModule`.
         * The inline snapshots carried on `RetailerStoreDefaultsEvent`, `BrandEvent` and `RetailerEvent` are
         * unversioned bootstrap copies, so writing them over an existing row can roll it back to an older state --
         * and once the newer `AddressEvent` has already been consumed there may be no later event to repair it.
         * Creating only, never updating, keeps the two streams from fighting.
         */
        fun getOrCreate(
            session: WriteSession,
            address: Address,
        ): DbAddress {
            val token = address.token!!.toToken<ADDRESS>()
            val existingEntity = session.createYawnCriteria(DbAddressTable) { addresses ->
                addEq(addresses.token, token)
            }.uniqueResult()

            if (existingEntity != null) {
                return existingEntity
            }

            val dbAddress = DbAddress()
            dbAddress.token = token
            dbAddress.sync(address)

            session.save(dbAddress)
            return dbAddress
        }
    }

    override fun toWire(wireAdapter: WireAdapter): AddressCacheable {
        return AddressCacheable(
            token = token.id,
            postalCode = postalCode.nullIfEmpty(),
            city = city,
            country = country.name,
            stateOrProvince = stateOrProvince,
            uspsType = uspsType,
            latitude = latitude,
            longitude = longitude,
        )
    }
}
