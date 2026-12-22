package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.FLASH_SALE
import com.faire.common.percentageToBps
import com.faire.common.toToken
import com.faire.core.cache.Cacheable
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCache
import com.faire.core.cache.WireCacheConfig
import com.faire.core.cache.refresh.RefreshWireCacheOnUpdate
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.discountedByBps
import com.faire.core.money.sumByFaireMoney
import com.faire.core.money.times
import com.faire.entity_version.child_entity.ExecuteParentUpdateOutOfBand
import com.faire.orders.flash_sales.FlashSaleEvent
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FlashSale
import com.faire.yawn.YawnEntity
import com.squareup.wire.ProtoAdapter
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.OneToMany
import javax.persistence.OneToOne
import javax.persistence.OrderBy
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "flash_sales")
@TagProductArea(ProductArea.FLASH_SALES)
@RefreshWireCacheOnUpdate
@ExecuteParentUpdateOutOfBand
internal class DbFlashSale internal constructor() :
    DbTimestampedEntity(),
    DbExposedEntity<FLASH_SALE>,
    DbReplicatedEntity<FlashSaleEvent>,
    Cacheable<FLASH_SALE, FlashSale> {

    // We aren't using `id`. This exists only to play nice with `DbEntity`
    @Transient
    override lateinit var id: Id<DbFlashSale>

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<FLASH_SALE>

    @Column
    @Version
    override var version: Long = 0
        protected set

    @Column(nullable = false)
    override var sourceVersion: Long = 0

    @Column
    var availableForSale: Boolean = false
        protected set

    @Column
    var sold: Boolean = false
        protected set

    @Column(nullable = false)
    lateinit var brandToken: Token<TokenType.BRAND>
        protected set

    @Column
    var startAt: DateTime? = null
        protected set

    @Column
    var expireAt: DateTime? = null
        protected set

    @Column
    var discountPercentage: Long? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var channel: FlashSale.Channel? = null
        protected set

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "flash_sale_token", referencedColumnName = "token")
    @OrderBy("token ASC")
    var items = mutableListOf<DbFlashSaleItem>()
        protected set

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "brand_squared_image_token")
    var brandSquaredImage: DbLayoutImage? = null
        protected set

    @Transient
    override var isDirty: Boolean = false
        protected set

    override fun incVersion() {
        version++
    }

    override fun protoAdapter(): ProtoAdapter<FlashSale> = FlashSale.ADAPTER

    override fun initialize(session: WriteSession, event: FlashSaleEvent) {
        token = event.token
    }

    override fun sync(event: FlashSaleEvent) {
        sold = event.sold
        brandToken = event.brandToken
        token = event.token
        availableForSale = event.availableForSale
        discountPercentage = event.discountPercentage
        startAt = event.startAt
        expireAt = event.expireAt
        channel = event.channel
        sourceVersion = event.version
    }

    override fun syncChildEntities(session: WriteSession, event: FlashSaleEvent) {
        super.syncChildEntities(session, event)

        brandSquaredImage = DbLayoutImage.syncImage(
            session = session,
            currentImage = brandSquaredImage,
            newImage = event.brandSquaredImage,
        )

        session.flush()
    }

    override fun getCacheName(): String = WIRE_CACHE_NAME

    override fun setDirty() {
        isDirty = true
    }

    override fun toWire(wireAdapter: WireAdapter): FlashSale {
        wireAdapter.validateContext()

        val originalPrice = costBeforeDiscounts()
        val discountedPrice = costAfterDiscounts(discountPercentage ?: 0L)
        // Mirror monolith's DbFlashSale.toWire(): prefer the brand's squared image (the avatar) and fall back to the
        // first item's product image. Used as ImageGalleryTile.avatarImage.image downstream.
        val avatarImage = brandSquaredImage?.toWire(wireAdapter)
            ?: items.firstOrNull()?.productImage?.toWire(wireAdapter)
        return FlashSale(
            token = token.id,
            brandToken = brandToken.id,
            availableForSale = availableForSale,
            sold = sold,
            startAt = startAt?.millis,
            expireAt = expireAt?.millis,
            discountPercentage = discountPercentage,
            originalPriceCents = originalPrice.amountCents,
            originalPrice = originalPrice,
            priceCents = discountedPrice.amountCents,
            price = discountedPrice,
            channel = channel,
            version = version,
            items = items.map { wireAdapter.toWire(it) },
            image = avatarImage,
            createdAt = createdAt.millis,
        )
    }

    /** Returns the cost for the flash sale before any discount is applied. */
    private fun costBeforeDiscounts(): FaireMoney {
        val currency = items.firstOrNull()?.currency ?: USD
        return items.sumByFaireMoney(currency) { it.wholesalePrice * it.quantity }
    }

    /** Returns the cost for the given flash sale after the discount. */
    private fun costAfterDiscounts(discountPercentageToUse: Long): FaireMoney {
        return costBeforeDiscounts().discountedByBps(discountPercentageToUse.percentageToBps())
    }

    companion object {
        const val WIRE_CACHE_NAME = "wire-cache:layout:layout-flash-sales"
        private val WIRE_CACHE_LEVELS = setOf(
            WireCache.Companion.CacheLevel.Redis,
            WireCache.Companion.CacheLevel.Rds,
        )

        val WIRE_CACHE_CONFIG = WireCacheConfig(
            name = WIRE_CACHE_NAME,
            size = 100_000L,
            levels = WIRE_CACHE_LEVELS,
            isLocalizable = false,
        )

        fun WireCache.getFlashSalesByTokens(
            flashSaleTokens: Collection<Token<FLASH_SALE>>,
        ): Map<Token<FLASH_SALE>, FlashSale> {
            return getEntitiesBatchedString(
                WIRE_CACHE_NAME,
                DbFlashSale::class.java,
                FlashSale.ADAPTER,
                flashSaleTokens.map { it.id },
            ).mapKeys { it.key.toToken() }
        }
    }
}
