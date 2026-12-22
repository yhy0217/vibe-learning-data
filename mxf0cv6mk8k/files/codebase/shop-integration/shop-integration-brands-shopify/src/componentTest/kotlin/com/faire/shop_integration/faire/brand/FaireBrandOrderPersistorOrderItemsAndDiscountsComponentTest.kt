package com.faire.shop_integration.faire.brand

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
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
internal class FaireBrandOrderPersistorOrderItemsAndDiscountsComponentTest {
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
    fun `updated brand order with added, deleted and updated order items`() {
        val customizationToken = Token.generate<ITEM_CUSTOMIZATION>()
        val originalOrder = buildInternalBrandOrder(itemCount = 2)
        val customizedItem = originalOrder.items[0].copy(
            customizations = listOf(
                InternalOrderItem.Customization(
                    customizationToken.id,
                    "TEXT",
                    "😋 yum 😋",
                    label = "Tasting notes",
                ),
            ),
        )
        val order = originalOrder.copy(
            items = listOf(customizedItem),
        )
        persistInternalBrandOrder(order)

        val editedItem = order.items[0].copy(
            productOptionName = "World's most famous Jalebi Fafda!",
            customizations = listOf(
                InternalOrderItem.Customization(
                    customizationToken.id,
                    "IMAGE",
                    "😋 yum updated 😋",
                    label = "Tasting notes",
                    fileUrl = "https://cdn.example.com/yum.png",
                ),
            ),
        )
        clock.advance(2, TimeUnit.DAYS)
        val newProduct = createNamedFaireProduct("Jalebi Fafda - 42")
        val newItem = order.items[0].copy(
            token = "new-order-item-id",
            orderToken = order.token,
            productToken = newProduct.productToken.id,
            productOptionToken = newProduct.productOptionToken.id,
            quantity = 42,
            sku = "item-sku-poha",
            productName = "Batata Poha", // https://www.google.com/search?q=jalebi+fafda
            productOptionName = "Best Batata Poha",
            brandPriceCents = 42,
            customizations = listOf(),
        )

        // Edit item @ 0
        // Delete item @ 1
        // Add item @ end
        val newItems = listOf(newItem, editedItem)
        val updatedOrder = order.copy(items = newItems)
        persistInternalBrandOrder(updatedOrder)

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            FaireBrandOrderPersistorTestAssertions.assertPersistedOrderEquals(
                transactor = transactor,
                session = session,
                expectedOrder = updatedOrder,
                assertAddress = true,
                expectedNumDiscounts = 0,
                expectedNumItems = 2,
            )
        }
    }

    @Test
    fun `truncates long customization value`() {
        val originalOrder = buildInternalBrandOrder()
        val customizedItem = originalOrder.items[0].copy(
            customizations = listOf(
                InternalOrderItem.Customization(
                    Token.generate<ITEM_CUSTOMIZATION>().id,
                    "TEXT",
                    "l" + "o".repeat(1024) + "g",
                ),
                InternalOrderItem.Customization(
                    Token.generate<ITEM_CUSTOMIZATION>().id,
                    "TEXT",
                    "yum " + "😋".repeat(1024),
                ),
            ),
        )
        val order = originalOrder.copy(
            items = listOf(customizedItem),
        )
        persistInternalBrandOrder(order)

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbCustomizations = FaireBrandOrderQueries.findByTokenOrNull(session, order.token!!.toToken())!!
                .getItems(includeDeleted = false).first()
                .getCustomizations(includeDeleted = false)

            assertThat(dbCustomizations[0].value).isEqualTo("l" + "o".repeat(254))
            assertThat(dbCustomizations[1].value.length).isEqualTo(255)
        }
    }

    @Test
    fun `updated brand order with added, deleted and updated discounts`() {
        val order = buildInternalBrandOrder(itemCount = 2).copy(
            discounts = listOf(
                InternalBrandDiscount(
                    token = "bd_jalebi",
                    code = "yum-😋-jalebi",
                    type = InternalBrandDiscount.DiscountType.PERCENTAGE,
                    amount = moneyOf(0, CurrencyUnit.USD),
                    bps = 1000, // 10%
                    includesFreeShipping = false,
                ),
                InternalBrandDiscount(
                    token = "bd_fafda",
                    code = "yum-😋-fafda",
                    type = InternalBrandDiscount.DiscountType.PERCENTAGE,
                    amount = moneyOf(0, CurrencyUnit.USD),
                    bps = 10,
                    includesFreeShipping = false,
                ),
            ),
        )
        persistInternalBrandOrder(order)

        val editedDiscount = order.discounts[0].copy(
            code = "yum-😋-jalebi-updated",
            type = InternalBrandDiscount.DiscountType.FLAT_AMOUNT,
            amount = moneyOf(2861, CurrencyUnit.USD), // $28.61
            bps = 0,
        )
        val newDiscount = InternalBrandDiscount(
            token = "bd_fafda_new",
            code = "yum-😋-fafda-new",
            type = InternalBrandDiscount.DiscountType.FLAT_AMOUNT,
            amount = moneyOf(20_00L, CurrencyUnit.USD),
            bps = 0,
            includesFreeShipping = true,
        )

        val newDiscounts = listOf(editedDiscount, newDiscount)
        val updatedOrder = order.copy(discounts = newDiscounts)
        persistInternalBrandOrder(updatedOrder)

        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            FaireBrandOrderPersistorTestAssertions.assertPersistedOrderEquals(
                transactor = transactor,
                session = session,
                expectedOrder = updatedOrder,
                assertAddress = true,
                expectedNumDiscounts = 2,
                expectedNumItems = 2,
            )

            val dbEditedDiscount = FaireDiscountQueries.findByToken(session, "bd_jalebi".toToken())
            with(dbEditedDiscount) {
                assertThat(code).isEqualTo("yum-😋-jalebi-updated")
                assertThat(type).isEqualTo(InternalBrandDiscount.DiscountType.FLAT_AMOUNT)
                assertThat(flatAmount?.amountCents).isEqualTo(2861)
                assertThat(percentage).isEqualTo(0.0)
            }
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
