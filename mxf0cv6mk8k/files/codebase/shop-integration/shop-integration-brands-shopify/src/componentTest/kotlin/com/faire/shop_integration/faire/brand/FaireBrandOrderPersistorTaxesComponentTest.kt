package com.faire.shop_integration.faire.brand

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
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
import com.faire.proto.data.TaxItem
import com.faire.proto.iso3166.ISO3166Alpha3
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
internal class FaireBrandOrderPersistorTaxesComponentTest {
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
    fun `save order item taxes`() {
        val orderItemTax = InternalOrderItem.InternalTaxItem(
            name = "VAT",
            retailerAmount = moneyOf(700, CurrencyUnit.EUR),
            brandAmount = moneyOf(500, CurrencyUnit.EUR),
            brandAdjustmentAmountMinor = 100,
            adjustmentAmountCents = 200,
            country = ISO3166Alpha3.FRA,
            state = null,
            informationalOnly = false,
            refundedAmountCents = 0,
            taxRate = 0.05,
            taxType = TaxItem.Type.VAT,
            taxableItemType = TaxItem.TaxableItemType.ORDER_ITEM,
            initialBrandOrderToken = "bo_token1234",
            brandTaxTreatment = TaxItem.BrandTaxTreatment.PAYOUT,
        )

        val order = buildInternalBrandOrder()
        val items = order.items.map {
            it.copy(taxItems = listOf(orderItemTax))
        }
        val orderWithTaxes = order.copy(items = items)

        persistInternalBrandOrder(orderWithTaxes)

        transactor.callPrimary { session ->
            val dbFaireBrandOrder = FaireBrandOrderQueries.findByTokenOrNull(session, order.token!!.toToken())!!
            val dbFaireOrderItem = dbFaireBrandOrder.getItems(includeDeleted = true).single()
            val dbFaireTaxItem = FaireBrandOrderItemTaxQueries.findOrNull(
                session = session,
                name = orderItemTax.name!!,
                dbFaireBrandOrderItemId = dbFaireOrderItem.id,
            )

            FaireBrandOrderPersistorTestAssertions.assertOrderItemTaxEquals(
                session = session,
                actualOrderItemTax = dbFaireTaxItem!!,
                expectedOrderItemTax = orderItemTax,
                expectedBrandOrderId = dbFaireBrandOrder.id,
                expectedBrandOrderItemId = dbFaireOrderItem.id,
                expectedDeleted = false,
            )
        }
    }

    @Test
    fun `soft deletes no longer existing taxes on update`() {
        val orderItemTaxOriginal = InternalOrderItem.InternalTaxItem(
            name = "VAT",
            retailerAmount = moneyOf(700, CurrencyUnit.EUR),
            brandAmount = moneyOf(500, CurrencyUnit.EUR),
            brandAdjustmentAmountMinor = 100,
            adjustmentAmountCents = 200,
            country = ISO3166Alpha3.FRA,
            state = null,
            informationalOnly = false,
            refundedAmountCents = 0,
            taxRate = 0.05,
            taxType = TaxItem.Type.VAT,
            taxableItemType = TaxItem.TaxableItemType.ORDER_ITEM,
            initialBrandOrderToken = "bo_token1234",
            brandTaxTreatment = TaxItem.BrandTaxTreatment.PAYOUT,
        )

        val orderItemTaxNew = InternalOrderItem.InternalTaxItem(
            name = "HST",
            retailerAmount = moneyOf(1000, CurrencyUnit.CAD),
            brandAmount = moneyOf(800, CurrencyUnit.CAD),
            brandAdjustmentAmountMinor = 170,
            adjustmentAmountCents = 350,
            country = ISO3166Alpha3.CAN,
            state = "Ontario",
            informationalOnly = false,
            refundedAmountCents = 0,
            taxRate = 0.13,
            taxType = TaxItem.Type.HST,
            taxableItemType = TaxItem.TaxableItemType.ORDER_ITEM,
            initialBrandOrderToken = "bo_token5678",
            brandTaxTreatment = TaxItem.BrandTaxTreatment.PAYOUT,
        )

        val order = buildInternalBrandOrder()
        val itemsOriginal = order.items.map {
            it.copy(taxItems = listOf(orderItemTaxOriginal))
        }
        val originalOrderWithTaxes = order.copy(items = itemsOriginal)

        persistInternalBrandOrder(originalOrderWithTaxes)

        transactor.callPrimary { session ->
            val dbFaireBrandOrder = FaireBrandOrderQueries.findByTokenOrNull(session, order.token!!.toToken())!!
            val dbFaireOrderItem = dbFaireBrandOrder.getItems(includeDeleted = true).single()
            val dbFaireTaxItemOriginal = FaireBrandOrderItemTaxQueries.findOrNull(
                session = session,
                name = orderItemTaxOriginal.name!!,
                dbFaireBrandOrderItemId = dbFaireOrderItem.id,
            )

            FaireBrandOrderPersistorTestAssertions.assertOrderItemTaxEquals(
                session = session,
                actualOrderItemTax = dbFaireTaxItemOriginal!!,
                expectedOrderItemTax = orderItemTaxOriginal,
                expectedBrandOrderId = dbFaireBrandOrder.id,
                expectedBrandOrderItemId = dbFaireOrderItem.id,
                expectedDeleted = false,
            )
        }

        val itemsUpdated = order.items.map {
            it.copy(taxItems = listOf(orderItemTaxNew))
        }
        val updatedOrderWithTaxes = order.copy(items = itemsUpdated)

        persistInternalBrandOrder(updatedOrderWithTaxes)

        transactor.callPrimary { session ->
            val dbFaireBrandOrder = FaireBrandOrderQueries.findByTokenOrNull(session, order.token!!.toToken())!!
            val dbFaireOrderItem = dbFaireBrandOrder.getItems(includeDeleted = true).single()
            val dbFaireOrderItemTaxItem = dbFaireOrderItem.getTaxes(includeDeleted = false).single()
            val dbFaireTaxItemOriginal = FaireBrandOrderItemTaxQueries.findOrNull(
                session = session,
                name = orderItemTaxOriginal.name!!,
                dbFaireBrandOrderItemId = dbFaireOrderItem.id,
            )

            FaireBrandOrderPersistorTestAssertions.assertOrderItemTaxEquals(
                session = session,
                actualOrderItemTax = dbFaireTaxItemOriginal!!,
                expectedOrderItemTax = orderItemTaxOriginal,
                expectedBrandOrderId = dbFaireBrandOrder.id,
                expectedBrandOrderItemId = dbFaireOrderItem.id,
                expectedDeleted = true,
            )

            val dbFaireTaxItemNew = FaireBrandOrderItemTaxQueries.findOrNull(
                session = session,
                name = orderItemTaxNew.name!!,
                dbFaireBrandOrderItemId = dbFaireOrderItem.id,
            )!!

            assertThat(dbFaireOrderItemTaxItem.id).isEqualTo(dbFaireTaxItemNew.id)

            FaireBrandOrderPersistorTestAssertions.assertOrderItemTaxEquals(
                session = session,
                actualOrderItemTax = dbFaireTaxItemNew,
                expectedOrderItemTax = orderItemTaxNew,
                expectedBrandOrderId = dbFaireBrandOrder.id,
                expectedBrandOrderItemId = dbFaireOrderItem.id,
                expectedDeleted = false,
            )
        }
    }

