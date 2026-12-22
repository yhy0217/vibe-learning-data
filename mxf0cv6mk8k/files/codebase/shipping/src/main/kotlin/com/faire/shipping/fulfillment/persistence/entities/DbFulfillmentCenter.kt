package com.faire.shipping.fulfillment.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.FULFILLMENT_CENTER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.shipments.FulfillmentCenterEvent
import com.faire.shipments.events.DbShippingMigratingReplicatedEntity
import com.faire.shipping.migrations.infra.FaireOwnedShippingDbMigrationConfiguration.FaireLevelMigratingEntity
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "fulfillment_centers")
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
class DbFulfillmentCenter :
    DbTimestampedEntity,
    DbEntity,
    DbExposedEntity<FULFILLMENT_CENTER>,
    DbShippingMigratingReplicatedEntity<FulfillmentCenterEvent>,
    FaireLevelMigratingEntity {
    private constructor(
        fulfillmentVendor: FulfillmentVendor,
        externalFulfillmentCenterId: String,
        status: Status,
        displayName: String?,
        addressToken: Token<ADDRESS>?,
    ) : super() {
        this.token = Token.generate()
        this.fulfillmentVendor = fulfillmentVendor
        this.externalFulfillmentCenterId = externalFulfillmentCenterId
        this.status = status
        this.displayName = displayName
        this.addressToken = addressToken
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<FULFILLMENT_CENTER>
        protected set

    @get:Transient
    override val id: Id<DbFulfillmentCenter>
        get() = Id.of(0)

    @Transient
    override var sourceVersion: Long = 0

    @Transient
    override var wasReplicated: Boolean = false

    override fun sync(event: FulfillmentCenterEvent) = Unit

    override fun initialize(session: WriteSession, event: FulfillmentCenterEvent): Unit =
        error("Replication not implemented for ${this::class.simpleName}")

    @Column(nullable = false, updatable = false)
    @Enumerated(EnumType.STRING)
    lateinit var fulfillmentVendor: FulfillmentVendor
        protected set

    @Column(nullable = false, updatable = false)
    lateinit var externalFulfillmentCenterId: String
        protected set

    @Column
    var displayName: String? = null
        protected set

    // Common postal fields (name, address1/2, city, state, zip, country, timezone, phone) live in
    // DbAddress in the monolith, written via the internal address API and read via the migrating
    // shipping-address view. Reads must tolerate replication lag: a token set here may not be
    // resolvable through the view immediately after creation.
    @Column
    var addressToken: Token<ADDRESS>? = null
        protected set

    // Lifecycle state, not client-surfaced (brands only ever see the live per-brand FC list at
    // draft time, so a stale ACTIVE row cannot reach the create flow). The vendor API exposes no
    // FC status - an FC simply stops appearing when decommissioned - and FC closures are rare,
    // announced events, so INACTIVE is set manually by ops rather than by an automated sweep.
    // Kotlin enum per the internal-state convention; extend here if curated states are needed.
    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var status: Status
        protected set

    @Version
    @Column
    var version: Long = 0L
        protected set

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            fulfillmentVendor: FulfillmentVendor,
            externalFulfillmentCenterId: String,
            status: Status = Status.ACTIVE,
            displayName: String? = null,
            addressToken: Token<ADDRESS>? = null,
        ): DbFulfillmentCenter {
            return session.save(
                DbFulfillmentCenter(
                    fulfillmentVendor = fulfillmentVendor,
                    externalFulfillmentCenterId = externalFulfillmentCenterId,
                    status = status,
                    displayName = displayName,
                    addressToken = addressToken,
                ),
            )
        }
    }

    companion object {
        enum class Status {
            ACTIVE,
            INACTIVE,
        }
    }
}
