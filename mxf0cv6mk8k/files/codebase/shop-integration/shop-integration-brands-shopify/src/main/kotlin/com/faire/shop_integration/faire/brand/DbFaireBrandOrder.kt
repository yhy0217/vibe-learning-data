package com.faire.shop_integration.faire.brand

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.FreeShippingInformation
import com.faire.shop_integration.faire.DbFaireAddress
import com.faire.shop_integration.faire.brand.FaireBrandOrderExternalState.DELIVERED
import com.faire.shop_integration.faire.brand.FaireBrandOrderExternalState.IN_TRANSIT
import com.faire.yawn.YawnEntity
import java.time.Instant
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.OrderBy
import javax.persistence.Table

@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
@Suppress("EntityClassMustHaveVersionOrBeImmutable")
@Entity
@YawnEntity
@Table(name = "faire_brand_orders")
internal class DbFaireBrandOrder() : DbEntity, DbTimestampedEntity(), SerializableForHibernateBugHHH7668 {

    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbFaireBrandOrder>

    @Column(nullable = false, updatable = false)
    lateinit var token: Token<BRAND_ORDER>
        protected set

    @Column(nullable = true, updatable = false)
    var original_brand_order_token: Token<BRAND_ORDER>? = null
        protected set

    @Column(nullable = false, updatable = false)
    lateinit var retailer_token: Token<RETAILER>
        protected set

    @Column(nullable = false, updatable = false)
    lateinit var brand_token: Token<BRAND>

    @OneToMany(fetch = FetchType.LAZY, mappedBy = "brand_order")
    @OrderBy("id")
    private var items: MutableList<DbFaireBrandOrderItem> = mutableListOf()

    fun getItems(includeDeleted: Boolean): List<DbFaireBrandOrderItem> {
        if (includeDeleted) {
            return items.toList()
        }

        return items.filter { !it.deleted }.toList()
    }

    fun setItems(newItems: List<DbFaireBrandOrderItem>) {
        items = newItems.toMutableList()
    }

    @OneToMany(fetch = FetchType.LAZY, mappedBy = "brandOrder")
    @OrderBy("id")
    private var shipments: MutableList<DbFaireBrandShipment> = mutableListOf()

    fun getShipments(includeDeleted: Boolean): List<DbFaireBrandShipment> {
        if (includeDeleted) {
            return shipments.toList()
        }

        return shipments.filter { !it.deleted }.toList()
    }

    fun setShipments(newShipments: List<DbFaireBrandShipment>) {
        shipments = newShipments.toMutableList()
    }

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var currency: CurrencyUnit

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var state: FaireBrandOrderExternalState

    @Column(updatable = false, nullable = false)
    lateinit var brand_contacted_at: Instant
        protected set

    @Column(nullable = true)
    var processing_at: Instant? = null

    @Column(nullable = false)
    lateinit var faire_updated_at: Instant

    @Column(nullable = true)
    var expected_ship_date: Instant? = null

    @Column(nullable = true)
    var requested_ship_date: Instant? = null

    @Column(nullable = true)
    var retailer_first_name: String? = null

    @Column(nullable = true)
    var retailer_last_name: String? = null

    @Column(nullable = true)
    var retailerEmail: String? = null

    @Column(nullable = true)
    var retailerPhoneNumber: String? = null

    @Column(nullable = false)
    var shareRetailerEmailOptIn: Boolean = false

    @OneToMany(fetch = FetchType.LAZY, mappedBy = "brand_order")
    private var discounts: MutableSet<DbFaireDiscount>? = null

    fun getDiscounts(includeDeleted: Boolean): Set<DbFaireDiscount> {
        return getDiscountsHelper(includeDeleted) ?: setOf()
    }

    fun setDiscounts(newDiscounts: Set<DbFaireDiscount>) {
        discounts = newDiscounts.toMutableSet()
    }

    // total commission amount cents
    @Column(nullable = true)
    var commission_cents: Long? = null

    // commission rate bps
    @Column(nullable = true)
    var commission_bps: Long? = null

    // commission amount cents from rate bps part
    // Initially when pushing Shopify order, we wanted to display commissionRateAmountCents and commissionBaseCents
    // as separate line items. However, we pushed back due to this field need to be backfilled.
    // Currently we push Shopify order with total commission (commission_cents)
    // and commissionBaseCents in the same line item
    @Column(nullable = true)
    var commissionRateAmountCents: Long? = null

    @Column(nullable = false)
    var isPreorder: Boolean = false

    // commission amount cents from flat fee part
    @Column(nullable = true)
    var commissionBaseCents: Long? = null

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn
    lateinit var billingAddress: DbFaireAddress

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn
    lateinit var shippingAddress: DbFaireAddress

