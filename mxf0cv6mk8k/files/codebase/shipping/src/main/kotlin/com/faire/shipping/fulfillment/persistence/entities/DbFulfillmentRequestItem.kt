package com.faire.shipping.fulfillment.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.common.TokenType.FULFILLMENT_REQUEST_ITEM
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.shipments.FulfillmentRequestItemEvent
import com.faire.shipments.events.DbShippingMigratingReplicatedEntity
import com.faire.shipping.migrations.infra.FulfillmentOrderShippingDbMigrationConfiguration.UnkeyedFulfillmentMigratingEntity
import com.faire.shipping.proto.FulfillmentItem.FulfillmentRequestItemType
import com.faire.shipping.proto.FulfillmentRequestItem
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
@Table(name = "fulfillment_request_items")
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
class DbFulfillmentRequestItem :
    DbTimestampedEntity,
    DbEntity,
    DbExposedEntity<FULFILLMENT_REQUEST_ITEM>,
    Wireable<FulfillmentRequestItem>,
    DbShippingMigratingReplicatedEntity<FulfillmentRequestItemEvent>,
    UnkeyedFulfillmentMigratingEntity {
    private constructor(
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
        fulfillmentProductVendorMatchToken: Token<TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES>,
        fulfillmentQuantity: Long,
        itemType: FulfillmentRequestItemType,
    ) : super() {
        this.token = Token.generate()
        this.fulfillmentRequestToken = fulfillmentRequestToken
        this.fulfillmentProductVendorMatchToken = fulfillmentProductVendorMatchToken
        this.fulfillmentQuantity = fulfillmentQuantity
        this.itemType = itemType
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<FULFILLMENT_REQUEST_ITEM>
        protected set

    @get:Transient
    override val id: Id<DbFulfillmentRequestItem>
        get() = Id.of(0)

    @Transient
    override var sourceVersion: Long = 0

    @Transient
    override var wasReplicated: Boolean = false

    override fun sync(event: FulfillmentRequestItemEvent) = Unit

    override fun initialize(session: WriteSession, event: FulfillmentRequestItemEvent): Unit =
        error("Replication not implemented for ${this::class.simpleName}")

    @Column(name = "fulfillment_request_token")
    lateinit var fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>
        protected set

    @Column(name = "fulfillment_product_vendor_match_token")
    lateinit var fulfillmentProductVendorMatchToken: Token<TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES>
        protected set

    @Column
    var fulfillmentQuantity: Long = 0
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var itemType: FulfillmentRequestItemType = FulfillmentRequestItemType.REGULAR
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    override fun toWire(wireAdapter: WireAdapter): FulfillmentRequestItem {
        return FulfillmentRequestItem(
            token = token.id,
            fulfillmentRequestToken = fulfillmentRequestToken.id,
            fulfillmentProductVendorMatchToken = fulfillmentProductVendorMatchToken.id,
            itemType = itemType,
            quantity = fulfillmentQuantity,
            version = version,
            createdAt = createdAt.millis,
            updatedAt = updatedAt.millis,
        )
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
            fulfillmentProductVendorMatchToken: Token<TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES>,
            fulfillmentQuantity: Long,
            itemType: FulfillmentRequestItemType = FulfillmentRequestItemType.REGULAR,
        ): DbFulfillmentRequestItem {
            return session.save(
                DbFulfillmentRequestItem(
                    fulfillmentRequestToken = fulfillmentRequestToken,
                    fulfillmentProductVendorMatchToken = fulfillmentProductVendorMatchToken,
                    fulfillmentQuantity = fulfillmentQuantity,
                    itemType = itemType,
                ),
            )
        }
    }
}
