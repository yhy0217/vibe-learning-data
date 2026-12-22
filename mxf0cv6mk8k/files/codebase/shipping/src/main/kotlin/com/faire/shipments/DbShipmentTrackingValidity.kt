package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.TokenType.SHIPMENT_TRACKING_VALIDATION
import com.faire.core.cache.WireAdapter
import com.faire.core.event.CerGerPublishableEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.ShipmentTrackingValidity
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.shipments.events.DbShippingMigratingReplicatedEntity
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration.UnkeyedShipmentMigratingEntity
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
@Table(name = "shipment_tracking_validations")
@TagProductArea(ProductArea.SHIPPING)
class DbShipmentTrackingValidity :
    DbTimestampedEntity,
    DbExposedEntity<SHIPMENT_TRACKING_VALIDATION>,
    CerGerPublishableEntity<ShipmentTrackingValidityEvent>,
    DbShippingMigratingReplicatedEntity<ShipmentTrackingValidityEvent>,
    UnkeyedShipmentMigratingEntity {
    private constructor(
        shipmentToken: Token<SHIPMENT>,
        trackingCode: String,
        carrier: ShipmentTrackingCarrier,
        validationResult: ShipmentTrackingValidity,
        vendorErrorCode: String?,
    ) : super() {
        this.token = Token.generate()
        this.shipmentToken = shipmentToken
        this.trackingCode = trackingCode
        this.carrier = carrier
        this.validationResult = validationResult
        this.vendorErrorCode = vendorErrorCode
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<SHIPMENT_TRACKING_VALIDATION>
        protected set

    @get:Transient
    override val id: Id<DbShipmentTrackingValidity>
        get() = Id.of(0)

    @Transient
    override var sourceVersion: Long = 0

    @Transient
    override var wasReplicated: Boolean = false

    override fun sync(event: ShipmentTrackingValidityEvent) = Unit

    override fun initialize(session: WriteSession, event: ShipmentTrackingValidityEvent): Unit =
        error("Replication not implemented for ${this::class.simpleName}")

    @Column(name = "shipment_token", nullable = false)
    lateinit var shipmentToken: Token<SHIPMENT>
        protected set

    @Column(nullable = false)
    lateinit var trackingCode: String
        internal set

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    lateinit var carrier: ShipmentTrackingCarrier
        internal set

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    lateinit var validationResult: ShipmentTrackingValidity
        internal set

    @Column
    var vendorErrorCode: String? = null
        internal set

    @Column
    @Version
    override var version: Long = 0
        protected set

    override fun getEvent(wireAdapter: WireAdapter): ShipmentTrackingValidityEvent {
        return ShipmentTrackingValidityEvent(
            token = token,
            version = version,
            shipmentToken = shipmentToken,
            trackingCode = trackingCode,
            carrier = carrier,
            validationResult = validationResult,
            vendorErrorCode = vendorErrorCode,
        )
    }

    @Singleton
    class Factory @Inject constructor() {
        /**
         * Creates a new [DbShipmentTrackingValidity] and saves it.
         *
         * Callers with access to the [DbShipment] should also add the returned entity to
         * `dbShipment.trackingValidations` to keep Hibernate's in-memory state in sync.
         */
        fun create(
            session: WriteSession,
            shipmentToken: Token<SHIPMENT>,
            trackingCode: String,
            carrier: ShipmentTrackingCarrier,
            validationResult: ShipmentTrackingValidity,
            vendorErrorCode: String? = null,
        ): DbShipmentTrackingValidity {
            return session.save(
                DbShipmentTrackingValidity(
                    shipmentToken = shipmentToken,
                    trackingCode = trackingCode,
                    carrier = carrier,
                    validationResult = validationResult,
                    vendorErrorCode = vendorErrorCode,
                ),
            )
        }

        /**
         * Creates or updates a [DbShipmentTrackingValidity] for the given shipment.
         *
         * If an existing entity is found for the shipment token, it will be updated with the new
         * values (including tracking code, which may change). Otherwise, a new entity will be created.
         * This maintains a one-to-one relationship between DbShipment and DbShipmentTrackingValidity.
         */
        fun createOrUpdate(
            session: WriteSession,
            shipmentToken: Token<SHIPMENT>,
            trackingCode: String,
            carrier: ShipmentTrackingCarrier,
            validationResult: ShipmentTrackingValidity,
            vendorErrorCode: String? = null,
        ): DbShipmentTrackingValidity {
            val existing = ShipmentTrackingValidityQueries.findByShipmentToken(
                session = session,
                shipmentToken = shipmentToken,
            )

            return if (existing != null) {
                existing.trackingCode = trackingCode
                existing.carrier = carrier
                existing.validationResult = validationResult
                existing.vendorErrorCode = vendorErrorCode
                session.update(existing)
                existing
            } else {
                create(
                    session = session,
                    shipmentToken = shipmentToken,
                    trackingCode = trackingCode,
                    carrier = carrier,
                    validationResult = validationResult,
                    vendorErrorCode = vendorErrorCode,
                )
            }
        }
    }
}
