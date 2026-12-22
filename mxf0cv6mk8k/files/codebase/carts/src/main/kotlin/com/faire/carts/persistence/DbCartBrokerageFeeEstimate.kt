package com.faire.carts.persistence

import com.faire.carts.BrokerageFeeEvent
import com.faire.carts.proto.BrokerageFeeEstimate
import com.faire.carts.proto.BrokerageFeeSource
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_BROKERAGE_FEE_ESTIMATE
import com.faire.common.mapNotNullToSet
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.FaireMoney
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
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
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

/**
 * Replicated from backend, not owned by carts service.
 */
@YawnEntity
@TagProductArea(ProductArea.SHIPPING)
@Entity
@Table(name = "cart_brokerage_fee_estimates")
@IdClass(DbCartBrokerageFeeEstimate.PrimaryKey::class)
internal class DbCartBrokerageFeeEstimate internal constructor() :
    DbExposedEntity<CART_BROKERAGE_FEE_ESTIMATE>,
    DbTimestampedEntity(),
    Wireable<BrokerageFeeEstimate> {

    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbCartBrokerageFeeEstimate> {
        @Suppress("UnusedPrivateProperty")
        @Column(name = "token")
        private lateinit var token: Token<CART_BROKERAGE_FEE_ESTIMATE>
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<CART_BROKERAGE_FEE_ESTIMATE>
        protected set

    @Transient
    override val id: Id<DbCartBrokerageFeeEstimate> = Id.of(0L)

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    var sourceVersion: Long = 0
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cart_token", referencedColumnName = "token", insertable = false, updatable = false)
    lateinit var cart: DbCart
        protected set

    @Column(name = "cart_token", nullable = false, updatable = false)
    lateinit var cartToken: Token<CART>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "brand_token", referencedColumnName = "token", insertable = false, updatable = false)
    lateinit var brand: DbBrand
        protected set

    @Column(name = "brand_token", nullable = false, updatable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(name = "cart_items_hash", nullable = false, updatable = false)
    lateinit var cartItemsHash: String
        protected set

    @Column(nullable = false)
    protected var estimatedBrokerageFeeMinor: Long = 0

    @Column(nullable = false)
    protected lateinit var estimatedBrokerageFeeCurrency: CurrencyUnit

    val estimatedBrokerageFee: FaireMoney
        get() = moneyOf(estimatedBrokerageFeeMinor, estimatedBrokerageFeeCurrency)

    @Column(nullable = false)
    lateinit var lastEstimatedAt: DateTime
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var estimatePolicy: BrokerageFeeSource
        protected set

    @Column(nullable = false)
    var isDeferred: Boolean = false
        protected set

    override fun toWire(wireAdapter: WireAdapter): BrokerageFeeEstimate {
        return BrokerageFeeEstimate(
            expectedFee = estimatedBrokerageFee,
            source = estimatePolicy,
            isDeferred = isDeferred,
        )
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun syncOrCreate(
            session: WriteSession,
            events: List<BrokerageFeeEvent>,
        ): Set<DbCartBrokerageFeeEstimate> {
            if (events.isEmpty()) return setOf()

            // If multiple events have same (cart, brand, hash), keep only latest version to avoid errors
            val latestEventsByKey = events
                .groupBy { Triple(it.cartToken, it.brandToken, it.cartItemsHash) }
                .mapValues { (_, events) -> events.maxBy { it.sourceVersion } }

            return latestEventsByKey.values.mapNotNullToSet { event ->
                val existing = session.createYawnCriteria(DbCartBrokerageFeeEstimateTable) { estimate ->
                    addEq(estimate.cartToken, event.cartToken)
                    addEq(estimate.brandToken, event.brandToken)
                    addEq(estimate.cartItemsHash, event.cartItemsHash)
                }.uniqueResult()

                if (existing != null && event.sourceVersion <= existing.sourceVersion) return@mapNotNullToSet null

                val dbBrokerageFeeEstimate = existing ?: DbCartBrokerageFeeEstimate().apply {
                    token = event.token
                    cartToken = event.cartToken
                    brandToken = event.brandToken
                    cartItemsHash = event.cartItemsHash
                }
                dbBrokerageFeeEstimate.apply {
                    sourceVersion = event.sourceVersion
                    estimatedBrokerageFeeMinor = event.estimatedBrokerageFeeMinor
                    estimatedBrokerageFeeCurrency = event.currency
                    estimatePolicy = event.source
                    isDeferred = event.isDeferred
                    lastEstimatedAt = event.lastEstimatedAt
                }
                session.save(dbBrokerageFeeEstimate)
            }
        }
    }
}
