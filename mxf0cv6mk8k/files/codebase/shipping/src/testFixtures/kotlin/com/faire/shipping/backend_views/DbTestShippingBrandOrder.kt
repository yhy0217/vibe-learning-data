package com.faire.shipping.backend_views

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.orders.events.BrandOrderEvent
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.BrandOrder.CreationReason
import com.faire.proto.data.Invoice
import com.faire.proto.data.OrderMechanismEnum.OrderMechanism
import com.faire.proto.data.PaymentTerm
import com.faire.proto.data.PayoutTermEnum.PayoutTerm
import com.faire.shipping.persistence.entities.DbShippingBrandOrderBase
import com.faire.yawn.YawnEntity
import org.joda.money.CurrencyUnit
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.Table
import javax.persistence.Transient

/**
 * MySQL-schema fixture for the monolith's `brand_orders` table, used by shipping's MySQL-backed
 * integration tests.
 *
 * Shares its column layout with [com.faire.shipping.persistence.entities.DbShippingBrandOrder] via
 * [DbShippingBrandOrderBase]. It exists separately because the MySQL table is keyed on an auto-increment
 * `id` and has no `source_version` column, so the CockroachDB entity cannot be mapped against it. Only one writable
 * entity per table may be bound in a given application, so `TestShippingPersistenceModule` binds this twin for
 * MySQL tests and the CRDB entity for CRDB tests. Rows are seeded by consuming [BrandOrderEvent]
 * ([ShippingBrandOrderSeeder]) rather than inserting directly.
 */
@YawnEntity
@Entity(name = "test_shipping_brand_orders")
@Table(name = "brand_orders")
@TagProductArea(ProductArea.SHIPPING)
class DbTestShippingBrandOrder internal constructor() :
    DbShippingBrandOrderBase(),
    DbExposedEntity<TokenType.BRAND_ORDER>,
    DbReplicatedEntity<BrandOrderEvent> {

    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbTestShippingBrandOrder>

    @Column(nullable = false, updatable = false)
    override lateinit var token: Token<TokenType.BRAND_ORDER>
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    @Suppress("UnusedPrivateProperty")
    @Deprecated("Required while sharing a table schema with monolith")
    private var mechanism: OrderMechanism = OrderMechanism.AUTOMATED_EMAIL

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    @Suppress("UnusedPrivateProperty")
    @Deprecated("Required while sharing a table schema with monolith")
    private var paymentTerm: PaymentTerm = PaymentTerm.PAYMENT_ON_SHIPMENT

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    @Suppress("UnusedPrivateProperty")
    @Deprecated("Required while sharing a table schema with monolith")
    private var payoutTerm: PayoutTerm = PayoutTerm.ACH_NET30

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    @Suppress("UnusedPrivateProperty")
    @Deprecated("Required while sharing a table schema with monolith")
    private var invoiceState: Invoice.State = Invoice.State.NOT_PAYABLE

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    @Suppress("UnusedPrivateProperty")
    @Deprecated("Required while sharing a table schema with monolith")
    private var creationReason: CreationReason = CreationReason.NEW_ORDER

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    @Suppress("UnusedPrivateProperty")
    @Deprecated("Required while sharing a table schema with monolith")
    private var brandActionDeadlineType: BrandOrder.BrandActionDeadlineType =
        BrandOrder.BrandActionDeadlineType.BRAND_ACTION_DEADLINE_TYPE_UNKNOWN

    @Column(nullable = false)
    private lateinit var retailerId: Id<DbTestShippingRetailer>

    @Column(nullable = false)
    @Deprecated("Required while sharing a table schema with monolith")
    private lateinit var shippingAddressId: Id<DbEntity>

    @Column(nullable = false)
    @Suppress("UnusedPrivateProperty")
    @Deprecated("Required while sharing a table schema with monolith")
    private var retailerCurrency: CurrencyUnit = CurrencyUnit.USD

    @Column(nullable = false, updatable = false)
    @Suppress("UnusedPrivateProperty")
    @Deprecated("Required while sharing a table schema with monolith")
    private var brandCurrency: CurrencyUnit = CurrencyUnit.USD

    @Column
    @Suppress("UnusedPrivateProperty")
    @Deprecated("Required while sharing a table schema with monolith")
    private var originalSubtotalCents: Long = 0

    @Transient
    override var sourceVersion: Long = 0

    override fun sync(event: BrandOrderEvent) {
        token = event.token
        applyBrandOrderFields(
            brandToken = event.brandToken,
            state = event.state,
        )
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: BrandOrderEvent) {
        retailerId = Id.generate()
        shippingAddressId = Id.generate()
    }
}
