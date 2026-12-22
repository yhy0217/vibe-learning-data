package com.faire.layout.persistence

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.ORDER
import com.faire.common.TokenType.RETAILER
import com.faire.common.enumValueOrNull
import com.faire.core.event.DbReplicatedEntity
import com.faire.orders.events.BrandOrderEvent
import com.faire.persistence.DbEntityCollectionPersistor
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.BrandDiscount
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.Invoice
import com.faire.yawn.YawnEntity
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "brand_orders")
internal class DbBrandOrder : DbReplicatedEntity<BrandOrderEvent>, DbExposedEntity<BRAND_ORDER> {
    @Transient
    override var id: Id<DbBrandOrder> = Id.of(0)

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @javax.persistence.Id
    @Column(nullable = false)
    override lateinit var token: Token<BRAND_ORDER>

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "brand_token", referencedColumnName = "token", insertable = false, updatable = false)
    var brand: DbBrand? = null

    @Column(name = "brand_token", updatable = false, nullable = false)
    lateinit var brandToken: Token<BRAND>

    @Column(nullable = false)
    lateinit var retailerToken: Token<RETAILER>

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_token", referencedColumnName = "token", insertable = false, updatable = false)
    var order: DbOrder? = null

    @Column(name = "order_token")
    var orderToken: Token<ORDER>? = null
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var state: BrandOrder.State
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var invoiceState: Invoice.State? = null

    @Column(updatable = false, nullable = false)
    var isSampleOrder: Boolean = false

    @Column(nullable = false)
    var isElevateOrder: Boolean = false

    @Column(updatable = false, nullable = false)
    lateinit var sourceCreatedAt: DateTime

    @OneToMany(fetch = FetchType.LAZY, targetEntity = DbOrderItem::class)
    @JoinColumn(name = "brand_order_token", referencedColumnName = "token", insertable = false, updatable = false)
    var orderItems: Set<DbOrderItem> = setOf()

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "brand_order_token", referencedColumnName = "token")
    val brandDiscounts = mutableListOf<DbBrandDiscount>()

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "brand_order_token", referencedColumnName = "token", insertable = false, updatable = false)
    val currencyConversionRates = mutableListOf<DbBrandOrderCurrencyConversionRate>()

    @Column
    var deliveredAt: DateTime? = null
        protected set

    @Column
    var veryFirstOrderForBrand: Boolean? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var shippingAddressCountry: Country? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var shipFromCountry: Country? = null
        protected set

    @Column
    var shippingAddressToken: Token<ADDRESS>? = null
        protected set

    @Column
    var retailerItemsTotalAfterItemLevelDiscountMinor: Long? = null
        protected set

    @Column
    var retailerBrandFundedOrderLevelDiscountsMinor: Long? = null
        protected set

    @Column
    var retailerCurrency: CurrencyUnit? = null
        protected set

    @Column
    var originalBrandOrderToken: Token<BRAND_ORDER>? = null
        protected set

    @Column
    var isFaireSource: Boolean? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var creationReason: BrandOrder.CreationReason? = null
        protected set

    override fun sync(event: BrandOrderEvent) {
        brandToken = event.brandToken
        retailerToken = event.retailerToken
        orderToken = event.orderToken
        state = event.state
        invoiceState = event.invoiceState ?: invoiceState
        isSampleOrder = event.isSampleOrder
        isElevateOrder = event.isElevateOrder
        sourceCreatedAt = event.createdAt
        deliveredAt = event.deliveredAt
        veryFirstOrderForBrand = event.veryFirstOrderForBrand
        shippingAddressCountry = event.shippingAddressCountry
        shipFromCountry = event.shipFromCountry
        shippingAddressToken = event.shippingAddressToken
        retailerItemsTotalAfterItemLevelDiscountMinor = event.retailerItemsTotalAfterItemLevelDiscountMinor
            ?: retailerItemsTotalAfterItemLevelDiscountMinor
        retailerBrandFundedOrderLevelDiscountsMinor = event.retailerBrandFundedOrderLevelDiscountsMinor
            ?: retailerBrandFundedOrderLevelDiscountsMinor
        retailerCurrency = event.retailerCurrency ?: retailerCurrency
        originalBrandOrderToken = event.originalBrandOrderToken
        isFaireSource = event.isFaireSource
        creationReason = event.creationReason
        sourceVersion = event.version
    }

    override fun syncChildEntities(session: WriteSession, event: BrandOrderEvent) {
        // Orders deploys independently, so it can emit a BrandDiscount.Type this service does not know yet. Pairing
        // each discount with its resolved type here drops the unknown ones instead of letting an enum parse failure
        // poison replication of the whole brand order. Both readers in BrandDiscountQueries match on a specific known
        // type, so a dropped row is one neither could have selected.
        val replicableDiscounts = event.brandDiscounts.mapNotNull { discountEvent ->
            enumValueOrNull<BrandDiscount.Type>(discountEvent.type)?.let { discountEvent to it }
        }

        DbEntityCollectionPersistor.updateByUniqueIdentifiers(
            currentDbEntities = brandDiscounts,
            createsAndUpdates = replicableDiscounts,
            getUniqueIdentifierFromInput = { (discountEvent, _) -> discountEvent.token },
            getUniqueIdentifierFromDbEntity = { it.token },
            createDbEntity = { (discountEvent, type) ->
                val dbBrandDiscount = DbBrandDiscount()
                dbBrandDiscount.sync(session, event.token, discountEvent, type)
                brandDiscounts.add(dbBrandDiscount)
            },
            updateDbEntity = { dbBrandDiscount, (discountEvent, type) ->
                dbBrandDiscount.sync(session, event.token, discountEvent, type)
            },
            deleteDbEntity = { dbBrandDiscount ->
                session.delete(dbBrandDiscount)
                session.flush()
                brandDiscounts.remove(dbBrandDiscount)
            },
            preCreateDbEntities = { session.flush() },
        )

        DbEntityCollectionPersistor.updateByUniqueIdentifiers(
            currentDbEntities = currencyConversionRates,
            createsAndUpdates = event.currencyConversionRates,
            getUniqueIdentifierFromInput = { it.event },
            getUniqueIdentifierFromDbEntity = { it.cid.event },
            createDbEntity = { rateEvent ->
                val dbRate = DbBrandOrderCurrencyConversionRate()
                dbRate.initialize(event.token, rateEvent)
                dbRate.sync(session, rateEvent)
                currencyConversionRates.add(dbRate)
            },
            updateDbEntity = { dbRate, rateEvent -> dbRate.sync(session, rateEvent) },
            deleteDbEntity = { dbRate ->
                session.delete(dbRate)
                session.flush()
                currencyConversionRates.remove(dbRate)
            },
            preCreateDbEntities = { session.flush() },
        )
    }

    override fun initialize(session: WriteSession, event: BrandOrderEvent) {
        token = event.token
    }
}
