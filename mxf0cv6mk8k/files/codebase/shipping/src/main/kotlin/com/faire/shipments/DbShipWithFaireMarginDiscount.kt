package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.SHIP_WITH_FAIRE_MARGIN_DISCOUNT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ShippingApiVendor
import com.faire.shipments.events.DbShippingMigratingReplicatedEntity
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration.UnkeyedShipmentMigratingEntity
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.USD
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity(name = "ship_with_faire_margin_discounts")
@Table(name = "ship_with_faire_margin_discounts")
@TagProductArea(ProductArea.SHIPPING)
class DbShipWithFaireMarginDiscount :
    DbEntity,
    DbTimestampedEntity,
    DbShippingMigratingReplicatedEntity<ShipWithFaireMarginDiscountEvent>,
    UnkeyedShipmentMigratingEntity {
    internal constructor(
        apiVendor: ShippingApiVendor,
        apiVendorOrderId: String,
        provider: String,
        service: String,
        costMinor: Long,
        listCostMinor: Long,
        originalMarginMinor: Long,
        discountedMarginMinor: Long,
        currency: CurrencyUnit,
    ) : super() {
        this.id = Id.generate()
        this.apiVendor = apiVendor
        this.apiVendorOrderId = apiVendorOrderId
        this.provider = provider
        this.service = service
        this.token = Token.generate()
        this.costMinor = costMinor
        this.listCostMinor = listCostMinor
        this.originalMarginMinor = originalMarginMinor
        this.discountedMarginMinor = discountedMarginMinor
        this.currency = currency
    }

    @javax.persistence.Id
    override lateinit var id: Id<DbShipWithFaireMarginDiscount>

    @Column
    @Version
    var version: Long = 0

    @Transient
    override var sourceVersion: Long = 0

    @Transient
    override var wasReplicated: Boolean = false

    override fun sync(event: ShipWithFaireMarginDiscountEvent) = Unit

    override fun initialize(session: WriteSession, event: ShipWithFaireMarginDiscountEvent): Unit =
        error("Replication not implemented for ${this::class.simpleName}")

    @Column
    var token: Token<SHIP_WITH_FAIRE_MARGIN_DISCOUNT>? = null
        internal set

    @Column(nullable = false, updatable = false)
    @Enumerated(EnumType.STRING)
    lateinit var apiVendor: ShippingApiVendor
        protected set

    @Column(nullable = false, updatable = false)
    lateinit var apiVendorOrderId: String
        protected set

    @Column(nullable = false, updatable = false)
    lateinit var provider: String
        protected set

    /** The service used, such as Priority, Express, First. Varies by provider.  */
    @Column(nullable = false, updatable = false)
    lateinit var service: String
        protected set

    @Column(nullable = false)
    var currency: CurrencyUnit = USD

    @Column(nullable = false)
    var costMinor: Long = 0

    @Column(nullable = false)
    var listCostMinor: Long = 0

    @Column(nullable = false)
    var originalMarginMinor: Long = 0

    @Column(nullable = false)
    var discountedMarginMinor: Long = 0

    val cost: FaireMoney
        get() = moneyOf(costMinor, currency)

    val listCost: FaireMoney
        get() = moneyOf(listCostMinor, currency)

    val costWithOriginalMargin: FaireMoney
        get() = moneyOf(costMinor + originalMarginMinor, currency)

    val costWithDiscountedMargin: FaireMoney
        get() = moneyOf(costMinor + discountedMarginMinor, currency)

    val discountedMarginRate: Double
        get() {
            val listCostHeadroomMinor = listCostMinor - costMinor
            return if (listCostHeadroomMinor <= 0L) {
                0.0
            } else {
                (discountedMarginMinor / listCostHeadroomMinor.toDouble()).coerceAtLeast(0.0)
            }
        }

    @Singleton
    class Factory @Inject internal constructor() {
        fun createOrUpdate(
            session: WriteSession,
            apiVendor: ShippingApiVendor,
            apiVendorOrderId: String,
            provider: String,
            service: String,
            costMinor: Long,
            listCostMinor: Long,
            originalMarginMinor: Long,
            discountedMarginMinor: Long,
            currencyUnit: CurrencyUnit,
        ): DbShipWithFaireMarginDiscount {
            val existing = ShipWithFaireMarginDiscountQueries.findShipWithFaireMarginDiscount(
                session = session,
                apiVendor = apiVendor,
                apiVendorOrderId = apiVendorOrderId,
                provider = provider,
                service = service,
            )
            return if (existing == null) {
                session.save(
                    DbShipWithFaireMarginDiscount(
                        apiVendor = apiVendor,
                        apiVendorOrderId = apiVendorOrderId,
                        provider = provider,
                        service = service,
                        costMinor = costMinor,
                        listCostMinor = listCostMinor,
                        originalMarginMinor = originalMarginMinor,
                        discountedMarginMinor = discountedMarginMinor,
                        currency = currencyUnit,
                    ),
                )
            } else {
                existing.costMinor = costMinor
                existing.listCostMinor = listCostMinor
                existing.originalMarginMinor = originalMarginMinor
                existing.discountedMarginMinor = discountedMarginMinor
                existing.currency = currencyUnit
                session.save(existing)
            }
        }
    }
}
