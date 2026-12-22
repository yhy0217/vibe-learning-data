package com.faire.shipping.fulfillment.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_STATUS_CHANGE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.shipments.FulfillmentInboundShipmentStatusChangeEvent
import com.faire.shipments.events.DbShippingMigratingReplicatedEntity
import com.faire.shipping.migrations.infra.FulfillmentInboundShippingDbMigrationConfiguration.UnkeyedFulfillmentInboundMigratingEntity
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.annotations.Immutable
import org.joda.time.DateTime
import java.time.Instant
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient

/**
 * Append-only status timeline for an inbound shipment (rows are never updated, hence no
 * updated_at/version). The unique key (inbound_shipment_token, external_status_id, recorded_at)
 * makes vendor-history re-ingestion idempotent; webhook-derived rows have a NULL
 * [externalStatusId], which MySQL treats as distinct, so webhook dedupe is service-layer.
 *
 * [fromStatus] is NULL on the first change of a shipment. Vendor rows are only materialized from a
 * full, timestamp-sorted vendor history so that [fromStatus] is always the preceding entry in that
 * same array; webhooks are refresh triggers, never the source a row is derived from.
 */
@YawnEntity
@Entity
@Table(name = "fulfillment_inbound_shipment_status_changes")
@Immutable
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
class DbFulfillmentInboundShipmentStatusChange :
    DbEntity,
    DbExposedEntity<FULFILLMENT_INBOUND_SHIPMENT_STATUS_CHANGE>,
    DbShippingMigratingReplicatedEntity<FulfillmentInboundShipmentStatusChangeEvent>,
    UnkeyedFulfillmentInboundMigratingEntity {
    private constructor(
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        fromStatus: Status?,
        toStatus: Status,
        recordedAt: Instant,
        vendorStatus: String?,
        externalStatusId: String?,
        createdAt: DateTime,
    ) {
        this.token = Token.generate()
        this.inboundShipmentToken = inboundShipmentToken
        this.fromStatus = fromStatus
        this.toStatus = toStatus
        this.recordedAt = recordedAt
        this.vendorStatus = vendorStatus
        this.externalStatusId = externalStatusId
        this.createdAt = createdAt
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<FULFILLMENT_INBOUND_SHIPMENT_STATUS_CHANGE>
        protected set

    @get:Transient
    override val id: Id<DbFulfillmentInboundShipmentStatusChange>
        get() = Id.of(0)

    @Transient
    override var sourceVersion: Long = 0

    @Transient
    override var wasReplicated: Boolean = false

    override fun sync(event: FulfillmentInboundShipmentStatusChangeEvent) = Unit

    override fun initialize(session: WriteSession, event: FulfillmentInboundShipmentStatusChangeEvent): Unit =
        error("Replication not implemented for ${this::class.simpleName}")

    @Column(nullable = false)
    lateinit var inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var fromStatus: Status? = null
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var toStatus: Status
        protected set

    @Column
    var vendorStatus: String? = null
        protected set

    @Column
    var externalStatusId: String? = null
        protected set

    @Column(nullable = false)
    lateinit var recordedAt: Instant
        protected set

    @Column
    lateinit var createdAt: DateTime
        protected set

    @Singleton
    class Factory @Inject internal constructor(
        private val clock: Clock,
    ) {
        fun create(
            session: WriteSession,
            inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
            toStatus: Status,
            recordedAt: Instant,
            fromStatus: Status? = null,
            vendorStatus: String? = null,
            externalStatusId: String? = null,
        ): DbFulfillmentInboundShipmentStatusChange {
            return session.save(
                DbFulfillmentInboundShipmentStatusChange(
                    inboundShipmentToken = inboundShipmentToken,
                    fromStatus = fromStatus,
                    toStatus = toStatus,
                    recordedAt = recordedAt,
                    vendorStatus = vendorStatus,
                    externalStatusId = externalStatusId,
                    createdAt = clock.currentDateTime(),
                ),
            )
        }
    }
}
