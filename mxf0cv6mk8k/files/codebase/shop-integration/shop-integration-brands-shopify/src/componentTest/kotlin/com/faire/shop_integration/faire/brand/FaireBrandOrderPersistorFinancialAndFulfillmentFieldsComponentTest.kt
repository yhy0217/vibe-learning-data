package com.faire.shop_integration.faire.brand

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.Address
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.BrandOrder.CancelReason.ITEM_OUT_OF_STOCK
import com.faire.proto.data.BrandOrder.CancelReason.REQUESTED_BY_RETAILER
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason.INSIDER_MEMBERSHIP_LOCAL_SHIPPING
import com.faire.retailers.internal_service.InternalBrandOrder
import com.faire.retailers.internal_service.InternalOrderItem
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.google.inject.Module
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class FaireBrandOrderPersistorFinancialAndFulfillmentFieldsComponentTest {
    @MiskTestModule
    val module: Module = TestBrandsShopifyModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var faireBrandOrderPersistor: FaireBrandOrderPersistor

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var faireBrandProductFactory: DbFaireBrandProduct.Factory

    @Inject
    private lateinit var faireBrandProductOptionFactory: DbFaireBrandProductOption.Factory

    private val brandToken = Token.generate<BRAND>()
    private lateinit var products: List<FaireProductOptionFixture>

    @BeforeEach
    fun setup() {
        // With startService = false, Misk's service lifecycle (and thus TestMigratorService) never
        // runs, so the schema must be migrated explicitly before any query touches these tables.
        databaseResetter.resetDatabase()

        products = (1..3).map { createNamedFaireProduct("Product - $it") }
        clock.advance(1, TimeUnit.DAYS)
    }

    @Test
    fun `commission and payoutFee is persisted`() {
        val order = buildInternalBrandOrder().copy(
            brandCurrency = CurrencyUnit.EUR,
            commission = InternalBrandOrder.InternalCommission(
                amount = moneyOf(amount = 21_00L, currency = CurrencyUnit.EUR),
                bps = 5_00L,
                amountBase = moneyOf(amount = 10_00L, currency = CurrencyUnit.EUR),
                rateAmount = moneyOf(amount = 11_00L, currency = CurrencyUnit.EUR),
            ),
            payoutFee = InternalBrandOrder.InternalPayoutFee(
                amount = moneyOf(amount = 2_10L, currency = CurrencyUnit.EUR),
                bps = 1_90L,
                amountBase = moneyOf(amount = 30L, currency = CurrencyUnit.EUR),
            ),
        )

        persistInternalBrandOrder(order)

        transactor.callReplicaReadOnly { session ->
            val dbOrder = FaireBrandOrderQueries.findByTokenOrNull(session, order.token!!.toToken())
            with(dbOrder!!) {
                assertThat(currency).isEqualTo(CurrencyUnit.EUR)
                assertThat(commission_cents).isEqualTo(21_00L)
                assertThat(commission_bps).isEqualTo(5_00L)
                assertThat(commissionBaseCents).isEqualTo(10_00L)
                assertThat(commissionRateAmountCents).isEqualTo(11_00L)
                assertThat(payoutFeeCents).isEqualTo(2_10L)
                assertThat(payoutFeeBps).isEqualTo(1_90L)
                assertThat(payoutFeeBaseCents).isEqualTo(30L)
            }
        }
    }

    @Test
    fun `update commission and payoutFee on persisted brand order`() {
        val order = buildInternalBrandOrder().copy(
            brandCurrency = CurrencyUnit.EUR,
            commission = InternalBrandOrder.InternalCommission(
                amount = moneyOf(amount = 21_00L, currency = CurrencyUnit.EUR),
                bps = 5_00L,
            ),
        )

        persistInternalBrandOrder(order)

        transactor.callReplicaReadOnly { session ->
            val dbOrder = FaireBrandOrderQueries.findByTokenOrNull(session, order.token!!.toToken())
            with(dbOrder!!) {
                assertThat(currency).isEqualTo(CurrencyUnit.EUR)
                assertThat(commission_cents).isEqualTo(21_00L)
                assertThat(commission_bps).isEqualTo(5_00L)
                assertThat(commissionBaseCents).isNull()
                assertThat(payoutFeeCents).isNull()
                assertThat(payoutFeeBps).isNull()
                assertThat(payoutFeeBaseCents).isNull()
            }
        }

        val updatedOrder = order.copy(
            commission = InternalBrandOrder.InternalCommission(
                amount = moneyOf(amount = 22_00L, currency = CurrencyUnit.EUR),
                bps = 6_00L,
                amountBase = moneyOf(amount = 10_00L, currency = CurrencyUnit.EUR),
                rateAmount = moneyOf(amount = 12_00L, currency = CurrencyUnit.EUR),
            ),
            payoutFee = InternalBrandOrder.InternalPayoutFee(
                amount = moneyOf(amount = 2_10L, currency = CurrencyUnit.EUR),
                bps = 1_90L,
                amountBase = moneyOf(amount = 30L, currency = CurrencyUnit.EUR),
            ),
        )

        persistInternalBrandOrder(updatedOrder)

        transactor.callReplicaReadOnly { session ->
            val dbOrder = FaireBrandOrderQueries.findByTokenOrNull(session, order.token!!.toToken())
            with(dbOrder!!) {
                assertThat(currency).isEqualTo(CurrencyUnit.EUR)
                assertThat(commission_cents).isEqualTo(22_00L)
                assertThat(commission_bps).isEqualTo(6_00L)
                assertThat(commissionRateAmountCents).isEqualTo(12_00L)
                assertThat(commissionBaseCents).isEqualTo(10_00L)
                assertThat(payoutFeeCents).isEqualTo(2_10L)
                assertThat(payoutFeeBps).isEqualTo(1_90L)
                assertThat(payoutFeeBaseCents).isEqualTo(30L)
            }
        }
    }

    @Test
    fun `persist cancel reason on brand order`() {
        val order = buildInternalBrandOrder().copy(cancelReason = ITEM_OUT_OF_STOCK)

        persistInternalBrandOrder(order)

        transactor.callPrimaryReadOnly { session ->
            val dbOrder = FaireBrandOrderQueries.findByTokenOrNull(session, order.token!!.toToken())
            assertThat(dbOrder!!.cancelReason).isEqualTo(ITEM_OUT_OF_STOCK)
        }
    }

    @Test
    fun `update cancel reason on persisted brand order`() {
        val order = buildInternalBrandOrder()

        assertThat(order.cancelReason).isNull()

        persistInternalBrandOrder(order)

        transactor.callPrimaryReadOnly { session ->
            val dbOrder = FaireBrandOrderQueries.findByTokenOrNull(session, order.token!!.toToken())
            assertThat(dbOrder!!.cancelReason).isNull()
        }

        val orderWithCancelReason = order.copy(cancelReason = REQUESTED_BY_RETAILER)

        persistInternalBrandOrder(orderWithCancelReason)

        transactor.callPrimaryReadOnly { session ->
            val dbOrder = FaireBrandOrderQueries.findByTokenOrNull(session, order.token!!.toToken())
            assertThat(dbOrder!!.cancelReason).isEqualTo(REQUESTED_BY_RETAILER)
        }
    }

    @Test
    fun `persist shipping and insider fields on brand order`() {
        val order = buildInternalBrandOrder().copy(
            estimateShippingCost = moneyOf(10_00, CurrencyUnit.USD),
            freeShippingReason = INSIDER_MEMBERSHIP_LOCAL_SHIPPING,
            insiderInformation = InternalBrandOrder.InsiderInformation(
                brandInsiderPartnerShippingCost = moneyOf(12_37, CurrencyUnit.USD),
                brandInsiderPartnerWillingnessToPay = 13_00,
            ),
        )

        persistInternalBrandOrder(order)

        transactor.callPrimaryReadOnly { session ->
            with(FaireBrandOrderQueries.findByTokenOrNull(session, order.token!!.toToken())!!) {
                assertThat(estimatedShippingCostCents).isEqualTo(10_00)
                assertThat(freeShippingReason).isEqualTo(INSIDER_MEMBERSHIP_LOCAL_SHIPPING)
                assertThat(brandInsiderPartnerShippingCostCents).isEqualTo(12_37)
                assertThat(brandInsiderPartnerWillingnessToPay).isEqualTo(13_00)
            }
        }
    }

    @Test
    fun `update shipping and insider fields on brand order`() {
        val order = buildInternalBrandOrder()

        assertThat(order.estimateShippingCost).isNull()
        assertThat(order.freeShippingReason).isNull()
        assertThat(order.insiderInformation).isNull()

        persistInternalBrandOrder(order)

        transactor.callPrimaryReadOnly { session ->
            with(FaireBrandOrderQueries.findByTokenOrNull(session, order.token!!.toToken())!!) {
                assertThat(estimatedShippingCostCents).isNull()
                assertThat(freeShippingReason).isNull()
                assertThat(brandInsiderPartnerShippingCostCents).isNull()
                assertThat(brandInsiderPartnerWillingnessToPay).isNull()
            }
        }

        val updatedOrder = order.copy(
            estimateShippingCost = moneyOf(10_00, CurrencyUnit.USD),
            freeShippingReason = INSIDER_MEMBERSHIP_LOCAL_SHIPPING,
            insiderInformation = InternalBrandOrder.InsiderInformation(
                brandInsiderPartnerShippingCost = moneyOf(12_37, CurrencyUnit.USD),
                brandInsiderPartnerWillingnessToPay = 13_00,
            ),
        )

        persistInternalBrandOrder(updatedOrder)

        transactor.callPrimaryReadOnly { session ->
            with(FaireBrandOrderQueries.findByTokenOrNull(session, order.token!!.toToken())!!) {
                assertThat(estimatedShippingCostCents).isEqualTo(10_00)
                assertThat(freeShippingReason).isEqualTo(INSIDER_MEMBERSHIP_LOCAL_SHIPPING)
                assertThat(brandInsiderPartnerShippingCostCents).isEqualTo(12_37)
                assertThat(brandInsiderPartnerWillingnessToPay).isEqualTo(13_00)
            }
        }
    }

    @Test
    fun `fulfilledBy is replicated from InternalBrandOrder`() {
        val orderDefault = buildInternalBrandOrder()
        // Default: no fulfilledBy set → null on the entity
        transactor.callPrimary { session ->
            faireBrandOrderPersistor.saveBrandOrder(session, brandToken, orderDefault)
        }
        transactor.callPrimaryReadOnly { session ->
            assertThat(
                FaireBrandOrderQueries.findByTokenOrNull(session, orderDefault.token!!.toToken<BRAND_ORDER>())!!.fulfilledBy,
            ).isNull()
        }

        // Set fulfilledBy = FAIRE → persisted as FAIRE
        val orderFaire = orderDefault.copy(fulfilledBy = BrandOrder.FulfilledBy.FAIRE)
        transactor.callPrimary { session ->
            faireBrandOrderPersistor.saveBrandOrder(session, brandToken, orderFaire)
        }
        transactor.callPrimaryReadOnly { session ->
            assertThat(
                FaireBrandOrderQueries.findByTokenOrNull(session, orderDefault.token!!.toToken<BRAND_ORDER>())!!.fulfilledBy,
            ).isEqualTo(BrandOrder.FulfilledBy.FAIRE)
        }

        // Update to BRAND → persisted as BRAND
        val orderBrand = orderDefault.copy(fulfilledBy = BrandOrder.FulfilledBy.BRAND)
        transactor.callPrimary { session ->
            faireBrandOrderPersistor.saveBrandOrder(session, brandToken, orderBrand)
        }
        transactor.callPrimaryReadOnly { session ->
            assertThat(
                FaireBrandOrderQueries.findByTokenOrNull(session, orderDefault.token!!.toToken<BRAND_ORDER>())!!.fulfilledBy,
            ).isEqualTo(BrandOrder.FulfilledBy.BRAND)
        }
    }

    private fun persistInternalBrandOrder(internalBrandOrder: InternalBrandOrder) {
        transactor.callPrimary { session ->
            faireBrandOrderPersistor.saveBrandOrder(session, brandToken, internalBrandOrder)
        }
    }

    private fun buildInternalBrandOrder(
        itemCount: Int = 1,
        withBillingAddress: Boolean = true,
        withShippingAddress: Boolean = true,
    ): InternalBrandOrder {
        require(itemCount < 3) { "test setup currently only supports 3 products" }
        // Create a fake protos for brand order with addresses and order items.
        val shippingAddress = Address(
            token = Token.generate<ADDRESS>().id,
            name = "Mr. Liu",
            address1 = "123 Fake st.",
            city = "Seattle",
            state = "Washington",
            postalCode = "90293",
            country = Country.USA.name,
        )

        val billingAddress = Address(
            token = Token.generate<ADDRESS>().id,
            name = "Mr. Liu",
            address1 = "321 Fake st.",
            city = "Toronto",
            state = "Ontario",
            postalCode = "M1M2L2",
            country = Country.CAN.name,
        )

        val orderId = "order-id"
        val timestamp = clock.currentTimeMillis()
        val orderItems = mutableListOf<InternalOrderItem>()
        for (i in 0 until itemCount) {
            val product = products[i]
            orderItems.add(
                InternalOrderItem(
                    token = "order-item-id-$i",
                    createdAt = timestamp,
                    updatedAt = timestamp,
                    orderToken = orderId,
                    productToken = product.productToken.id,
                    productOptionToken = product.productOptionToken.id,
                    quantity = 420,
                    sku = "item-sku-$i",
                    productName = "😋 Jalebi Fafda & Sambharo 😋",
                    productOptionName = "Rajkot's Famous Jalebi Fafda",
                    brandPriceCents = 420,
                    includesTester = false,
                    testerPriceCents = 0,
                    version = 1,
                ),
            )
        }

        return InternalBrandOrder(
            token = orderId,
            retailerToken = "retailer-id",
            state = BrandOrder.State.NEW,
            brandCurrency = CurrencyUnit.USD,
            createdAt = timestamp,
            updatedAt = timestamp,
            brandContactedAt = timestamp,
            expectedShipDate = clock.currentInstant().plus(420, ChronoUnit.DAYS).toEpochMilli(),
            requestedShipDate = clock.currentInstant().plus(42, ChronoUnit.DAYS).toEpochMilli(),
            shippingAddress = if (withShippingAddress) shippingAddress else null,
            billingAddress = if (withBillingAddress) billingAddress else null,
            items = orderItems,
            version = 1,
            customer = InternalBrandOrder.Customer(
                firstName = "Dhananjay",
                lastName = "Nakrani",
                email = "test@email.com",
                phoneNumber = "+1 905-999-2244",
                shareEmailOptIn = true,
            ),
            commission = InternalBrandOrder.InternalCommission(
                amount = moneyOf(amount = 10, currency = CurrencyUnit.USD),
                bps = 5_00,
            ),
        )
    }

    private fun createNamedFaireProduct(name: String): FaireProductOptionFixture {
        return transactor.callPrimary { session ->
            val dbFaireBrandProduct = faireBrandProductFactory.create(
                session = session,
                token = Token.generate<PRODUCT>(),
                brandToken = brandToken,
                name = name,
                description = null,
                unitMultiplier = null,
                faireCreatedAt = clock.currentInstant(),
                faireUpdatedAt = clock.currentInstant(),
            )
            val dbFaireBrandProductOption = faireBrandProductOptionFactory.create(
                session = session,
                dbFaireBrandProduct = dbFaireBrandProduct,
                token = Token.generate<PRODUCT_OPTION>(),
                name = "$name option",
                faireCreatedAt = clock.currentInstant(),
                faireUpdatedAt = clock.currentInstant(),
            )
            FaireProductOptionFixture(
                productToken = dbFaireBrandProduct.token,
                productOptionToken = dbFaireBrandProductOption.token,
            )
        }
    }

    private data class FaireProductOptionFixture(
        val productToken: Token<PRODUCT>,
        val productOptionToken: Token<PRODUCT_OPTION>,
    )
}
