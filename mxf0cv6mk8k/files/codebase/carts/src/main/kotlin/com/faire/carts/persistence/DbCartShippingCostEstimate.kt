package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_SHIPPING_COST_ESTIMATE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.currencyUnit
import com.faire.core.money.moneyOf
import com.faire.core.protos.ShippingWindow
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.ServiceOwnedEntity
import com.faire.persistence.WriteSession
import com.faire.proto.data.EstimatedShippingCostSource
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FreeShippingInformation
import com.faire.proto.data.ShippingCostEstimate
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

@YawnEntity
@TagProductArea(ProductArea.CART)
@ServiceOwnedEntity
@Entity
@Table(name = "cart_shipping_cost_estimates")
@IdClass(DbCartShippingCostEstimate.PrimaryKey::class)
internal class DbCartShippingCostEstimate internal constructor() :
    DbExposedEntity<CART_SHIPPING_COST_ESTIMATE>,
    DbTimestampedEntity() {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbCartShippingCostEstimate> {
        @Suppress("UnusedPrivateProperty")
        @Column(name = "token")
        private lateinit var token: Token<CART_SHIPPING_COST_ESTIMATE>
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<CART_SHIPPING_COST_ESTIMATE>

    @Transient
    override var id: Id<DbCartShippingCostEstimate> = Id.of(0L)

    @Column
    @Version
    var version: Long = 0
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cart_token", referencedColumnName = "token", insertable = false, updatable = false)
    lateinit var cart: DbCart

    @Column(name = "cart_token", nullable = false)
    lateinit var cartToken: Token<CART>

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "brand_token", referencedColumnName = "token", insertable = false, updatable = false)
    lateinit var brand: DbBrand

    @Column(name = "brand_token", nullable = false, updatable = false)
    lateinit var brandToken: Token<BRAND>

    @Column(name = "cart_items_hash", nullable = false)
    lateinit var cartItemsHash: String

    @Column(name = "shipping_window_start", nullable = true)
    var shippingWindowStart: DateTime? = null

    @Column(name = "shipping_window_duration")
    var shippingWindowDuration: Int? = null

    val shippingWindow: ShippingWindow?
        get() = ShippingWindow.from(shippingWindowStart?.millis, shippingWindowDuration?.toLong())

    @Column(name = "estimated_shipping_cost_minor", nullable = false)
    var estimatedShippingCostMinor: Long = 0

    @Column(name = "estimated_shipping_cost_currency", nullable = false)
    lateinit var estimatedShippingCostCurrency: CurrencyUnit

    val estimatedShippingCost: FaireMoney
        get() = moneyOf(estimatedShippingCostMinor, estimatedShippingCostCurrency)

    @Column(name = "last_estimated_at", nullable = false)
    lateinit var lastEstimatedAt: DateTime

    @Column
    @Enumerated(EnumType.STRING)
    var freeShippingReason: FreeShippingInformation.FreeShippingReason? = null

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var estimatePolicy: EstimatedShippingCostSource

    fun setEstimatedShippingCost(estimate: ShippingCostEstimate, estimatedAt: DateTime) {
        estimatedShippingCostMinor = estimate.expectedCost!!.amountCents!!
        estimatedShippingCostCurrency = estimate.expectedCost!!.currencyUnit()
        estimatePolicy = estimate.source!!
        lastEstimatedAt = estimatedAt
    }

    @Singleton
    class Factory @Inject constructor() {
        fun create(
            session: WriteSession,
            cartToken: Token<CART>,
            brandToken: Token<BRAND>,
            cartItemsHash: String,
            shippingWindow: ShippingWindow?,
            estimate: ShippingCostEstimate,
            estimatedAt: DateTime,
            freeShippingReason: FreeShippingInformation.FreeShippingReason?,
        ): DbCartShippingCostEstimate {
            require(estimate.expectedCost != null && estimate.expectedCost!!.amountCents!! >= 0L)

            val dbCartShippingCostEstimate = DbCartShippingCostEstimate()

            dbCartShippingCostEstimate.token = Token.generate()
            dbCartShippingCostEstimate.cartToken = cartToken
            dbCartShippingCostEstimate.brandToken = brandToken
            dbCartShippingCostEstimate.cartItemsHash = cartItemsHash
            dbCartShippingCostEstimate.shippingWindowStart = shippingWindow?.start
            dbCartShippingCostEstimate.shippingWindowDuration = shippingWindow?.durationDays
            dbCartShippingCostEstimate.freeShippingReason = freeShippingReason

            dbCartShippingCostEstimate.setEstimatedShippingCost(estimate, estimatedAt)

            session.save(dbCartShippingCostEstimate)

            return dbCartShippingCostEstimate
        }
    }
}
