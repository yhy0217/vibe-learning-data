package com.faire.shipping.fulfillment.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_REQUEST_ITEM
import com.faire.common.TokenType.FULFILLMENT_SHIPMENT
import com.faire.common.TokenType.FULFILLMENT_SHIPMENT_ITEM
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.shipments.FulfillmentShipmentItemEvent
import com.faire.shipments.events.DbShippingMigratingReplicatedEntity
import com.faire.shipping.migrations.infra.FulfillmentOrderShippingDbMigrationConfiguration.UnkeyedFulfillmentMigratingEntity
import com.faire.shipping.proto.FulfillmentShipmentItem
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "fulfillment_shipment_items")
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
class DbFulfillmentShipmentItem :
    DbTimestampedEntity,
    DbEntity,
    DbExposedEntity<FULFILLMENT_SHIPMENT_ITEM>,
    Wireable<FulfillmentShipmentItem>,
    DbShippingMigratingReplicatedEntity<FulfillmentShipmentItemEvent>,
    UnkeyedFulfillmentMigratingEntity {
    private constructor(
        fulfillmentShipmentToken: Token<FULFILLMENT_SHIPMENT>,
        fulfillmentRequestItemToken: Token<FULFILLMENT_REQUEST_ITEM>,
        quantity: Long,
    ) : super() {
        this.token = Token.generate()
        this.fulfillmentShipmentToken = fulfillmentShipmentToken
        this.fulfillmentRequestItemToken = fulfillmentRequestItemToken
        this.quantity = quantity
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<FULFILLMENT_SHIPMENT_ITEM>
        protected set

    @get:Transient
    override val id: Id<DbFulfillmentShipmentItem>
        get() = Id.of(0)

    @Transient
    override var sourceVersion: Long = 0

    @Transient
    override var wasReplicated: Boolean = false

    override fun sync(event: FulfillmentShipmentItemEvent) = Unit

    override fun initialize(session: WriteSession, event: FulfillmentShipmentItemEvent): Unit =
        error("Replication not implemented for ${this::class.simpleName}")

    @Column(name = "fulfillment_shipment_token")
    lateinit var fulfillmentShipmentToken: Token<FULFILLMENT_SHIPMENT>
        protected set

    @Column(name = "fulfillment_request_item_token")
    lateinit var fulfillmentRequestItemToken: Token<FULFILLMENT_REQUEST_ITEM>
        protected set

    @Column
    var quantity: Long = 0
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    override fun toWire(wireAdapter: WireAdapter): FulfillmentShipmentItem {
        return FulfillmentShipmentItem(
            token = token.id,
            fulfillmentShipmentToken = fulfillmentShipmentToken.id,
            fulfillmentRequestItemToken = fulfillmentRequestItemToken.id,
            quantity = quantity,
            version = version,
            createdAt = createdAt.millis,
            updatedAt = updatedAt.millis,
        )
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            fulfillmentShipmentToken: Token<FULFILLMENT_SHIPMENT>,
            fulfillmentRequestItemToken: Token<FULFILLMENT_REQUEST_ITEM>,
            quantity: Long,
        ): DbFulfillmentShipmentItem {
            return session.save(
                DbFulfillmentShipmentItem(
                    fulfillmentShipmentToken = fulfillmentShipmentToken,
                    fulfillmentRequestItemToken = fulfillmentRequestItemToken,
                    quantity = quantity,
                ),
            )
        }
    }
}
