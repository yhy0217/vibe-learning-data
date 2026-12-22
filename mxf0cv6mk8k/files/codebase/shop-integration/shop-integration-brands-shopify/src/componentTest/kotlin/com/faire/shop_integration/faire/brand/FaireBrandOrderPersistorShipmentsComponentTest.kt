package com.faire.shop_integration.faire.brand

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.Address
import com.faire.proto.data.BrandOrder
import com.faire.retailers.internal_service.InternalBrandOrder
import com.faire.retailers.internal_service.InternalOrderItem
import com.faire.retailers.internal_service.InternalShipment
import com.faire.shipments.ShipmentCarrier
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
internal class FaireBrandOrderPersistorShipmentsComponentTest {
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
    fun `persist newly created shipments for brand order`() {
        // brand order with one shipment
        val canadaPostShipment = InternalShipment(
            token = "s_shipment1",
            trackingCode = "123",
            provider = ShipmentCarrier.CANADA_POST.displayName,
        )
        val brandOrder = buildInternalBrandOrder().copy(shipments = listOf(canadaPostShipment))

        persistInternalBrandOrder(brandOrder)
        FaireBrandOrderPersistorTestAssertions.assertShipments(
            transactor = transactor,
            brandOrderToken = brandOrder.token!!.toToken(),
            expectedShipments = listOf(canadaPostShipment),
        )

        // brand order with multiple shipments
        val unknownCarrierShipment = InternalShipment(
            token = "s_shipment2",
            trackingCode = "456",
            provider = "Mysterious Unknown Carrier",
        )
        val noInfoShipment = InternalShipment(
            token = "shipment3",
        )

        val brandOrderMultipleShipments = buildInternalBrandOrder().copy(
            shipments = listOf(canadaPostShipment, unknownCarrierShipment, noInfoShipment),
        )

        persistInternalBrandOrder(brandOrderMultipleShipments)
        FaireBrandOrderPersistorTestAssertions.assertShipments(
            transactor = transactor,
            brandOrderToken = brandOrder.token!!.toToken(),
            expectedShipments = listOf(canadaPostShipment, unknownCarrierShipment, noInfoShipment),
        )
    }

    @Test
    fun `brand order shipments are ordered by id`() {
        val brandOrder = buildInternalBrandOrder()
        persistInternalBrandOrder(brandOrder)

        transactor.callPrimary { session ->
            val dbFaireBrandOrder = FaireBrandOrderQueries.findByToken(session, brandOrder.token!!.toToken())
            val dbShipment1 = DbFaireBrandShipment(
                token = "s_shipment1".toToken(),
                dbBrandOrder = dbFaireBrandOrder,
                trackingCode = "1",
                provider = null,
            )
            session.save(dbShipment1)

            val dbShipment2 = DbFaireBrandShipment(
                token = "s_shipment2".toToken(),
                dbBrandOrder = dbFaireBrandOrder,
                trackingCode = "2",
                provider = null,
            )
            session.save(dbShipment2)

            assertThat(dbShipment1.id).isLessThan(dbShipment2.id)
            dbFaireBrandOrder.setShipments(listOf(dbShipment2, dbShipment1)) // set in DESC order
            session.update(dbFaireBrandOrder)
        }

        transactor.callPrimaryReadOnly { session ->
            val dbFaireBrandOrder = FaireBrandOrderQueries.findByToken(session, brandOrder.token!!.toToken())
            val dbShipments = dbFaireBrandOrder.getShipments(includeDeleted = false)
            assertThat(dbShipments[0].id).isLessThan(dbShipments[1].id) // retrieved in ASC order
        }
    }

