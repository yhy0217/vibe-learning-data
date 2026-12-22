package com.faire.carts.persistence

import com.faire.carts.CartsBrandCartEvent
import com.faire.carts.LeanBrandCart
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.common.filterIf
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.PublishableEntity
import com.faire.core.time.Clock
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.ServiceOwnedEntity
import com.faire.persistence.WriteSession
import com.faire.proto.carts.BrandCart
import com.faire.proto.carts.BrandCartWithoutItemsField
import com.faire.proto.data.FulfilledByFaireBenefitsType
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.IdClass
import javax.persistence.JoinColumn
import javax.persistence.JoinColumns
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@ServiceOwnedEntity
@LoggedEntity
@Entity
@Table(name = "brand_carts")
@IdClass(DbBrandCart.PrimaryKey::class)
internal class DbBrandCart internal constructor() :
    DbExposedEntity<BRAND_CART>,
    DbTimestampedEntity(),
    Wireable<BrandCartWithoutItemsField>,
    PublishableEntity<CartsBrandCartEvent> {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbBrandCart> {
        // The actual PK in cockroach is (cart_token, token).
        @Column(name = "token")
        private lateinit var token: Token<BRAND_CART>
    }

    @javax.persistence.Id
    override lateinit var token: Token<BRAND_CART>

    // Synced from backend to ensure continuity of entity_change_log
    @Column
    override lateinit var id: Id<DbBrandCart>

    @Column
    @Version
    override var version: Long = 0
        protected set

    // Initially, we want to replicate `createdAt` from backend, so we don't inherit from DbTimestampedEntity here
    @Column(updatable = false)
    override lateinit var createdAt: DateTime

    @Column
    override lateinit var updatedAt: DateTime

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cart_token", referencedColumnName = "token", insertable = false, updatable = false)
    var cart: DbCart? = null

    @Column(name = "cart_token", nullable = false)
    lateinit var cartToken: Token<CART>

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "brand_cart_token")
    private var _items: MutableList<DbCartItem> = mutableListOf()

    @OneToMany(fetch = FetchType.LAZY, targetEntity = DbBrandCartCollaborator::class)
    @JoinColumn(name = "brand_cart_token")
    @Suppress("UnusedPrivateProperty") // Used for Hibernate queries
    private var brandCartCollaborators: List<DbBrandCartCollaborator> = listOf()

    @OneToMany(fetch = FetchType.LAZY, targetEntity = DbBrandCartReviewEvent::class)
    @JoinColumn(name = "brand_cart_token")
    @Suppress("UnusedPrivateProperty") // Used for Hibernate queries
    private var brandCartReviewEvents: List<DbBrandCartReviewEvent> = listOf()

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumns(
        JoinColumn(name = "token", referencedColumnName = "token", insertable = false, updatable = false),
        JoinColumn(name = "cart_token", referencedColumnName = "cart_token", insertable = false, updatable = false),
    )
    @Suppress("UnusedPrivateProperty") // Used for Hibernate queries
    private val brandCartDetails: DbBrandCartDetails? = null

    val items: List<DbCartItem>
        get() = this._items

    fun addItem(newItem: DbCartItem) {
        _items.add(newItem)
        if (newItem.quantity > 0) {
            updateItemTrackersAddingItem(newItem)
        }
    }

    @Column(name = "brand_token", nullable = false, updatable = false)
    lateinit var brandToken: Token<BRAND>

    @Column(name = "retailer_token")
    var retailerToken: Token<RETAILER>? = null

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var state: BrandCart.State
        protected set

    @Column
    var checkedOutAt: DateTime? = null
        protected set

    @Column
    var requestedShipDate: DateTime? = null

    @Column
    var eligibleForInsider: Boolean = false
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var fulfilledByFaireBenefitsType: FulfilledByFaireBenefitsType? = null

    @Suppress("unused")
    val hasFulfilledByFaireBenefits: Boolean
        get() = fulfilledByFaireBenefitsType == FulfilledByFaireBenefitsType.FULFILLED_BY_FAIRE_LAUNCH_BENEFITS

    fun setEligibleForInsider() {
        eligibleForInsider = true
    }

    fun updateState(savedForLater: Boolean): Boolean {
        check(checkedOutAt == null) { "Cannot update state of a checkedOut brand cart $token." }

        val oldState = state
        if (savedForLater) {
            state = BrandCart.State.SAVED_FOR_LATER
            requestedShipDate = null
        } else {
            state = BrandCart.State.ACTIVE
        }
        return oldState != state
    }

    fun markCheckedOut(dateTime: DateTime) {
        state = BrandCart.State.CHECKED_OUT
        checkedOutAt = dateTime
    }

    fun getItems(includeDeleted: Boolean = false): List<DbCartItem> {
        return items.asSequence()
            .filterIf(!includeDeleted) { it.quantity > 0 }
            .toList()
    }

    @Column
    var lastItemAddedAt: DateTime? = null

    @Column
    var hasPositiveQuantityItem: Boolean = false

    // number of non deleted (positive quantity) items in the brand cart
    @Column
    var itemCount: Long = 0

    fun onItemQuantityUpdated(updatedItem: DbCartItem, oldQuantity: Long) {
        require(updatedItem.brandCart.token == this.token)

        // Item is being re-added
        if (oldQuantity == 0L && updatedItem.quantity > 0L) {
            updateItemTrackersAddingItem(updatedItem)
            // Item is being removed
        } else if (oldQuantity > 0L && updatedItem.quantity == 0L) {
            itemCount -= 1

            // These calculations should be improved once itemCount is fully rolled out and accurate
            val items = this.getItems(includeDeleted = true)
            this.hasPositiveQuantityItem = items.any { item -> item.quantity > 0 }
            this.lastItemAddedAt = items.maxOfOrNull { it.addedToCartAt }

            if (items.none { it.shippingRequestable }) {
                this.requestedShipDate = null
            }
            if (!this.hasPositiveQuantityItem) {
                // assure that the brand cart is back to active state when it is empty
                this.updateState(savedForLater = false)
            }
        }
    }

    fun onItemMovedOutOfSavedForLater(updatedItem: DbCartItem) {
        require(updatedItem.brandCart.token == this.token)
        this.lastItemAddedAt = updatedItem.addedToCartAt
    }

    private fun updateItemTrackersAddingItem(updatedItem: DbCartItem) {
        this.itemCount += 1
        this.hasPositiveQuantityItem = true
        this.lastItemAddedAt = updatedItem.addedToCartAt
    }

    @Column
    var nudgeShowTime: DateTime? = null

    /**
     * Timestamp of the most recent [PushNotificationType.BRAND_CART_READY_FOR_CHECKOUT] push sent for this brand cart.
     *
     * Dedicated to the push notification flow; intentionally separate from [nudgeShowTime], which is owned by the
     * in-app modal flow (`AbandonedBrandCartNudgeManager`). Reusing the same field across both surfaces would let one
     * suppress the other — a subtle cross-surface bug.
     *
     * Retailer-level dedupe is enforced by reading `MAX(lastReadyForCheckoutPushSentAt)` across all of a retailer's
     * brand carts at eligibility-check time.
     */
    @Column(name = "last_ready_for_checkout_push_sent_at")
    var lastReadyForCheckoutPushSentAt: DateTime? = null

    @Column
    lateinit var lastUpdatedByRetailerAt: DateTime

    @Column
    var lastMovedBySystemAt: DateTime? = null

    @Column
    var hasActiveRemovalResolution: Boolean = false

    override fun parentEntities(): List<DbEntity> = listOf()

    override fun toWire(wireAdapter: WireAdapter): BrandCartWithoutItemsField {
        val brandCart = BrandCart(
            token = token.id,
            brandToken = brandToken.id,
            state = state,
            checkedOutAt = checkedOutAt?.millis,
            requestedShipDate = requestedShipDate?.millis,
            eligibleForInsider = eligibleForInsider,
            lastUpdatedByRetailerAt = lastUpdatedByRetailerAt.millis,
            nudgeAcknowledgedAt = nudgeShowTime?.millis,
            lastItemAddedAt = lastItemAddedAt?.millis,
            fulfilledByFaireBenefitsType = fulfilledByFaireBenefitsType,
        )

        return BrandCartWithoutItemsField(brandCart)
    }

    override fun getEvent(wireAdapter: WireAdapter): CartsBrandCartEvent {
        return CartsBrandCartEvent(
            token = token,
            version = version,
            brandToken = brandToken,
            cartToken = cartToken,
            retailerToken = retailerToken,
            state = state,
            hasPositiveQuantityItem = hasPositiveQuantityItem,
            lastItemAddedAt = lastItemAddedAt,
            lastUpdatedByRetailerAt = lastUpdatedByRetailerAt,
            itemCount = itemCount,
            createdAt = createdAt,
            checkedOutAt = null,
            requestedShipDate = null,
            eligibleForInsider = null,
            nudgeShowTime = null,
        )
    }

    fun toLeanBrandCart(): LeanBrandCart {
        return LeanBrandCart(
            token = this.token,
            brandToken = this.brandToken,
            lastItemAddedAt = this.lastItemAddedAt,
            lastUpdatedByRetailerAt = this.lastUpdatedByRetailerAt,
            fbfBenefitsType = this.fulfilledByFaireBenefitsType,
        )
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val clock: Clock,
        private val faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker,
    ) {
        fun create(
            session: WriteSession,
            token: Token<BRAND_CART>,
            dbCart: DbCart,
            brandToken: Token<BRAND>,
            savedForLater: Boolean = false,
            fulfilledByFaireStatus: FulfilledByFaireStatusType,
        ): DbBrandCart {
            val dbBrandCart = DbBrandCart().apply {
                id = Id.generate()
                this.token = token
                cart = dbCart
                cartToken = dbCart.token
                retailerToken = dbCart.retailerToken
                // temporary, real value determined during updateState
                this.state = BrandCart.State.STATE_UNKNOWN
                this.brandToken = brandToken
                this.checkedOutAt = null
                this.lastUpdatedByRetailerAt = clock.currentDateTime()
                this.fulfilledByFaireBenefitsType =
                    faireFulfillmentEligibilityChecker.getFbfBenefitsTypeFromStatusType(fulfilledByFaireStatus)
            }
            dbBrandCart.updateState(savedForLater)

            session.save(dbBrandCart)
            return dbBrandCart
        }
    }
}

// Returns map of brand tokens to their corresponding requested ship dates.
// Should be kept in sync with [Collection<BrandCartData>.getRequestedShipDates]
internal fun Collection<DbBrandCart>.getRequestedShipDates(): Map<String, Long> {
    return mapNotNull { brandCart ->
        brandCart.requestedShipDate?.let { brandCart.brandToken.id to it.millis }
    }
        .toMap()
}
