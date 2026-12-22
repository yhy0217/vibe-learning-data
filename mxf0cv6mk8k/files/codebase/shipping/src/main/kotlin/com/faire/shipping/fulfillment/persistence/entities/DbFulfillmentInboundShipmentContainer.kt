package com.faire.shipping.fulfillment.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_CONTAINER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.shipments.FulfillmentInboundShipmentContainerEvent
import com.faire.shipments.events.DbShippingMigratingReplicatedEntity
import com.faire.shipping.migrations.infra.FulfillmentInboundShippingDbMigrationConfiguration.UnkeyedFulfillmentInboundMigratingEntity
import com.faire.shipping.proto.FulfillmentInboundShipmentContainer.ContainerType
import com.faire.shipping.proto.FulfillmentInboundShipmentContainer.Status
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "fulfillment_inbound_shipment_containers")
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
class DbFulfillmentInboundShipmentContainer :
    DbTimestampedEntity,
    DbEntity,
    DbExposedEntity<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>,
    DbShippingMigratingReplicatedEntity<FulfillmentInboundShipmentContainerEvent>,
    UnkeyedFulfillmentInboundMigratingEntity {
    private constructor(
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        containerType: ContainerType,
        containerNumber: Int,
        status: Status,
        carrier: String?,
        trackingCode: String?,
        externalContainerId: String?,
        vendorStatus: String?,
        arrivedAt: DateTime?,
        countingStartedAt: DateTime?,
        receivedAt: DateTime?,
        stowedAt: DateTime?,
    ) : super() {
        this.token = Token.generate()
        this.inboundShipmentToken = inboundShipmentToken
        this.containerType = containerType
        this.containerNumber = containerNumber
        this.status = status
        this.carrier = carrier
        this.trackingCode = trackingCode
        this.externalContainerId = externalContainerId
        this.vendorStatus = vendorStatus
        this.arrivedAt = arrivedAt
        this.countingStartedAt = countingStartedAt
        this.receivedAt = receivedAt
        this.stowedAt = stowedAt
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>
        protected set

    @get:Transient
    override val id: Id<DbFulfillmentInboundShipmentContainer>
        get() = Id.of(0)

    @Transient
    override var sourceVersion: Long = 0

    @Transient
    override var wasReplicated: Boolean = false

    override fun sync(event: FulfillmentInboundShipmentContainerEvent) = Unit

    override fun initialize(session: WriteSession, event: FulfillmentInboundShipmentContainerEvent): Unit =
        error("Replication not implemented for ${this::class.simpleName}")

    @Column(nullable = false, updatable = false)
    lateinit var inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var containerType: ContainerType
        protected set

    // The vendor's box_number: the 1-based ordinal printed on box labels and the key for matching
    // vendor boxes back to draft rows once external container ids are assigned. Uniqueness per
    // shipment is enforced at submit in the service layer rather than by a DB constraint, because
    // draft reordering (swap/renumber) fights MySQL's non-deferrable unique checks.
    @Column(nullable = false)
    var containerNumber: Int = 0
        protected set

    @Column
    var carrier: String? = null
        protected set

    @Column
    var trackingCode: String? = null
        protected set

    @Column
    var externalContainerId: String? = null
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var status: Status
        protected set

    @Column
    var vendorStatus: String? = null
        protected set

    @Column
    var arrivedAt: DateTime? = null
        protected set

    @Column
    var countingStartedAt: DateTime? = null
        protected set

    @Column
    var receivedAt: DateTime? = null
        protected set

    @Column
    var stowedAt: DateTime? = null
        protected set

    @Column
    var deletedAt: DateTime? = null
        protected set

    @Version
    @Column
    var version: Long = 0L
        protected set

    fun setVendorFields(
        status: Status,
        vendorStatus: String,
        trackingCode: String?,
        arrivedAt: DateTime?,
        countingStartedAt: DateTime?,
        receivedAt: DateTime?,
        stowedAt: DateTime?,
    ) {
        this.status = status
        this.vendorStatus = vendorStatus
        this.trackingCode = trackingCode
        this.arrivedAt = arrivedAt
        this.countingStartedAt = countingStartedAt
        this.receivedAt = receivedAt
        this.stowedAt = stowedAt
    }

    fun setExternalContainerIdAndNumber(externalContainerId: String, containerNumber: Int) {
        this.externalContainerId = externalContainerId
        this.containerNumber = containerNumber
    }

    fun updateDraftFields(containerType: ContainerType, containerNumber: Int, carrier: String?, trackingCode: String?) {
        this.containerType = containerType
        this.containerNumber = containerNumber
        this.carrier = carrier
        this.trackingCode = trackingCode
    }

    fun markCancelled(vendorStatus: String) {
        status = Status.CANCELLED
        this.vendorStatus = vendorStatus
    }

    fun updateTracking(carrier: String?, trackingCode: String?) {
        this.carrier = carrier
        this.trackingCode = trackingCode
    }

    fun markDeleted(now: DateTime) {
        deletedAt = now
    }

    fun restore() {
        deletedAt = null
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
            containerType: ContainerType,
            containerNumber: Int,
            status: Status = Status.AWAITING,
            carrier: String? = null,
            trackingCode: String? = null,
            externalContainerId: String? = null,
            vendorStatus: String? = null,
            arrivedAt: DateTime? = null,
            countingStartedAt: DateTime? = null,
            receivedAt: DateTime? = null,
            stowedAt: DateTime? = null,
        ): DbFulfillmentInboundShipmentContainer {
            return session.save(
                DbFulfillmentInboundShipmentContainer(
                    inboundShipmentToken = inboundShipmentToken,
                    containerType = containerType,
                    containerNumber = containerNumber,
                    status = status,
                    carrier = carrier,
                    trackingCode = trackingCode,
                    externalContainerId = externalContainerId,
                    vendorStatus = vendorStatus,
                    arrivedAt = arrivedAt,
                    countingStartedAt = countingStartedAt,
                    receivedAt = receivedAt,
                    stowedAt = stowedAt,
                ),
            )
        }
    }
}
