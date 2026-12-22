package com.faire.shipping.fulfillment.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.shipments.FulfillmentProductVendorMatchesEvent
import com.faire.shipments.events.DbShippingMigratingReplicatedEntity
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentProductVendorMatchesQueries
import com.faire.shipping.migrations.infra.ProductTokenShippingDbMigrationConfiguration.ProductTokenedMigratingEntity
import com.faire.shipping.proto.FulfillmentProductVendorMatch
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Convert
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

/**
 * Stores the mapping between Faire products / options and fulfillment vendor product / inventory IDs.
 */
@YawnEntity
@Entity
@Table(name = "fulfillment_product_vendor_matches")
@LoggedEntity
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
class DbFulfillmentProductVendorMatches internal constructor() :
    DbTimestampedEntity(),
    DbExposedEntity<FULFILLMENT_PRODUCT_VENDOR_MATCHES>,
    DbEntity,
    Wireable<FulfillmentProductVendorMatch>,
    DbShippingMigratingReplicatedEntity<FulfillmentProductVendorMatchesEvent>,
    ProductTokenedMigratingEntity {

    @Transient
    override var sourceVersion: Long = 0

    @Transient
    override var wasReplicated: Boolean = false

    override fun sync(event: FulfillmentProductVendorMatchesEvent) = Unit

    override fun initialize(session: WriteSession, event: FulfillmentProductVendorMatchesEvent): Unit =
        error("Replication not implemented for ${this::class.simpleName}")

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>
        protected set

    @Transient
    override val id: Id<DbFulfillmentProductVendorMatches> = Id.of(0)

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var fulfillmentVendor: FulfillmentVendor
        protected set

    @Column(nullable = false)
    override lateinit var productToken: Token<PRODUCT>
        protected set

    /**
     * If `null`, this mapping applies to the base product (no specific option).
     */
    @Column
    var productOptionToken: Token<PRODUCT_OPTION>? = null
        protected set

    /**
     * The fulfillment vendor's unique identifier for the product / option.
     */
    @Column(nullable = false, length = 255)
    lateinit var vendorProductId: String
        protected set

    /**
     * The fulfillment vendor's unique identifier for the inventory item.
     * Some vendors (e.g. ShipBob) differentiate between conceptual products and physical inventory items, as multiple products
     * could map to the same inventory item (ex. same product is uploaded from Shopify and another source).
     * If the vendor does not have a separate inventory identifier, this will be the same as [vendorProductId].
     */
    @Column(nullable = false, length = 255)
    lateinit var vendorInventoryId: String
        protected set

    /**
     * The last time this Faire product / option was synced with the fulfillment vendor.
     */
    @Column(nullable = false)
    lateinit var lastSyncedAt: DateTime
        protected set

    @Version
    @Column
    var version: Long = 0L
        protected set

    @Column
    var isDeleted: Boolean = false
        protected set

    @Column(name = "prepack_recipe", length = 2048)
    @Convert(converter = PrepackRecipeConverter::class)
    var prepackRecipe: PrepackRecipe? = null
        protected set

    internal constructor(
        token: Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>,
        fulfillmentVendor: FulfillmentVendor,
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>?,
        vendorProductId: String,
        vendorInventoryId: String,
        lastSyncedAt: DateTime,
        prepackRecipe: PrepackRecipe? = null,
    ) : this() {
        this.token = token
        this.fulfillmentVendor = fulfillmentVendor
        this.productToken = productToken
        this.productOptionToken = productOptionToken
        this.vendorProductId = vendorProductId
        this.vendorInventoryId = vendorInventoryId
        this.lastSyncedAt = lastSyncedAt
        this.prepackRecipe = prepackRecipe
    }

    fun updateVendorIds(
        vendorProductId: String,
        vendorInventoryId: String,
        syncedAt: DateTime,
    ) {
        check(!isDeleted) { "Cannot update soft-deleted vendor match $token" }
        this.vendorProductId = vendorProductId
        this.vendorInventoryId = vendorInventoryId
        this.lastSyncedAt = syncedAt
    }

    fun softDeletePrepack() {
        checkNotNull(prepackRecipe) { "Cannot soft-delete non-prepack vendor match $token" }
        isDeleted = true
    }

    fun restorePrepack(syncedAt: DateTime) {
        checkNotNull(prepackRecipe) { "Cannot restore non-prepack vendor match $token" }
        check(isDeleted) { "Cannot restore active prepack vendor match $token" }
        isDeleted = false
        lastSyncedAt = syncedAt
    }

    override fun toWire(wireAdapter: WireAdapter): FulfillmentProductVendorMatch {
        return FulfillmentProductVendorMatch(
            token = token.id,
            fulfillmentVendor = fulfillmentVendor,
            productToken = productToken.id,
            productOptionToken = productOptionToken?.id,
            vendorProductId = vendorProductId,
            vendorInventoryId = vendorInventoryId,
            lastSyncedAt = lastSyncedAt.millis,
            isDeleted = isDeleted,
            version = version,
            createdAt = createdAt.millis,
            updatedAt = updatedAt.millis,
            prepackRecipe = prepackRecipe?.toCanonicalString(),
        )
    }

    @Singleton
    class Factory @Inject constructor() {
        fun create(
            session: WriteSession,
            fulfillmentVendor: FulfillmentVendor,
            productToken: Token<PRODUCT>,
            productOptionToken: Token<PRODUCT_OPTION>?,
            vendorProductId: String,
            vendorInventoryId: String,
            syncedAt: DateTime,
            token: Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES> = Token.generate(),
            prepackRecipe: PrepackRecipe? = null,
        ): DbFulfillmentProductVendorMatches {
            val dbFulfillmentProductVendorMatches = DbFulfillmentProductVendorMatches(
                token = token,
                fulfillmentVendor = fulfillmentVendor,
                productToken = productToken,
                productOptionToken = productOptionToken,
                vendorProductId = vendorProductId,
                vendorInventoryId = vendorInventoryId,
                lastSyncedAt = syncedAt,
                prepackRecipe = prepackRecipe,
            )

            return session.save(dbFulfillmentProductVendorMatches)
        }

        fun createOrUpdate(
            session: WriteSession,
            fulfillmentVendor: FulfillmentVendor,
            productToken: Token<PRODUCT>,
            productOptionToken: Token<PRODUCT_OPTION>?,
            vendorProductId: String,
            vendorInventoryId: String,
            syncedAt: DateTime,
        ): DbFulfillmentProductVendorMatches {
            val dbFulfillmentProductVendorMatches = FulfillmentProductVendorMatchesQueries.singleOrNullByProductAndOption(
                session = session,
                productToken = productToken,
                productOptionToken = productOptionToken,
                fulfillmentVendor = fulfillmentVendor,
            ) ?: return create(
                session = session,
                fulfillmentVendor = fulfillmentVendor,
                productToken = productToken,
                productOptionToken = productOptionToken,
                vendorProductId = vendorProductId,
                vendorInventoryId = vendorInventoryId,
                syncedAt = syncedAt,
            )

            dbFulfillmentProductVendorMatches.updateVendorIds(
                vendorProductId = vendorProductId,
                vendorInventoryId = vendorInventoryId,
                syncedAt = syncedAt,
            )

            return session.update(dbFulfillmentProductVendorMatches)
        }

        fun delete(
            session: WriteSession,
            dbFulfillmentProductVendorMatches: DbFulfillmentProductVendorMatches,
        ) {
            dbFulfillmentProductVendorMatches.isDeleted = true
            // Free up this row's slot on unq_fulfillment_vendor__product_option_token so a later reseed of the
            // same option token doesn't collide with this tombstone, even from a separate, later request.
            dbFulfillmentProductVendorMatches.productOptionToken = null
            session.update(dbFulfillmentProductVendorMatches)
        }
    }
}