    @Column
    @Enumerated(EnumType.STRING)
    var cancelReason: BrandOrder.CancelReason? = null

    @Column(nullable = true)
    var payoutFeeCents: Long? = null

    @Column(nullable = true)
    var payoutFeeBps: Long? = null

    @Column(nullable = true)
    var payoutFeeBaseCents: Long? = null

    @Column
    var brandInsiderPartnerShippingCostCents: Long? = null

    @Column
    var estimatedShippingCostCents: Long? = null

    @Column
    var brandInsiderPartnerWillingnessToPay: Long? = null

    @Column
    @Enumerated(EnumType.STRING)
    var freeShippingReason: FreeShippingInformation.FreeShippingReason? = null

    /**
     * Mirrors [BrandOrder.FulfilledBy] from the monolith's `DbBrandOrder.fulfilledBy`.
     *
     * Nullable because we are introducing the column without a backfill; rows that
     * existed before this column was added remain `null` until the next pull from
     * the internal API.
     */
    @Column
    @Enumerated(EnumType.STRING)
    var fulfilledBy: BrandOrder.FulfilledBy? = null

    /** The latest version in the owning service of this entity. */
    @Column
    var sourceVersion: Long = 0

    constructor(
        token: Token<BRAND_ORDER>,
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        state: FaireBrandOrderExternalState,
        currency: CurrencyUnit,
        brandContactedAt: Instant,
        processingAt: Instant?,
        faireUpdatedAt: Instant,
        commissionCents: Long?,
        commissionBps: Long?,
        commissionRateAmountCents: Long?,
        commissionBaseCents: Long?,
        payoutFeeCents: Long?,
        payoutFeeBps: Long?,
        payoutFeeBaseCents: Long?,
        expectedShipDate: Instant?,
        requestedShipDate: Instant?,
        retailerFirstName: String?,
        retailerLastName: String?,
        retailerEmail: String?,
        retailerPhoneNumber: String?,
        shareRetailerEmailOptIn: Boolean,
        originalBrandOrderToken: Token<BRAND_ORDER>?,
        isPreorder: Boolean?,
        dbBillingAddress: DbFaireAddress,
        dbShippingAddress: DbFaireAddress,
        cancelReason: BrandOrder.CancelReason?,
        sourceVersion: Long,
        brandInsiderPartnerShippingCostCents: Long?,
        estimatedShippingCostCents: Long?,
        brandInsiderPartnerWillingnessToPay: Long?,
        freeShippingReason: FreeShippingInformation.FreeShippingReason?,
        fulfilledBy: BrandOrder.FulfilledBy?,
    ) : this() {
        this.token = token
        this.retailer_token = retailerToken
        this.brand_token = brandToken
        this.state = state
        this.currency = currency
        this.brand_contacted_at = brandContactedAt
        this.processing_at = processingAt
        this.faire_updated_at = faireUpdatedAt
        this.commission_cents = commissionCents
        this.commission_bps = commissionBps
        this.commissionRateAmountCents = commissionRateAmountCents
        this.commissionBaseCents = commissionBaseCents
        this.payoutFeeCents = payoutFeeCents
        this.payoutFeeBps = payoutFeeBps
        this.payoutFeeBaseCents = payoutFeeBaseCents
        this.expected_ship_date = expectedShipDate
        this.requested_ship_date = requestedShipDate
        this.retailer_first_name = retailerFirstName
        this.retailer_last_name = retailerLastName
        this.retailerEmail = retailerEmail
        this.retailerPhoneNumber = retailerPhoneNumber
        this.shareRetailerEmailOptIn = shareRetailerEmailOptIn
        this.original_brand_order_token = originalBrandOrderToken
        this.isPreorder = isPreorder ?: false
        this.billingAddress = dbBillingAddress
        this.shippingAddress = dbShippingAddress
        this.cancelReason = cancelReason
        this.sourceVersion = sourceVersion
        this.brandInsiderPartnerShippingCostCents = brandInsiderPartnerShippingCostCents
        this.brandInsiderPartnerWillingnessToPay = brandInsiderPartnerWillingnessToPay
        this.estimatedShippingCostCents = estimatedShippingCostCents
        this.freeShippingReason = freeShippingReason
        this.fulfilledBy = fulfilledBy
    }

    private fun getDiscountsHelper(includeDeleted: Boolean): Set<DbFaireDiscount>? {
        if (includeDeleted) {
            return discounts?.toSet()
        }

        return discounts?.filter { !it.deleted }?.toSet()
    }

    companion object {
        val SHIPPED_EXTERNAL_STATES: Set<FaireBrandOrderExternalState> = setOf(
            IN_TRANSIT,
            DELIVERED,
        )
    }
}
