package com.faire.shipping.fulfillment.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_CONTAINER
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.shipments.FulfillmentInboundShipmentItemEvent
import com.faire.shipments.events.DbShippingMigratingReplicatedEntity
import com.faire.shipping.migrations.infra.FulfillmentInboundShippingDbMigrationConfiguration.UnkeyedFulfillmentInboundMigratingEntity
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import org.joda.time.LocalDate
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

/**
 * One SKU (+ lot) line of an inbound shipment. A single product option can appear as multiple rows
 * in one shipment: the same SKU can carry different lot numbers and can be split across containers.
 * The unique key (shipment, container, vendor_inventory_id, lot_number) keeps lot-tracked rows
 * distinct and enforces one expiration date per lot per container - a lot's date is fixed for the
 * whole lot, and the vendor's portal blocks mixing lot variants of one SKU in a box, so all
 * ingested WROs satisfy this. Duplicate-key violations fail the ingest transaction so the caller
 * can retry, matching header and container writers. For non-lot rows lot_number is NULL and MySQL
 * treats NULLs as distinct, so non-lot idempotency is enforced in the service layer.
 */
@YawnEntity
@Entity
@Table(name = "fulfillment_inbound_shipment_items")
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
class DbFulfillmentInboundShipmentItem :
    DbTimestampedEntity,
    DbEntity,
    DbExposedEntity<FULFILLMENT_INBOUND_SHIPMENT_ITEM>,
    DbShippingMigratingReplicatedEntity<FulfillmentInboundShipmentItemEvent>,
    UnkeyedFulfillmentInboundMigratingEntity {
    private constructor(
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        inboundShipmentContainerToken: Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>,
        vendorInventoryId: String?,
        expectedQuantity: Int,
        productOptionToken: Token<PRODUCT_OPTION>?,
        productToken: Token<PRODUCT>?,
        vendorSku: String?,
        vendorProductName: String?,
        receivedQuantity: Int?,
        stowedQuantity: Int?,
        lotNumber: String?,
        lotExpirationDate: LocalDate?,
    ) : super() {
        this.token = Token.generate()
        this.inboundShipmentToken = inboundShipmentToken
        this.inboundShipmentContainerToken = inboundShipmentContainerToken
        this.vendorInventoryId = vendorInventoryId
        this.expectedQuantity = expectedQuantity
        this.productOptionToken = productOptionToken
        this.productToken = productToken
        this.vendorSku = vendorSku
        this.vendorProductName = vendorProductName
        this.receivedQuantity = receivedQuantity
        this.stowedQuantity = stowedQuantity
        this.lotNumber = lotNumber
        this.lotExpirationDate = lotExpirationDate
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<FULFILLMENT_INBOUND_SHIPMENT_ITEM>
        protected set

    @get:Transient
    override val id: Id<DbFulfillmentInboundShipmentItem>
        get() = Id.of(0)

    @Transient
    override var sourceVersion: Long = 0

    @Transient
    override var wasReplicated: Boolean = false

    override fun sync(event: FulfillmentInboundShipmentItemEvent) = Unit

    override fun initialize(session: WriteSession, event: FulfillmentInboundShipmentItemEvent): Unit =
        error("Replication not implemented for ${this::class.simpleName}")

    @Column(nullable = false, updatable = false)
    lateinit var inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>
        protected set

    @Column(nullable = false, updatable = false)
    lateinit var inboundShipmentContainerToken: Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>
        protected set

    // Null for vendor-only SKUs on ingested (VENDOR_PORTAL) shipments; required at submit for
    // brand-created items, enforced in the service layer.
    @Column
    var productOptionToken: Token<PRODUCT_OPTION>? = null
        protected set

    @Column
    var productToken: Token<PRODUCT>? = null
        protected set

    @Column
    var vendorInventoryId: String? = null
        protected set

    @Column
    var vendorSku: String? = null
        protected set

    @Column
    var vendorProductName: String? = null
        protected set

    @Column(nullable = false)
    var expectedQuantity: Int = 0
        protected set

    @Column
    var receivedQuantity: Int? = null
        protected set

    @Column
    var stowedQuantity: Int? = null
        protected set

    @Column(updatable = false)
    var lotNumber: String? = null
        protected set

    @Column
    var lotExpirationDate: LocalDate? = null
        protected set

    @Column
    var deletedAt: DateTime? = null
        protected set

    @Version
    @Column
    var version: Long = 0L
        protected set

    fun setVendorFields(
        expectedQuantity: Int,
        receivedQuantity: Int?,
        stowedQuantity: Int?,
        vendorSku: String?,
        vendorProductName: String?,
        lotExpirationDate: LocalDate?,
    ) {
        this.expectedQuantity = expectedQuantity
        this.receivedQuantity = receivedQuantity
        this.stowedQuantity = stowedQuantity
        this.vendorSku = vendorSku
        this.vendorProductName = vendorProductName
        this.lotExpirationDate = lotExpirationDate
    }

    fun updateDraftFields(productToken: Token<PRODUCT>, expectedQuantity: Int) {
        this.productToken = productToken
        this.expectedQuantity = expectedQuantity
    }

    fun updateVendorInventoryId(vendorInventoryId: String) {
        this.vendorInventoryId = vendorInventoryId
    }

    fun fillMissingProductTokens(productOptionToken: Token<PRODUCT_OPTION>, productToken: Token<PRODUCT>) {
        if (this.productOptionToken == null) {
            this.productOptionToken = productOptionToken
        }
        if (this.productToken == null && this.productOptionToken == productOptionToken) {
            this.productToken = productToken
        }
    }

    fun markDeleted(now: DateTime) {
        deletedAt = now
    }

    fun restore() {
        deletedAt = null
    }

    @Singleton
    class Factory @Inject internal constructor() {
        /**
         * The owning shipment is derived from [container] rather than passed separately, so an item
         * can never point at one shipment while its container belongs to another.
         */
        fun create(
            session: WriteSession,
            container: DbFulfillmentInboundShipmentContainer,
            vendorInventoryId: String?,
            expectedQuantity: Int,
            productOptionToken: Token<PRODUCT_OPTION>? = null,
            productToken: Token<PRODUCT>? = null,
            vendorSku: String? = null,
            vendorProductName: String? = null,
            receivedQuantity: Int? = null,
            stowedQuantity: Int? = null,
            lotNumber: String? = null,
            lotExpirationDate: LocalDate? = null,
        ): DbFulfillmentInboundShipmentItem {
            return session.save(
                DbFulfillmentInboundShipmentItem(
                    inboundShipmentToken = container.inboundShipmentToken,
                    inboundShipmentContainerToken = container.token,
                    vendorInventoryId = vendorInventoryId,
                    expectedQuantity = expectedQuantity,
                    productOptionToken = productOptionToken,
                    productToken = productToken,
                    vendorSku = vendorSku,
                    vendorProductName = vendorProductName,
                    receivedQuantity = receivedQuantity,
                    stowedQuantity = stowedQuantity,
                    lotNumber = lotNumber,
                    lotExpirationDate = lotExpirationDate,
                ),
            )
        }
    }
}
