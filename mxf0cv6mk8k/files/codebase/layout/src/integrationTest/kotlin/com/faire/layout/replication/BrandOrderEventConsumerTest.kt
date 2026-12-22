package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.BRAND_SPECIFIC_CREDIT
import com.faire.common.TokenType.ORDER
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbBrandDiscountTable
import com.faire.layout.persistence.DbBrandOrderCurrencyConversionRateTable
import com.faire.layout.persistence.DbBrandOrderTable
import com.faire.orders.events.brand_orders.BrandOrderCurrencyConversionRateEvent
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.BrandDiscount
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.BrandOrder.ConversionRate.Event.CREATED
import com.faire.proto.data.BrandOrder.ConversionRate.Event.CREATED_RETAILER_TO_FAIRE
import com.faire.proto.data.BrandOrder.ConversionRate.Event.SHIPPED
import com.faire.proto.data.CurrencyConversionRate
import com.faire.proto.data.Invoice
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.CAD
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test

private val CONVERSION_RATE_CREATED_AT = DateTime(2026, 9, 1, 0, 0, DateTimeZone.UTC)

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class BrandOrderEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var eventBus: TestEventBus

    @Test
    fun `syncing brand orders works correctly`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        val orderToken = Token.generate<ORDER>()
        val event = testSetupHelper.createBrandOrder(retailerToken, brandToken, orderToken = orderToken)

        transactor.callPrimaryReadOnly { session ->
            val dbBrandOrder = session.createYawnCriteria(DbBrandOrderTable) { brandOrders ->
                addEq(brandOrders.retailerToken, retailerToken)
                addEq(brandOrders.brandToken, brandToken)
            }.uniqueResult()!!

            assertThat(dbBrandOrder.token).isEqualTo(event.token)
            assertThat(dbBrandOrder.retailerToken).isEqualTo(event.retailerToken)
            assertThat(dbBrandOrder.brandToken).isEqualTo(event.brandToken)
            assertThat(dbBrandOrder.state).isEqualTo(event.state)
            assertThat(dbBrandOrder.orderToken).isEqualTo(event.orderToken)
        }
    }

    @Test
    fun `syncing brand orders replicates the shipping address token`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        val shippingAddressToken = Token.generate<ADDRESS>()
        val event = testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            shippingAddressToken = shippingAddressToken,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbBrandOrder = session.createYawnCriteria(DbBrandOrderTable) { brandOrders ->
                addEq(brandOrders.token, event.token)
            }.uniqueResult()!!

            assertThat(dbBrandOrder.shippingAddressToken).isEqualTo(shippingAddressToken)
        }
    }

    @Test
    fun `syncing brand orders replicates the invoice state`() {
        val event = testSetupHelper.createBrandOrder(
            retailerToken = Token.generate(),
            brandToken = Token.generate(),
            invoiceState = Invoice.State.OVERDUE,
        )

        transactor.callReplicaReadOnly { session ->
            val dbBrandOrder = session.createYawnCriteria(DbBrandOrderTable) { brandOrders ->
                addEq(brandOrders.token, event.token)
            }.uniqueResult()!!

            assertThat(dbBrandOrder.invoiceState).isEqualTo(Invoice.State.OVERDUE)
        }
    }

    @Test
    fun `invoice state is null when the event does not carry one`() {
        val event = testSetupHelper.createBrandOrder(
            retailerToken = Token.generate(),
            brandToken = Token.generate(),
        )

        transactor.callReplicaReadOnly { session ->
            val dbBrandOrder = session.createYawnCriteria(DbBrandOrderTable) { brandOrders ->
                addEq(brandOrders.token, event.token)
            }.uniqueResult()!!

            assertThat(dbBrandOrder.invoiceState).isNull()
        }
    }

    @Test
    fun `shipping address token is null when the event does not carry one`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        val event = testSetupHelper.createBrandOrder(retailerToken = retailerToken, brandToken = brandToken)

        transactor.callPrimaryReadOnly { session ->
            val dbBrandOrder = session.createYawnCriteria(DbBrandOrderTable) { brandOrders ->
                addEq(brandOrders.token, event.token)
            }.uniqueResult()!!

            assertThat(dbBrandOrder.shippingAddressToken).isNull()
        }
    }

    @Test
    fun `syncing brand orders replicates child brand discounts`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        val appliedCreditToken = Token.generate<BRAND_SPECIFIC_CREDIT>()
        val discountEvent = testSetupHelper.buildBrandDiscountEvent(
            type = BrandDiscount.Type.ELEVATE_SIGNUP,
            amountBps = 1500,
            appliedBrandSpecificCreditToken = appliedCreditToken,
            isBrandFunded = true,
        )
        val event = testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            brandDiscounts = listOf(discountEvent),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbBrandDiscount = session.createYawnCriteria(DbBrandDiscountTable) { discounts ->
                addEq(discounts.brandOrderToken, event.token)
            }.uniqueResult()!!

            with(dbBrandDiscount) {
                assertThat(token).isEqualTo(discountEvent.token)
                assertThat(brandOrderToken).isEqualTo(event.token)
                assertThat(type).isEqualTo(BrandDiscount.Type.ELEVATE_SIGNUP)
                assertThat(amountBps).isEqualTo(1500)
                assertThat(retailerCurrency).isEqualTo(USD)
                assertThat(appliedBrandSpecificCreditToken).isEqualTo(appliedCreditToken)
                assertThat(isBrandFunded).isTrue()
            }
        }
    }

    @Test
    fun `brand discounts replicate a null applied credit and null brand funding`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        val discountEvent = testSetupHelper.buildBrandDiscountEvent(
            type = BrandDiscount.Type.ELEVATE_SIGNUP,
        )
        val event = testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            brandDiscounts = listOf(discountEvent),
        )

        transactor.callReplicaReadOnly { session ->
            val dbBrandDiscount = session.createYawnCriteria(DbBrandDiscountTable) { discounts ->
                addEq(discounts.brandOrderToken, event.token)
            }.uniqueResult()!!

            with(dbBrandDiscount) {
                assertThat(appliedBrandSpecificCreditToken).isNull()
                assertThat(isBrandFunded).isNull()
            }
        }
    }

    @Test
    fun `a brand discount whose type this service cannot resolve is skipped without failing the brand order`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        val knownDiscount = testSetupHelper.buildBrandDiscountEvent(
            type = BrandDiscount.Type.ELEVATE_SIGNUP,
            amountBps = 1500,
        )
        val unknownDiscount = testSetupHelper.buildBrandDiscountEvent(
            typeName = "A_TYPE_ADDED_BY_A_NEWER_ORDERS_DEPLOY",
        )

        val event = testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            brandDiscounts = listOf(knownDiscount, unknownDiscount),
        )

        transactor.callPrimaryReadOnly { session ->
            // The brand order itself must still replicate — the whole point is that one unknown discount type does
            // not poison it.
            val dbBrandOrder = session.createYawnCriteria(DbBrandOrderTable) { brandOrders ->
                addEq(brandOrders.token, event.token)
            }.uniqueResult()!!
            assertThat(dbBrandOrder.retailerToken).isEqualTo(retailerToken)

            val discounts = session.createYawnCriteria(DbBrandDiscountTable) { discountRows ->
                addEq(discountRows.brandOrderToken, event.token)
            }.list()

            assertThat(discounts.map { it.token }).containsExactly(knownDiscount.token)
            assertThat(discounts.single().type).isEqualTo(BrandDiscount.Type.ELEVATE_SIGNUP)
        }
    }

    @Test
    fun `re-syncing a brand order removes brand discounts no longer present`() {
        val retailerToken = Token.generate<RETAILER>()
        val brandToken = Token.generate<BRAND>()
        val discountEvent = testSetupHelper.buildBrandDiscountEvent(
            type = BrandDiscount.Type.ELEVATE_SIGNUP,
            amountBps = 1500,
        )
        val event = testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            brandDiscounts = listOf(discountEvent),
        )

        eventBus.simulatePublish(event.copy(version = event.version + 1, brandDiscounts = listOf()))

        transactor.callPrimaryReadOnly { session ->
            val remaining = session.createYawnCriteria(DbBrandDiscountTable) { discounts ->
                addEq(discounts.brandOrderToken, event.token)
            }.list()
            assertThat(remaining).isEmpty()
        }
    }

    @Test
    fun `syncing brand orders replicates the item total after item-level discount`() {
        val event = testSetupHelper.createBrandOrder(
            retailerToken = Token.generate(),
            brandToken = Token.generate(),
            retailerItemsTotalAfterItemLevelDiscountMinor = 12_34L,
        )

        transactor.callReplicaReadOnly { session ->
            val dbBrandOrder = session.createYawnCriteria(DbBrandOrderTable) { brandOrders ->
                addEq(brandOrders.token, event.token)
            }.uniqueResult()!!

            assertThat(dbBrandOrder.retailerItemsTotalAfterItemLevelDiscountMinor).isEqualTo(12_34L)
        }
    }

    @Test
    fun `the item total after item-level discount is null when the event does not carry one`() {
        val event = testSetupHelper.createBrandOrder(
            retailerToken = Token.generate(),
            brandToken = Token.generate(),
        )

        transactor.callReplicaReadOnly { session ->
            val dbBrandOrder = session.createYawnCriteria(DbBrandOrderTable) { brandOrders ->
                addEq(brandOrders.token, event.token)
            }.uniqueResult()!!

            assertThat(dbBrandOrder.retailerItemsTotalAfterItemLevelDiscountMinor).isNull()
        }
    }

    // The source emits null while its summary is dirty, then republishes the real value once the recompute
    // flushes. Clearing the replicated figure in between would make an agreement's committed spend dip and
    // recover for no reason a reader could see.
    @Test
    fun `re-syncing from an event without an item total preserves the replicated one`() {
        val event = testSetupHelper.createBrandOrder(
            retailerToken = Token.generate(),
            brandToken = Token.generate(),
            retailerItemsTotalAfterItemLevelDiscountMinor = 12_34L,
        )

        eventBus.simulatePublish(
            event.copy(version = event.version + 1, retailerItemsTotalAfterItemLevelDiscountMinor = null),
        )

        transactor.callReplicaReadOnly { session ->
            val dbBrandOrder = session.createYawnCriteria(DbBrandOrderTable) { brandOrders ->
                addEq(brandOrders.token, event.token)
            }.uniqueResult()!!

            assertThat(dbBrandOrder.retailerItemsTotalAfterItemLevelDiscountMinor).isEqualTo(12_34L)
        }
    }

    @Test
    fun `syncing brand orders replicates the brand-funded order-level discounts`() {
        val event = testSetupHelper.createBrandOrder(
            retailerToken = Token.generate(),
            brandToken = Token.generate(),
            retailerBrandFundedOrderLevelDiscountsMinor = 5_67L,
        )

        assertThat(replicatedBrandFundedDiscountsMinor(event.token)).isEqualTo(5_67L)
    }

    @Test
    fun `re-syncing from an event without brand-funded order-level discounts preserves the replicated ones`() {
        val event = testSetupHelper.createBrandOrder(
            retailerToken = Token.generate(),
            brandToken = Token.generate(),
            retailerBrandFundedOrderLevelDiscountsMinor = 5_67L,
        )

        eventBus.simulatePublish(
            event.copy(version = event.version + 1, retailerBrandFundedOrderLevelDiscountsMinor = null),
        )

        assertThat(replicatedBrandFundedDiscountsMinor(event.token)).isEqualTo(5_67L)
    }

    @Test
    fun `re-syncing from an event without an invoice state preserves the replicated one`() {
        val event = testSetupHelper.createBrandOrder(
            retailerToken = Token.generate(),
            brandToken = Token.generate(),
            invoiceState = Invoice.State.OVERDUE,
        )

        eventBus.simulatePublish(event.copy(version = event.version + 1, invoiceState = null))

        transactor.callReplicaReadOnly { session ->
            val dbBrandOrder = session.createYawnCriteria(DbBrandOrderTable) { brandOrders ->
                addEq(brandOrders.token, event.token)
            }.uniqueResult()!!

            assertThat(dbBrandOrder.invoiceState).isEqualTo(Invoice.State.OVERDUE)
        }
    }

    @Test
    fun `syncing brand orders replicates the retailer currency`() {
        val event = testSetupHelper.createBrandOrder(
            retailerToken = Token.generate(),
            brandToken = Token.generate(),
            retailerCurrency = EUR,
        )

        transactor.callReplicaReadOnly { session ->
            val dbBrandOrder = session.createYawnCriteria(DbBrandOrderTable) { brandOrders ->
                addEq(brandOrders.token, event.token)
            }.uniqueResult()!!

            assertThat(dbBrandOrder.retailerCurrency).isEqualTo(EUR)
        }
    }

    @Test
    fun `retailer currency is null when the event does not carry one`() {
        val event = testSetupHelper.createBrandOrder(
            retailerToken = Token.generate(),
            brandToken = Token.generate(),
            retailerCurrency = null,
        )

        transactor.callReplicaReadOnly { session ->
            val dbBrandOrder = session.createYawnCriteria(DbBrandOrderTable) { brandOrders ->
                addEq(brandOrders.token, event.token)
            }.uniqueResult()!!

            assertThat(dbBrandOrder.retailerCurrency).isNull()
        }
    }

    @Test
    fun `re-syncing from an event without a retailer currency preserves the replicated one`() {
        val event = testSetupHelper.createBrandOrder(
            retailerToken = Token.generate(),
            brandToken = Token.generate(),
            retailerCurrency = EUR,
        )

        eventBus.simulatePublish(event.copy(version = event.version + 1, retailerCurrency = null))

        transactor.callReplicaReadOnly { session ->
            val dbBrandOrder = session.createYawnCriteria(DbBrandOrderTable) { brandOrders ->
                addEq(brandOrders.token, event.token)
            }.uniqueResult()!!

            assertThat(dbBrandOrder.retailerCurrency).isEqualTo(EUR)
        }
    }

    @Test
    fun `syncing brand orders replicates the original brand order token`() {
        val originalBrandOrderToken = Token.generate<BRAND_ORDER>()
        val event = testSetupHelper.createBrandOrder(
            retailerToken = Token.generate(),
            brandToken = Token.generate(),
            originalBrandOrderToken = originalBrandOrderToken,
        )

        transactor.callReplicaReadOnly { session ->
            val dbBrandOrder = session.createYawnCriteria(DbBrandOrderTable) { brandOrders ->
                addEq(brandOrders.token, event.token)
            }.uniqueResult()!!

            assertThat(dbBrandOrder.originalBrandOrderToken).isEqualTo(originalBrandOrderToken)
        }
    }

    // Unlike the item total, the source can legitimately reset this link to null, so it is mirrored rather than
    // preserved. Keeping the stale parent would date the order by the wrong creation time.
    @Test
    fun `re-syncing from an event without an original brand order token clears the replicated one`() {
        val event = testSetupHelper.createBrandOrder(
            retailerToken = Token.generate(),
            brandToken = Token.generate(),
            originalBrandOrderToken = Token.generate(),
        )

        eventBus.simulatePublish(event.copy(version = event.version + 1, originalBrandOrderToken = null))

        transactor.callReplicaReadOnly { session ->
            val dbBrandOrder = session.createYawnCriteria(DbBrandOrderTable) { brandOrders ->
                addEq(brandOrders.token, event.token)
            }.uniqueResult()!!

            assertThat(dbBrandOrder.originalBrandOrderToken).isNull()
        }
    }

    @Test
    fun `syncing brand orders replicates is faire source and creation reason`() {
        val faireSourceBrandOrder = testSetupHelper.createBrandOrder(
            retailerToken = Token.generate(),
            brandToken = Token.generate(),
            isFaireSource = true,
            creationReason = BrandOrder.CreationReason.SPLIT_ORDER,
        )
        val marketplaceBrandOrder = testSetupHelper.createBrandOrder(
            retailerToken = Token.generate(),
            brandToken = Token.generate(),
        )

        transactor.callReplicaReadOnly { session ->
            val dbBrandOrders = session.createYawnCriteria(DbBrandOrderTable) { brandOrders ->
                addIn(brandOrders.token, listOf(faireSourceBrandOrder.token, marketplaceBrandOrder.token))
            }.list().associateBy { it.token }

            assertThat(dbBrandOrders.getValue(faireSourceBrandOrder.token).isFaireSource).isTrue()
            assertThat(dbBrandOrders.getValue(faireSourceBrandOrder.token).creationReason)
                .isEqualTo(BrandOrder.CreationReason.SPLIT_ORDER)
            assertThat(dbBrandOrders.getValue(marketplaceBrandOrder.token).isFaireSource).isFalse()
            assertThat(dbBrandOrders.getValue(marketplaceBrandOrder.token).creationReason)
                .isEqualTo(BrandOrder.CreationReason.NEW_ORDER)
        }
    }

    @Test
    fun `syncing brand orders replicates the currency conversion rates`() {
        val event = testSetupHelper.createBrandOrder(
            retailerToken = Token.generate(),
            brandToken = Token.generate(),
            currencyConversionRates = listOf(
                conversionRateEvent(CREATED, from = USD, to = CAD, rate = 1.35),
                conversionRateEvent(CREATED_RETAILER_TO_FAIRE, from = CAD, to = USD, rate = 0.74),
            ),
        )

        assertThat(replicatedConversionRates(event.token)).containsExactlyInAnyOrder(
            ReplicatedRate(CREATED, USD, CAD, 1.35),
            ReplicatedRate(CREATED_RETAILER_TO_FAIRE, CAD, USD, 0.74),
        )
    }

    @Test
    fun `re-syncing a brand order updates changed conversion rates and removes ones no longer present`() {
        val event = testSetupHelper.createBrandOrder(
            retailerToken = Token.generate(),
            brandToken = Token.generate(),
            currencyConversionRates = listOf(
                conversionRateEvent(CREATED, from = USD, to = CAD, rate = 1.35),
                conversionRateEvent(SHIPPED, from = USD, to = CAD, rate = 1.36),
            ),
        )

        eventBus.simulatePublish(
            event.copy(
                version = event.version + 1,
                currencyConversionRates = listOf(conversionRateEvent(CREATED, from = USD, to = CAD, rate = 1.37)),
            ),
        )

        assertThat(replicatedConversionRates(event.token)).containsExactly(ReplicatedRate(CREATED, USD, CAD, 1.37))
    }

    private fun replicatedBrandFundedDiscountsMinor(brandOrderToken: Token<BRAND_ORDER>): Long? =
        transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbBrandOrderTable) { brandOrders ->
                addEq(brandOrders.token, brandOrderToken)
            }.uniqueResult()!!.retailerBrandFundedOrderLevelDiscountsMinor
        }

    private fun replicatedConversionRates(brandOrderToken: Token<BRAND_ORDER>): List<ReplicatedRate> {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbBrandOrderCurrencyConversionRateTable) { rates ->
                addEq(rates.cid.brandOrderToken, brandOrderToken)
            }.list().map { ReplicatedRate(it.cid.event, it.fromCurrency, it.toCurrency, it.rate) }
        }
    }

    private fun conversionRateEvent(
        event: BrandOrder.ConversionRate.Event,
        from: CurrencyUnit,
        to: CurrencyUnit,
        rate: Double,
    ): BrandOrderCurrencyConversionRateEvent {
        return BrandOrderCurrencyConversionRateEvent(
            version = 0L,
            event = event,
            currencyConversionRate = CurrencyConversionRate(
                fromCurrency = from.code,
                toCurrency = to.code,
                rate = rate,
            ),
            createdAt = CONVERSION_RATE_CREATED_AT,
            updatedAt = CONVERSION_RATE_CREATED_AT,
        )
    }

    private data class ReplicatedRate(
        val event: BrandOrder.ConversionRate.Event,
        val fromCurrency: CurrencyUnit,
        val toCurrency: CurrencyUnit,
        val rate: Double,
    )
}
