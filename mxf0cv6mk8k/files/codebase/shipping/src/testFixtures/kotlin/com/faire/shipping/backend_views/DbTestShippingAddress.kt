package com.faire.shipping.backend_views

import com.faire.address.AddressEvent
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.nullIfEmpty
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.proto.data.Address
import com.faire.shipping.persistence.entities.DbShippingAddressBase
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.Table
import javax.persistence.Transient

/**
 * MySQL-schema fixture for the monolith's `addresses` table, used by shipping's MySQL-backed integration tests.
 *
 * Shares its column layout with [com.faire.shipping.persistence.entities.DbShippingAddress] via [DbShippingAddressBase]. It
 * exists separately because the MySQL table is keyed on an auto-increment `id` and has no `source_version` column, so
 * the CockroachDB entity cannot be mapped against it. Only one writable entity per table may be bound in a given
 * application, so `TestShippingPersistenceModule` binds this twin for MySQL tests and the CRDB entity for CRDB tests.
 * Rows are seeded by consuming [AddressEvent] ([ShippingAddressSeeder]) rather than inserting directly.
 */
@YawnEntity
@Entity(name = "test_shipping_addresses_view")
@Table(name = "addresses")
@TagProductArea(ProductArea.SHIPPING)
class DbTestShippingAddress internal constructor() :
    DbShippingAddressBase(),
    DbExposedEntity<TokenType.ADDRESS>,
    DbReplicatedEntity<AddressEvent>,
    Wireable<Address>,
    SerializableForHibernateBugHHH7668 {

    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbTestShippingAddress>

    @Column(nullable = false, updatable = false)
    override lateinit var token: Token<TokenType.ADDRESS>
        protected set

    @Transient
    override var sourceVersion: Long = 0

    override fun sync(event: AddressEvent) {
        token = event.token
        applyAddressFields(event)
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: AddressEvent) = Unit

    override fun toWire(wireAdapter: WireAdapter): Address {
        return Address(
            token = token.id,
            postalCode = postalCode.nullIfEmpty(),
            city = city,
            country = country.name,
            state = state.toString(),
        )
    }
}
