package com.faire.carts.persistence

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.RETAILER
import com.faire.common.enumValueOrNull
import com.faire.common.mapToSet
import com.faire.core.event.DbReplicatedEntity
import com.faire.orders.events.BrandOrderEvent
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.proto.data.BrandDiscount
import com.faire.proto.data.BrandOrder.CreationReason
import com.faire.proto.data.BrandOrder.State
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.NotFound
import org.hibernate.annotations.NotFoundAction
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.EnumType.STRING
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.JoinColumns
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@Embeddable
internal data class BrandOrderId(
    @Column(name = "retailer_token", nullable = false, updatable = false)
    var retailerToken: Token<RETAILER>,

    @Column(name = "token", nullable = false, updatable = false)
    var token: Token<BRAND_ORDER>,

    @Transient
    override val id: Id<DbBrandOrder> = Id.of(0),
) : CompositeId<DbBrandOrder>

@YawnEntity
@LoggedEntity
@Entity
@Table(name = "brand_orders")
internal class DbBrandOrder :
    DbReplicatedEntity<BrandOrderEvent>,
    DbCompositeKeyEntity<BrandOrderId, DbBrandOrder>,
    DbExposedEntity<BRAND_ORDER> {
    @EmbeddedId
    override lateinit var cid: BrandOrderId
        protected set

    override val token: Token<BRAND_ORDER>
        get() = cid.token

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @ManyToOne(fetch = FetchType.LAZY)
    @NotFound(action = NotFoundAction.IGNORE)
    @JoinColumn(name = "brand_token", referencedColumnName = "token", insertable = false, updatable = false)
    var brand: DbBrand? = null

    @Column(name = "brand_token", updatable = false, nullable = false)
    lateinit var brandToken: Token<BRAND>

    @Column(nullable = false)
    @Enumerated(STRING)
    lateinit var state: State
        protected set

    @Column(updatable = false, nullable = false)
    var isSampleOrder: Boolean = false
        protected set

    @Column(nullable = false)
    var isElevateOrder: Boolean = false
        protected set

    @Column(updatable = false, nullable = false)
    lateinit var createdAt: DateTime
        protected set

    @Column(nullable = false)
    @Enumerated(value = STRING)
    lateinit var shippingAddressCountry: Country
        protected set

    @Column
    @Enumerated(value = STRING)
    var shipFromCountry: Country? = null
        protected set

    @Column(updatable = true)
    var originalPreorderShipDate: DateTime? = null
        protected set

    @Column
    var shippingAddressToken: Token<ADDRESS>? = null

    // TODO (jean): Make non-nullable after backfill
    @Column
    var isFaireSource: Boolean? = null
        protected set

    // TODO (jean): Make non-nullable after backfill
    @Column
    @Enumerated(STRING)
    var creationReason: CreationReason? = null
        protected set

    @OneToMany(fetch = FetchType.LAZY, orphanRemoval = true)
    @JoinColumns(
        JoinColumn(name = "retailer_token", referencedColumnName = "retailer_token", updatable = false),
        JoinColumn(name = "brand_order_token", referencedColumnName = "token", updatable = false),
    )
    var brandDiscounts: MutableList<DbBrandDiscount> = mutableListOf()
        protected set

    val isPreorder: Boolean
        get() = originalPreorderShipDate != null

    override fun sync(event: BrandOrderEvent) {
        cid = BrandOrderId(
            retailerToken = event.retailerToken,
            token = event.token,
        )
        brandToken = event.brandToken
        state = event.state
        isSampleOrder = event.isSampleOrder
        isElevateOrder = event.isElevateOrder
        createdAt = event.createdAt
        shippingAddressCountry = event.shippingAddressCountry
        shipFromCountry = event.shipFromCountry
        originalPreorderShipDate = event.originalPreorderShipDate
        shippingAddressToken = event.shippingAddressToken
        isFaireSource = event.isFaireSource
        creationReason = event.creationReason
    }

    override fun initialize(session: WriteSession, event: BrandOrderEvent) = Unit

    /**
     * Only [DbBrandDiscount.REPLICATED_TYPES] are replicated, since carts only needs to answer
     * "how much of this discount has already been consumed" for those types. A discount whose
     * type moves out of that set (or that orders no longer knows) is dropped like any other row
     * missing from the event.
     */
    override fun syncChildEntities(session: WriteSession, event: BrandOrderEvent) {
        val replicableDiscounts = event.brandDiscounts.mapNotNull { discountEvent ->
            enumValueOrNull<BrandDiscount.Type>(discountEvent.type)
                ?.takeIf { it in DbBrandDiscount.REPLICATED_TYPES }
                ?.let { discountEvent to it }
        }
        val eventDiscountTokens = replicableDiscounts.mapToSet { (discountEvent, _) -> discountEvent.token }

        val discountsToRemove = brandDiscounts.filter { it.token !in eventDiscountTokens }
        for (discount in discountsToRemove) {
            brandDiscounts.remove(discount)
            session.delete(discount)
        }
        if (discountsToRemove.isNotEmpty()) session.flush()

        val existingByToken = brandDiscounts.associateBy { it.token }
        for ((discountEvent, type) in replicableDiscounts) {
            if (discountEvent.token !in existingByToken) {
                brandDiscounts.add(DbBrandDiscount.Factory.create(session, this, discountEvent, type))
            }
        }
        for ((discountEvent, type) in replicableDiscounts) {
            existingByToken[discountEvent.token]?.sync(this, discountEvent, type)
        }
    }
}
