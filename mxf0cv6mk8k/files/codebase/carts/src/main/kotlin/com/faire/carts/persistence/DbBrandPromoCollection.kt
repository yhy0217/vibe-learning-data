package com.faire.carts.persistence

import com.faire.brand.promos.BrandPromoCollectionEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.core.cache.Cacheable
import com.faire.core.cache.WireCache
import com.faire.core.cache.WireCacheConfig
import com.faire.core.cache.getProtoAdapter
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.protos.BrandPromoCollectionWireable
import com.faire.persistence.ChildEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.promotional_events.PromotionalEventKey
import com.faire.proto.common.PromotionalEventType
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.BrandPromoCollection.RetailerAudience
import com.faire.yawn.YawnEntity
import com.squareup.wire.ProtoAdapter
import org.hibernate.annotations.NotFound
import org.hibernate.annotations.NotFoundAction
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.IdClass
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "brand_promo_collections")
@IdClass(DbBrandPromoCollection.PrimaryKey::class)
internal class DbBrandPromoCollection :
    DbReplicatedEntity<BrandPromoCollectionEvent>,
    DbExposedEntity<BRAND_PROMO_COLLECTION>,
    ChildEntity,
    BrandPromoCollectionWireable,
    Cacheable<BRAND_PROMO_COLLECTION, BrandPromoCollection> {
    @Transient
    override val id: Id<DbBrandPromoCollection> = Id.of(0)

    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbBrandPromoCollection> {
        @Column
        private lateinit var token: Token<BRAND_PROMO_COLLECTION>
    }

    @javax.persistence.Id
    override lateinit var token: Token<BRAND_PROMO_COLLECTION>
        protected set

    @Column
    @Version
    override var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @ManyToOne(fetch = FetchType.LAZY)
    @NotFound(action = NotFoundAction.IGNORE)
    @JoinColumn(name = "brand_token", referencedColumnName = "token", insertable = false, updatable = false)
    var brand: DbBrand? = null

    @Column(name = "brand_token", updatable = false, nullable = false)
    override lateinit var brandToken: Token<BRAND>

    @Column
    @Enumerated(EnumType.STRING)
    override lateinit var type: BrandPromoCollection.Type
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    override lateinit var program: BrandPromoCollection.Program
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    override lateinit var state: BrandPromoCollection.State
        protected set

    @Column
    override lateinit var code: String
        protected set

    @Column(nullable = false)
    override lateinit var startAt: DateTime

    @Column(nullable = true)
    override var endAt: DateTime? = null

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    override var retailerAudience: RetailerAudience = RetailerAudience.ALL_RETAILERS

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    override var productShipAvailability: BrandPromoCollection.ProductShipAvailability =
        BrandPromoCollection.ProductShipAvailability.ALL_PRODUCTS
        protected set

    @Column(nullable = false)
    override var isBrandFunded: Boolean = true
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    override var promotionalEventType: PromotionalEventType? = null
        protected set

    @Column
    override var promotionalEventKey: PromotionalEventKey? = null
        protected set

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "brand_promo_collection_token", referencedColumnName = "token")
    protected val brandPromos: MutableSet<DbBrandPromo> = mutableSetOf()

    @Column(nullable = true)
    override var scheduledStartAt: DateTime? = null

    @Column(nullable = true)
    override var scheduledEndAt: DateTime? = null

    override val updatedAt: DateTime?
        get() = null // We aren't syncing this. Do we need it?

    override val productBasedCollectionToken: Token<PRODUCT_BASED_COLLECTION>?
        get() = null

    override fun getBrandPromos(): Collection<DbBrandPromo> = if (type == BrandPromoCollection.Type.TIERED) {
        brandPromos.sortedBy { it.orderIndex!! }
    } else {
        brandPromos
    }

    override fun sync(event: BrandPromoCollectionEvent) {
        token = event.token
        brandToken = event.brandToken
        type = event.type
        program = event.program
        state = event.state
        code = event.code
        startAt = event.startAt
        endAt = event.endAt
        retailerAudience = event.retailerAudience
        productShipAvailability = event.productShipAvailability
        isBrandFunded = event.isBrandFunded
        promotionalEventType = event.promotionalEventType
        promotionalEventKey = event.promotionalEventKey?.let { PromotionalEventKey(it) }
        scheduledStartAt = event.scheduledStartAt
        scheduledEndAt = event.scheduledEndAt
    }

    override fun syncChildEntities(session: WriteSession, event: BrandPromoCollectionEvent) {
        val promosToSave = mutableSetOf<DbBrandPromo>()
        for (existingPromo in brandPromos) {
            val matchedPromo = event.brandPromos.singleOrNull { it.token == existingPromo.token }
            if (matchedPromo != null) {
                existingPromo.sync(matchedPromo)
                existingPromo.syncChildEntities(session, matchedPromo)
                promosToSave.add(existingPromo)
            } else {
                for (discountAmount in existingPromo.discountAmounts) {
                    session.delete(discountAmount)
                }
                session.flush()
                session.delete(existingPromo)
                session.flush()
            }
        }
        for (newPromo in event.brandPromos) {
            if (brandPromos.firstOrNull { it.token == newPromo.token } == null) {
                val dbBrandPromo = DbBrandPromo()
                dbBrandPromo.brandPromoCollection = this
                dbBrandPromo.sync(newPromo)
                session.save(dbBrandPromo)
                dbBrandPromo.syncChildEntities(session, newPromo)
                promosToSave.add(dbBrandPromo)
            }
        }
        brandPromos.clear()
        brandPromos.addAll(promosToSave)
    }

    override fun initialize(session: WriteSession, event: BrandPromoCollectionEvent) = Unit

    override fun parentEntities(): List<DbEntity> {
        return listOfNotNull(brand)
    }

    @Transient
    override var isDirty = false
        protected set

    override fun setDirty() {
        isDirty = true
    }

    override fun incVersion() {
        version++
    }

    override fun getCacheName(): String = WIRE_CACHE_NAME

    override fun protoAdapter(): ProtoAdapter<BrandPromoCollection> = getProtoAdapter()

    companion object {
        const val WIRE_CACHE_NAME = "wire-cache-carts:brand-promo-collections"
        val WIRE_CACHE_CONFIG = WireCacheConfig(
            name = WIRE_CACHE_NAME,
            size = 100_000L,
            levels = setOf(
                WireCache.Companion.CacheLevel.Mem,
                WireCache.Companion.CacheLevel.Redis,
                WireCache.Companion.CacheLevel.Rds,
            ),
        )
    }
}
