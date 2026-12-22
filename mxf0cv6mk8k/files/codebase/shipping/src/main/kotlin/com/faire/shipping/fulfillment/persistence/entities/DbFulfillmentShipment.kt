package com.faire.shipping.fulfillment.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.common.TokenType.FULFILLMENT_SHIPMENT
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.currencyUnit
import com.faire.core.money.moneyOf
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.FaireMoney
import com.faire.shipments.FulfillmentShipmentReplicationEvent
import com.faire.shipments.events.DbShippingMigratingReplicatedEntity
import com.faire.shipping.migrations.infra.FulfillmentOrderShippingDbMigrationConfiguration.UnkeyedFulfillmentMigratingEntity
import com.faire.shipping.proto.FulfillmentShipment
import com.faire.shipping.proto.FulfillmentShipmentStatus
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity(name = "fulfillment_shipments")
@Table(name = "fulfillment_shipments")
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
class DbFulfillmentShipment :
    DbTimestampedEntity,
    DbEntity,
    DbExposedEntity<FULFILLMENT_SHIPMENT>,
    Wireable<FulfillmentShipment>,
    DbShippingMigratingReplicatedEntity<FulfillmentShipmentReplicationEvent>,
    UnkeyedFulfillmentMigratingEntity {
    private constructor(
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
        shipmentToken: Token<SHIPMENT>?,
        fulfillmentVendor: FulfillmentVendor,
        externalShipmentId: String?,
        trackingCode: String?,
        carrier: String?,
        fulfillmentShipmentStatus: FulfillmentShipmentStatus,
        fulfillmentCost: FaireMoney?,
    ) : super() {
        this.token = Token.generate()
        this.fulfillmentRequestToken = fulfillmentRequestToken
        this.shipmentToken = shipmentToken
        this.fulfillmentVendor = fulfillmentVendor
        this.externalShipmentId = externalShipmentId
        this.trackingCode = trackingCode
        this.carrier = carrier
        this.fulfillmentShipmentStatus = fulfillmentShipmentStatus
        setFulfillmentCost(fulfillmentCost)
    }

    @Transient
    override var sourceVersion: Long = 0

    @Transient
    override var wasReplicated: Boolean = false

    override fun sync(event: FulfillmentShipmentReplicationEvent) = Unit

    override fun initialize(session: WriteSession, event: FulfillmentShipmentReplicationEvent): Unit =
        error("Replication not implemented for ${this::class.simpleName}")

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<FULFILLMENT_SHIPMENT>
        protected set

    @get:Transient
    override val id: Id<DbFulfillmentShipment>
        get() = Id.of(0)

    @Column(name = "fulfillment_request_token")
    lateinit var fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>
        protected set

    @Column
    var shipmentToken: Token<SHIPMENT>? = null
        protected set

    val isLinked: Boolean
        get() = shipmentToken != null

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var fulfillmentVendor: FulfillmentVendor
        protected set

    @Column
    var externalShipmentId: String? = null
        protected set

    @Column
    var trackingCode: String? = null
        protected set

    @Column
    var carrier: String? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var fulfillmentShipmentStatus: FulfillmentShipmentStatus
        protected set

    @Column
    private var fulfillmentCostMinor: Long? = null

    @Column
    var fulfillmentCostCurrency: CurrencyUnit? = null
        protected set

    val fulfillmentCost: FaireMoney?
        get() = if (fulfillmentCostMinor != null && fulfillmentCostCurrency != null) {
            moneyOf(fulfillmentCostMinor!!, fulfillmentCostCurrency!!)
        } else {
            null
        }

    @Column
    @Enumerated(EnumType.STRING)
    var pushExclusionReason: FulfillmentShipmentPushExclusionReason? = null
        protected set

    @Column
    var pendingDeliveredAt: DateTime? = null
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "fulfillment_shipment_token", referencedColumnName = "token")
    private val fulfillmentShipmentItems = mutableListOf<DbFulfillmentShipmentItem>()

    fun getFulfillmentShipmentItems(): List<DbFulfillmentShipmentItem> = fulfillmentShipmentItems.toList()

    fun setFulfillmentCost(fulfillmentCost: FaireMoney?) {
        this.fulfillmentCostMinor = fulfillmentCost?.amountCents
        this.fulfillmentCostCurrency = fulfillmentCost?.currencyUnit()
    }

    fun markDelivered() {
        fulfillmentShipmentStatus = FulfillmentShipmentStatus.DELIVERED
    }

    fun markDeliveredBeforeLink(deliveredAt: DateTime) {
        checkNotLinked()
        markDelivered()
        pendingDeliveredAt = deliveredAt
    }

    fun clearPendingDelivery() {
        pendingDeliveredAt = null
    }

    fun linkShipment(
        shipmentToken: Token<SHIPMENT>,
        trackingCode: String?,
        carrier: String?,
        fulfillmentCost: FaireMoney?,
    ) {
        checkNotLinked()
        this.shipmentToken = shipmentToken
        this.trackingCode = trackingCode
        this.carrier = carrier
        setFulfillmentCost(fulfillmentCost)
    }

    fun excludeFromPush(reason: FulfillmentShipmentPushExclusionReason) {
        checkNotLinked()
        this.pushExclusionReason = reason
    }

    private fun checkNotLinked() {
        check(!isLinked) { "Fulfillment shipment ${token.id} is already linked to shipment ${shipmentToken?.id}" }
    }

    override fun toWire(wireAdapter: WireAdapter): FulfillmentShipment {
        return FulfillmentShipment(
            token = token.id,
            fulfillmentRequestToken = fulfillmentRequestToken.id,
            shipmentToken = shipmentToken?.id,
            fulfillmentVendor = fulfillmentVendor,
            externalShipmentId = externalShipmentId,
            trackingCode = trackingCode,
            carrier = carrier,
            fulfillmentShipmentStatus = fulfillmentShipmentStatus,
            fulfillmentCost = fulfillmentCost,
            version = version,
            createdAt = createdAt.millis,
            updatedAt = updatedAt.millis,
            items = getFulfillmentShipmentItems().map { wireAdapter.toWire(it) },
        )
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
            shipmentToken: Token<SHIPMENT>,
            fulfillmentVendor: FulfillmentVendor,
            externalShipmentId: String? = null,
            trackingCode: String? = null,
            carrier: String? = null,
            fulfillmentShipmentStatus: FulfillmentShipmentStatus,
            fulfillmentCost: FaireMoney? = null,
        ): DbFulfillmentShipment {
            return session.save(
                DbFulfillmentShipment(
                    fulfillmentRequestToken = fulfillmentRequestToken,
                    shipmentToken = shipmentToken,
                    fulfillmentVendor = fulfillmentVendor,
                    externalShipmentId = externalShipmentId,
                    trackingCode = trackingCode,
                    carrier = carrier,
                    fulfillmentShipmentStatus = fulfillmentShipmentStatus,
                    fulfillmentCost = fulfillmentCost,
                ),
            )
        }

        fun createUnlinked(
            session: WriteSession,
            fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
            fulfillmentVendor: FulfillmentVendor,
            externalShipmentId: String,
            trackingCode: String?,
            carrier: String?,
        ): DbFulfillmentShipment {
            return session.save(
                DbFulfillmentShipment(
                    fulfillmentRequestToken = fulfillmentRequestToken,
                    shipmentToken = null,
                    fulfillmentVendor = fulfillmentVendor,
                    externalShipmentId = externalShipmentId,
                    trackingCode = trackingCode,
                    carrier = carrier,
                    fulfillmentShipmentStatus = FulfillmentShipmentStatus.AWAITING_CARRIER_PICKUP,
                    fulfillmentCost = null,
                ),
            )
        }
    }
}
