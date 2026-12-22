package com.faire.shipping.persistence.entities

import com.faire.address.AddressEvent
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

/**
 * Shipping's CockroachDB copy of the monolith's `addresses` table, kept up to date by
 * [com.faire.shipments.event_consumers.ShippingAddressBatchReplicatedEntityEventConsumer].
 *
 * Keyed on `token` because the CRDB table has no `id` column; the monolith remains source of truth.
 */
@YawnEntity
@TagProductArea(ProductArea.SHIPPING)
@Entity(name = "shipping_addresses")
@Table(name = "addresses")
class DbShippingAddress :
    DbShippingAddressBase(),
    DbExposedEntity<ADDRESS>,
    DbReplicatedEntity<AddressEvent> {

    @Transient
    override val id: Id<DbShippingAddress> = Id.of(0)

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @javax.persistence.Id
    @Column(updatable = false)
    override lateinit var token: Token<ADDRESS>
        protected set

    /**
     * The retailer that saved this address, taken from [AddressEvent.retailerToken]. Declared here rather than on
     * [DbShippingAddressBase] because the monolith's MySQL `addresses` table, which the test twin maps, has no such
     * column; the monolith stores the link in `user_addresses`. Registered as a CRDB-only column on
     * [ShippingReplicatedTable.Addresses].
     */
    @Column
    var retailerToken: Token<RETAILER>? = null
        protected set

    override fun sync(event: AddressEvent) {
        token = event.token
        applyAddressFields(event)
        retailerToken = event.retailerToken
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: AddressEvent) = Unit
}