    @Test
    fun `persist updated shipments for brand order`() {
        // persist initial shipments
        val shipment1 = InternalShipment(
            token = "s_shipment1",
            trackingCode = "123",
        )
        val shipment2 = InternalShipment(
            token = "shipment2",
            trackingCode = "456",
        )

        var brandOrder = buildInternalBrandOrder().copy(
            shipments = listOf(shipment1, shipment2),
        )
        val brandOrderToken = brandOrder.token!!.toToken<BRAND_ORDER>()

        persistInternalBrandOrder(brandOrder)
        FaireBrandOrderPersistorTestAssertions.assertShipments(
            transactor = transactor,
            brandOrderToken = brandOrderToken,
            expectedShipments = listOf(shipment1, shipment2),
        )

        // update shipment2
        val updatedShipment2 = shipment2.copy(trackingCode = "abc")
        brandOrder = buildInternalBrandOrder().copy(
            shipments = listOf(shipment1, updatedShipment2),
        )

        persistInternalBrandOrder(brandOrder)
        FaireBrandOrderPersistorTestAssertions.assertShipments(
            transactor = transactor,
            brandOrderToken = brandOrderToken,
            expectedShipments = listOf(shipment1, updatedShipment2),
        )
    }

    @Test
    fun `persist deleted shipments for brand order`() {
        // persist initial shipments
        val shipment1 = InternalShipment(
            token = "s_shipment1",
            trackingCode = "123",
        )
        val shipment2 = InternalShipment(
            token = "shipment2",
            trackingCode = "456",
        )

        var brandOrder = buildInternalBrandOrder().copy(
            shipments = listOf(shipment1, shipment2),
        )
        val brandOrderToken = brandOrder.token!!.toToken<BRAND_ORDER>()

        persistInternalBrandOrder(brandOrder)
        FaireBrandOrderPersistorTestAssertions.assertShipments(
            transactor = transactor,
            brandOrderToken = brandOrderToken,
            expectedShipments = listOf(shipment1, shipment2),
        )

        // delete shipment2
        brandOrder = buildInternalBrandOrder().copy(
            shipments = listOf(shipment1),
        )
        persistInternalBrandOrder(brandOrder)
        FaireBrandOrderPersistorTestAssertions.assertShipments(
            transactor = transactor,
            brandOrderToken = brandOrderToken,
            expectedShipments = listOf(shipment1),
        )
        assertThat(isShipmentDeleted(shipment2.token!!)).isTrue()

        // delete shipment1
        brandOrder = buildInternalBrandOrder().copy(
            shipments = listOf(),
        )
        persistInternalBrandOrder(brandOrder)
        FaireBrandOrderPersistorTestAssertions.assertShipments(
            transactor = transactor,
            brandOrderToken = brandOrderToken,
            expectedShipments = listOf(),
        )
        assertThat(isShipmentDeleted(shipment1.token!!)).isTrue()
    }

    @Test
    fun `persist shipment that returns to brand order after it was removed`() {
        val shipment = InternalShipment(
            token = "s_shipment1",
            trackingCode = "123",
            provider = ShipmentCarrier.USPS.displayName,
        )
        val brandOrderToken = buildInternalBrandOrder().token!!.toToken<BRAND_ORDER>()

        persistInternalBrandOrder(buildInternalBrandOrder().copy(shipments = listOf(shipment)))
        persistInternalBrandOrder(buildInternalBrandOrder().copy(shipments = listOf()))
        val returnedShipment = shipment.copy(
            trackingCode = "456",
            provider = ShipmentCarrier.CANADA_POST.displayName,
        )
        persistInternalBrandOrder(buildInternalBrandOrder().copy(shipments = listOf(returnedShipment)))

        FaireBrandOrderPersistorTestAssertions.assertShipments(
            transactor = transactor,
            brandOrderToken = brandOrderToken,
            expectedShipments = listOf(returnedShipment),
        )
        assertThat(isShipmentDeleted(shipment.token!!)).isFalse()
    }

    private fun isShipmentDeleted(shipmentToken: String): Boolean {
        return transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            session.createYawnProjectedCriteria(DbFaireBrandShipmentTable) { faireBrandShipments ->
                addEq(faireBrandShipments.token, shipmentToken.toToken<SHIPMENT>())
                project(faireBrandShipments.deleted)
            }.uniqueResult()!!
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