    @Test
    fun `persisting an order item with existing tax item matching name and taxType updates the tax item`() {
        val orderItemTax = InternalOrderItem.InternalTaxItem(
            name = "VAT",
            retailerAmount = moneyOf(700, CurrencyUnit.EUR),
            brandAmount = moneyOf(500, CurrencyUnit.EUR),
            brandAdjustmentAmountMinor = 100,
            adjustmentAmountCents = 200,
            country = ISO3166Alpha3.FRA,
            state = null,
            informationalOnly = false,
            refundedAmountCents = 0,
            taxRate = 0.05,
            taxType = TaxItem.Type.VAT,
            taxableItemType = TaxItem.TaxableItemType.ORDER_ITEM,
            initialBrandOrderToken = "bo_token1234",
            brandTaxTreatment = TaxItem.BrandTaxTreatment.NOT_APPLICABLE,
        )

        val orderItemTaxUpdated = orderItemTax.copy(
            retailerAmount = moneyOf(1000, CurrencyUnit.USD),
            brandAmount = moneyOf(800, CurrencyUnit.EUR),
            brandAdjustmentAmountMinor = 170,
            adjustmentAmountCents = 350,
            country = ISO3166Alpha3.DEU,
            state = "Hamburg",
            taxRate = 0.13,
        )

        val order = buildInternalBrandOrder()
        val itemsOriginal = order.items.map {
            it.copy(taxItems = listOf(orderItemTax))
        }
        val orderWithTaxes = order.copy(items = itemsOriginal)

        persistInternalBrandOrder(orderWithTaxes)

        transactor.callPrimary { session ->
            val dbFaireBrandOrder = FaireBrandOrderQueries.findByTokenOrNull(session, order.token!!.toToken())!!
            val dbFaireOrderItem = dbFaireBrandOrder.getItems(includeDeleted = true).single()
            val dbFaireTaxItem = FaireBrandOrderItemTaxQueries.findOrNull(
                session = session,
                name = orderItemTax.name!!,
                dbFaireBrandOrderItemId = dbFaireOrderItem.id,
            )

            FaireBrandOrderPersistorTestAssertions.assertOrderItemTaxEquals(
                session = session,
                actualOrderItemTax = dbFaireTaxItem!!,
                expectedOrderItemTax = orderItemTax,
                expectedBrandOrderId = dbFaireBrandOrder.id,
                expectedBrandOrderItemId = dbFaireOrderItem.id,
                expectedDeleted = false,
            )
        }

        val itemsUpdated = order.items.map {
            it.copy(taxItems = listOf(orderItemTaxUpdated))
        }
        val updatedOrderWithTaxes = order.copy(items = itemsUpdated)

        persistInternalBrandOrder(updatedOrderWithTaxes)

        transactor.callPrimary { session ->
            val dbFaireBrandOrder = FaireBrandOrderQueries.findByTokenOrNull(session, order.token!!.toToken())!!
            val dbFaireOrderItem = dbFaireBrandOrder.getItems(includeDeleted = true).single()
            val dbFaireOrderItemTaxItem = dbFaireOrderItem.getTaxes(includeDeleted = true).single()
            val dbFaireTaxItem = FaireBrandOrderItemTaxQueries.findOrNull(
                session = session,
                name = orderItemTax.name!!,
                dbFaireBrandOrderItemId = dbFaireOrderItem.id,
            )!!

            assertThat(dbFaireOrderItemTaxItem.id).isEqualTo(dbFaireTaxItem.id)

            FaireBrandOrderPersistorTestAssertions.assertOrderItemTaxEquals(
                session = session,
                actualOrderItemTax = dbFaireTaxItem,
                expectedOrderItemTax = orderItemTaxUpdated,
                expectedBrandOrderId = dbFaireBrandOrder.id,
                expectedBrandOrderItemId = dbFaireOrderItem.id,
                expectedDeleted = false,
            )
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
