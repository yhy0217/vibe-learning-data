package com.faire.shop_integration.faire.brand

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.ITEM_CUSTOMIZATION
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
import com.faire.retailers.internal_service.InternalBrandDiscount
import com.faire.retailers.internal_service.InternalBrandOrder
import com.faire.retailers.internal_service.InternalOrderItem
import com.faire.shop_integration.faire.FaireAddressQueries
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.callPrimaryReadOnlyWithoutIndexChecking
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
internal class FaireBrandOrderPersistorCoreFieldsComponentTest {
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
    fun `new brand order with unseen addresses, customizations and discounts are added`() {
        val originalOrder = buildInternalBrandOrder()
        val customizedItem = originalOrder.items[0].copy(
            customizations = listOf(
                InternalOrderItem.Customization(
                    token = Token.generate<ITEM_CUSTOMIZATION>().id,
                    type = "TEXT",
                    value_ = "😋 yum 😋",
                ),
            ),
        )
        val order = originalOrder.copy(
            items = listOf(customizedItem),
            discounts = listOf(
                InternalBrandDiscount(
                    token = "bd_fafda",
                    code = "yum-😋-jalebi-fafda",
                    type = InternalBrandDiscount.DiscountType.FLAT_AMOUNT,
                    amount = moneyOf(10_00L, CurrencyUnit.USD),
                    bps = 0,
                    includesFreeShipping = true,
                ),
            ),
        )
        persistInternalBrandOrder(order)

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            FaireBrandOrderPersistorTestAssertions.assertPersistedOrderEquals(
                transactor = transactor,
                session = session,
                expectedOrder = order,
            )
        }
    }

    @Test
    fun `check preorder status is persisted`() {
        val originalOrder = buildInternalBrandOrder()

        // isPreorder is not given, should default to isPreorder = false
        val defaultOrder = originalOrder.copy(
            token = "defaultorder-id",
        )
        val order = originalOrder.copy(
            token = "order-id",
            isPreorder = false,
        )
        val preOrder = originalOrder.copy(
            token = "preorder-id",
            isPreorder = true,
        )

        persistInternalBrandOrder(defaultOrder)
        persistInternalBrandOrder(order)
        persistInternalBrandOrder(preOrder)

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbDefaultOrder = FaireBrandOrderQueries.findByTokenOrNull(session, defaultOrder.token!!.toToken())
            val dbOrder = FaireBrandOrderQueries.findByTokenOrNull(session, order.token!!.toToken())
            val dbPreOrder = FaireBrandOrderQueries.findByTokenOrNull(session, preOrder.token!!.toToken())

            assertThat(dbDefaultOrder!!.isPreorder).isFalse()
            assertThat(dbOrder!!.isPreorder).isFalse()
            assertThat(dbPreOrder!!.isPreorder).isTrue()
        }
    }

    @Test
    fun `Brand orders in non USD currencies are persisted`() {
        val order = buildInternalBrandOrder().copy(
            brandCurrency = CurrencyUnit.EUR,
            commission = InternalBrandOrder.InternalCommission(
                amount = moneyOf(amount = 21, currency = CurrencyUnit.EUR),
                bps = 5_00,
            ),
        )

        persistInternalBrandOrder(order)

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            FaireBrandOrderPersistorTestAssertions.assertPersistedOrderEquals(
                transactor = transactor,
                session = session,
                expectedOrder = order,
                assertAddress = true,
                expectedNumDiscounts = 0,
                expectedNumItems = 1,
            )
        }
    }

    @Test
    fun `update brand order with new billing and shipping addresses - new address tokens`() {
        val order = buildInternalBrandOrder()
        persistInternalBrandOrder(order)

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            FaireBrandOrderPersistorTestAssertions.assertPersistedOrderEquals(
                transactor = transactor,
                session = session,
                expectedOrder = order,
                assertAddress = true,
                expectedNumDiscounts = 0,
                expectedNumItems = 1,
            )
        }

        val newShippingAddress = order.shippingAddress!!.copy(token = "a_421", name = "Dhananjay Nakrani")
        val newBillingAddress = order.billingAddress!!.copy(token = "a_123", name = "John Acme")
        val updatedOrder = order.copy(
            shippingAddress = newShippingAddress,
            billingAddress = newBillingAddress,
        )
        persistInternalBrandOrder(updatedOrder)

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbOldBillingAddress = FaireAddressQueries.findOrNull(
                session = session,
                token = order.billingAddress!!.token?.toToken()!!,
            )
            val dbOldShippingAddress = FaireAddressQueries.findOrNull(
                session = session,
                token = order.shippingAddress!!.token?.toToken()!!,
            )
            val dbNewBillingAddress = FaireAddressQueries.findOrNull(session, newBillingAddress.token!!.toToken())
            val dbNewShippingAddress = FaireAddressQueries.findOrNull(session, newShippingAddress.token!!.toToken())

            // New addresses should be created
            assertThat(dbOldBillingAddress!!.id).isNotEqualTo(dbNewBillingAddress!!.id)
            assertThat(dbOldShippingAddress!!.id).isNotEqualTo(dbNewShippingAddress!!.id)

            FaireBrandOrderPersistorTestAssertions.assertPersistedOrderEquals(
                transactor = transactor,
                session = session,
                expectedOrder = updatedOrder,
                assertAddress = true,
                expectedNumDiscounts = 0,
                expectedNumItems = 1,
            )
        }
    }

    @Test
    fun `update brand order shipping and billing addresses - same address tokens`() {
        val order = buildInternalBrandOrder()
        persistInternalBrandOrder(order)

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            FaireBrandOrderPersistorTestAssertions.assertPersistedOrderEquals(
                transactor = transactor,
                session = session,
                expectedOrder = order,
                assertAddress = true,
                expectedNumDiscounts = 0,
                expectedNumItems = 1,
            )
        }

        val newShippingAddress = order.shippingAddress!!.copy(name = "Dhananjay Nakrani")
        val newBillingAddress = order.billingAddress!!.copy(name = "John Acme")
        val updatedOrder = order.copy(
            shippingAddress = newShippingAddress,
            billingAddress = newBillingAddress,
        )
        persistInternalBrandOrder(updatedOrder)

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbOldBillingAddress = FaireAddressQueries.findOrNull(
                session = session,
                token = order.billingAddress!!.token?.toToken()!!,
            )
            val dbOldShippingAddress = FaireAddressQueries.findOrNull(
                session = session,
                token = order.shippingAddress!!.token?.toToken()!!,
            )
            val dbNewBillingAddress = FaireAddressQueries.findOrNull(session, newBillingAddress.token!!.toToken())
            val dbNewShippingAddress = FaireAddressQueries.findOrNull(session, newShippingAddress.token!!.toToken())

            // New addresses should not be created
            assertThat(dbOldBillingAddress!!.id).isEqualTo(dbNewBillingAddress!!.id)
            assertThat(dbOldShippingAddress!!.id).isEqualTo(dbNewShippingAddress!!.id)

            FaireBrandOrderPersistorTestAssertions.assertPersistedOrderEquals(
                transactor = transactor,
                session = session,
                expectedOrder = updatedOrder,
                assertAddress = true,
                expectedNumDiscounts = 0,
                expectedNumItems = 1,
            )
        }
    }

    @Test
    fun `updated brand order with new retailer email and phone number`() {
        val order = buildInternalBrandOrder()
        persistInternalBrandOrder(order)

        val updatedCustomer = order.customer?.copy(email = "new@email.com", phoneNumber = "+10987654321")
        val updatedOrder = order.copy(customer = updatedCustomer)

        persistInternalBrandOrder(updatedOrder)

        FaireBrandOrderPersistorTestAssertions.assertBrandOrderRetailerEmailAndPhoneNumberEquals(
            transactor = transactor,
            brandOrderToken = updatedOrder.token!!.toToken(),
            expectedEmail = updatedOrder.customer!!.email,
            expectedPhoneNumber = updatedOrder.customer!!.phoneNumber,
        )
    }

    @Test
    fun `updated brand order with processing_at timestamp`() {
        val order = buildInternalBrandOrder()
        assertThat(order.processingAt).isNull()
        persistInternalBrandOrder(order)

        clock.advance(1, TimeUnit.DAYS)

        val processingOrder = order.copy(processingAt = clock.currentTimeMillis())
        persistInternalBrandOrder(processingOrder)

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbOrder = FaireBrandOrderQueries.findByTokenOrNull(session, order.token!!.toToken())
            assertThat(dbOrder?.processing_at).isEqualTo(clock.currentInstant())
        }
    }

    @Test
    fun `ignores orders with an invalid timestamp`() {
        val missingCreatedAtOrder = buildInternalBrandOrder().copy(createdAt = null)

        persistInternalBrandOrder(missingCreatedAtOrder)

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            assertThat(FaireBrandOrderQueries.findByTokenOrNull(session, missingCreatedAtOrder.token!!.toToken())).isNull()
        }
    }

    @Test
    fun `currency is persisted`() {
        val order = buildInternalBrandOrder().copy(brandCurrency = CurrencyUnit.EUR)

        persistInternalBrandOrder(order)
        val dbFaireBrandOrderCurrency = transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            FaireBrandOrderQueries.findByTokenOrNull(session, order.token!!.toToken())!!.currency
        }
        assertThat(dbFaireBrandOrderCurrency).isEqualTo(order.brandCurrency)
    }

    @Test
    fun `save share email opt in for retailer`() {
        val orderWithOptInData = buildInternalBrandOrder()
        val customer = orderWithOptInData.customer

        val orderWithOptOutData = orderWithOptInData.copy(
            token = Token.generate<BRAND_ORDER>().id,
            customer = customer?.copy(shareEmailOptIn = false),
        )

        val orderWithoutAnyOptInData = orderWithOptInData.copy(
            token = Token.generate<BRAND_ORDER>().id,
            customer = customer?.copy(shareEmailOptIn = null),
        )

        persistInternalBrandOrder(orderWithoutAnyOptInData)
        persistInternalBrandOrder(orderWithOptInData)
        persistInternalBrandOrder(orderWithOptOutData)

        transactor.callPrimaryReadOnly { session ->
            val dbFaireBrandOrderWithOptInData =
                FaireBrandOrderQueries.findByToken(session, orderWithOptInData.token!!.toToken())
            val dbFaireBrandOrderWithOptOutData =
                FaireBrandOrderQueries.findByToken(session, orderWithOptOutData.token!!.toToken())
            val dbFaireBrandOrderWithoutAnyOptInData =
                FaireBrandOrderQueries.findByToken(session, orderWithoutAnyOptInData.token!!.toToken())

            assertThat(dbFaireBrandOrderWithOptInData.shareRetailerEmailOptIn).isTrue()
            assertThat(dbFaireBrandOrderWithOptOutData.shareRetailerEmailOptIn).isFalse()
            assertThat(dbFaireBrandOrderWithoutAnyOptInData.shareRetailerEmailOptIn).isFalse()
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
                token = Token.generate(),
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
                token = Token.generate(),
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
