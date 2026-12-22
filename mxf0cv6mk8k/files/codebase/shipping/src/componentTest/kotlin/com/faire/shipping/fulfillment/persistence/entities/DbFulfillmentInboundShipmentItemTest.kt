package com.faire.shipping.fulfillment.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_CONTAINER
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.TestCrdbDefaultCustomModuleAddOn
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.shipping.InboundShipmentCreatedVia.CreatedVia
import com.faire.proto.shipping.InboundShipmentPackageType.PackageType
import com.faire.proto.shipping.InboundShipmentPackagingStrategy.PackagingStrategy
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentContainerDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentItemDbSeeder
import com.faire.shipping.persistence.crdb.ShippingCatalogsEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingOrdersEntitiesModule
import com.faire.shipping.proto.FulfillmentInboundShipmentContainer.ContainerType
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.hibernate.exception.ConstraintViolationException
import org.joda.time.LocalDate
import org.junit.Rule
import org.junit.Test
import javax.persistence.PersistenceException

private const val VENDOR_INVENTORY_ID = "21091185"
private const val VENDOR_SKU = "po_8npzdp6f62"
private const val VENDOR_PRODUCT_NAME = "Each | Prominent maroon bee"
private const val LOT_NUMBER = "12345"

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class DbFulfillmentInboundShipmentItemTest {
    @get:Rule
    val rule = FaireCockroachDbPersistenceTestRule.Builder()
        .withMigrationResourcePath(SHIPPING_CRDB_MIGRATION_PATH)
        .extraModules(
            TestCrdbDefaultCustomModuleAddOn,
            FulfillmentEntitiesModule,
            ShippingOrdersEntitiesModule,
            ShippingCatalogsEntitiesModule,
            ShippingCrdbSchemaSuppressionsModule,
        )
        .build()

    @Inject
    private lateinit var dbFulfillmentInboundShipmentFactory: DbFulfillmentInboundShipment.Factory

    @Inject
    private lateinit var dbFulfillmentInboundShipmentContainerFactory: DbFulfillmentInboundShipmentContainer.Factory

    @Inject
    private lateinit var dbFulfillmentInboundShipmentItemFactory: DbFulfillmentInboundShipmentItem.Factory

    @Inject
    private lateinit var fulfillmentInboundShipmentDbSeeder: FulfillmentInboundShipmentDbSeeder

    @Inject
    private lateinit var fulfillmentInboundShipmentContainerDbSeeder: FulfillmentInboundShipmentContainerDbSeeder

    @Inject
    private lateinit var fulfillmentInboundShipmentItemDbSeeder: FulfillmentInboundShipmentItemDbSeeder

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Test
    fun `factory can create and round-trip a lot-tracked DbFulfillmentInboundShipmentItem`() {
        val productOption = Token.generate<PRODUCT_OPTION>()
        val lotExpiration = LocalDate(2028, 5, 3)

        val token = transactor.callPrimary { session ->
            val shipment = createShipment(session)
            val container = createContainer(session, shipment)
            dbFulfillmentInboundShipmentItemFactory.create(
                session = session,
                container = container,
                vendorInventoryId = VENDOR_INVENTORY_ID,
                expectedQuantity = 250,
                productOptionToken = productOption,
                vendorSku = VENDOR_SKU,
                vendorProductName = VENDOR_PRODUCT_NAME,
                lotNumber = LOT_NUMBER,
                lotExpirationDate = lotExpiration,
            ).token
        }

        transactor.callPrimaryReadOnly { session ->
            val entity = session.createYawnCriteria(DbFulfillmentInboundShipmentItemTable) {
                addEq(it.token, token)
            }.uniqueResult()!!

            with(entity) {
                assertThat(this.token).isEqualTo(token)
                assertThat(productOptionToken).isEqualTo(productOption)
                assertThat(vendorInventoryId).isEqualTo(VENDOR_INVENTORY_ID)
                assertThat(vendorSku).isEqualTo(VENDOR_SKU)
                assertThat(vendorProductName).isEqualTo(VENDOR_PRODUCT_NAME)
                assertThat(expectedQuantity).isEqualTo(250)
                assertThat(receivedQuantity).isNull()
                assertThat(stowedQuantity).isNull()
                assertThat(lotNumber).isEqualTo(LOT_NUMBER)
                assertThat(lotExpirationDate).isEqualTo(lotExpiration)
                assertThat(version).isEqualTo(0L)
            }
        }
    }

    @Test
    fun `unique key rejects a duplicate lot line in the same container`() {
        val lotExpiration = LocalDate(2028, 5, 3)
        val containerToken = transactor.callPrimary { session ->
            val shipment = createShipment(session)
            val container = createContainer(session, shipment)
            dbFulfillmentInboundShipmentItemFactory.create(
                session = session,
                container = container,
                vendorInventoryId = VENDOR_INVENTORY_ID,
                expectedQuantity = 20,
                lotNumber = LOT_NUMBER,
                lotExpirationDate = lotExpiration,
            )
            container.token
        }

        assertThatThrownBy {
            transactor.callPrimary { session ->
                val container = session.createYawnCriteria(DbFulfillmentInboundShipmentContainerTable) {
                    addEq(it.token, containerToken)
                }.uniqueResult()!!
                dbFulfillmentInboundShipmentItemFactory.create(
                    session = session,
                    container = container,
                    vendorInventoryId = VENDOR_INVENTORY_ID,
                    expectedQuantity = 30,
                    lotNumber = LOT_NUMBER,
                    lotExpirationDate = lotExpiration,
                )
            }
        }.isInstanceOf(PersistenceException::class.java)
            .hasCauseInstanceOf(ConstraintViolationException::class.java)
    }

    @Test
    fun `unique key rejects the same lot number with a different expiration date in one container`() {
        val containerToken = transactor.callPrimary { session ->
            val shipment = createShipment(session)
            val container = createContainer(session, shipment)
            dbFulfillmentInboundShipmentItemFactory.create(
                session = session,
                container = container,
                vendorInventoryId = VENDOR_INVENTORY_ID,
                expectedQuantity = 20,
                lotNumber = LOT_NUMBER,
                lotExpirationDate = LocalDate(2028, 5, 3),
            )
            container.token
        }

        // A lot's expiration date is fixed for the whole lot, so a second date for the same lot
        // number in one container is a duplicate line, not a new lot.
        assertThatThrownBy {
            transactor.callPrimary { session ->
                val container = session.createYawnCriteria(DbFulfillmentInboundShipmentContainerTable) {
                    addEq(it.token, containerToken)
                }.uniqueResult()!!
                dbFulfillmentInboundShipmentItemFactory.create(
                    session = session,
                    container = container,
                    vendorInventoryId = VENDOR_INVENTORY_ID,
                    expectedQuantity = 30,
                    lotNumber = LOT_NUMBER,
                    lotExpirationDate = LocalDate(2028, 9, 14),
                )
            }
        }.isInstanceOf(PersistenceException::class.java)
            .hasCauseInstanceOf(ConstraintViolationException::class.java)
    }

    @Test
    fun `the same lot number can carry different expiration dates in different containers`() {
        // Observed in real vendor data: the same SKU and lot number split across boxes with
        // different expiration dates. Cross-container rows never collide on the unique key.
        val shipmentToken = transactor.callPrimary { session ->
            val shipment = createShipment(session)
            val boxOne = createContainer(session, shipment, containerNumber = 1)
            val boxTwo = createContainer(session, shipment, containerNumber = 2)
            dbFulfillmentInboundShipmentItemFactory.create(
                session = session,
                container = boxOne,
                vendorInventoryId = VENDOR_INVENTORY_ID,
                expectedQuantity = 5,
                lotNumber = LOT_NUMBER,
                lotExpirationDate = LocalDate(2026, 7, 31),
            )
            dbFulfillmentInboundShipmentItemFactory.create(
                session = session,
                container = boxTwo,
                vendorInventoryId = VENDOR_INVENTORY_ID,
                expectedQuantity = 5,
                lotNumber = LOT_NUMBER,
                lotExpirationDate = LocalDate(2026, 7, 25),
            )
            shipment.token
        }

        transactor.callPrimaryReadOnly { session ->
            val items = session.createYawnCriteria(DbFulfillmentInboundShipmentItemTable) {
                addEq(it.inboundShipmentToken, shipmentToken)
            }.list()

            assertThat(items.map { it.lotExpirationDate }).containsExactlyInAnyOrder(
                LocalDate(2026, 7, 31),
                LocalDate(2026, 7, 25),
            )
        }
    }

    @Test
    fun `the same SKU can appear with different lots in one container and with the same lot across containers`() {
        val lotExpiration = LocalDate(2028, 5, 3)

        val shipmentToken = transactor.callPrimary { session ->
            val shipment = createShipment(session)
            val boxOne = createContainer(session, shipment, containerNumber = 1)
            val boxTwo = createContainer(session, shipment, containerNumber = 2)

            // Same SKU, two lot numbers, one container: distinct lots, so the DB stores both.
            dbFulfillmentInboundShipmentItemFactory.create(
                session = session,
                container = boxOne,
                vendorInventoryId = VENDOR_INVENTORY_ID,
                expectedQuantity = 20,
                lotNumber = "May26",
                lotExpirationDate = lotExpiration,
            )
            dbFulfillmentInboundShipmentItemFactory.create(
                session = session,
                container = boxOne,
                vendorInventoryId = VENDOR_INVENTORY_ID,
                expectedQuantity = 10,
                lotNumber = "may26",
                lotExpirationDate = lotExpiration,
            )
            // Same SKU, same lot, split across containers.
            dbFulfillmentInboundShipmentItemFactory.create(
                session = session,
                container = boxTwo,
                vendorInventoryId = VENDOR_INVENTORY_ID,
                expectedQuantity = 30,
                lotNumber = "May26",
                lotExpirationDate = lotExpiration,
            )
            shipment.token
        }

        transactor.callPrimaryReadOnly { session ->
            val items = session.createYawnCriteria(DbFulfillmentInboundShipmentItemTable) {
                addEq(it.inboundShipmentToken, shipmentToken)
            }.list()

            assertThat(items).hasSize(3)
            assertThat(items.map { it.lotNumber }).containsExactlyInAnyOrder("May26", "may26", "May26")
        }
    }

    @Test
    fun `non-lot rows with the same SKU and container coexist at the DB level`() {
        val shipmentToken = transactor.callPrimary { session ->
            val shipment = createShipment(session)
            val container = createContainer(session, shipment)
            repeat(2) {
                dbFulfillmentInboundShipmentItemFactory.create(
                    session = session,
                    container = container,
                    vendorInventoryId = VENDOR_INVENTORY_ID,
                    expectedQuantity = 10,
                )
            }
            shipment.token
        }

        transactor.callPrimaryReadOnly { session ->
            val items = session.createYawnCriteria(DbFulfillmentInboundShipmentItemTable) {
                addEq(it.inboundShipmentToken, shipmentToken)
            }.list()

            // MySQL and CockroachDB treat NULL lot columns as distinct in the unique key, so the DB does not
            // dedupe non-lot lines; the service layer owns non-lot idempotency.
            assertThat(items).hasSize(2)
            assertThat(items.map { it.lotNumber }).containsExactly(null, null)
        }
    }

    @Test
    fun `item without a vendor inventory id round-trips with its product token`() {
        val product = Token.generate<PRODUCT>()
        val containerToken = seedContainerToken()

        val token = fulfillmentInboundShipmentItemDbSeeder.seed(
            inboundShipmentContainerToken = containerToken,
            vendorInventoryId = null,
            productToken = product,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbItem = session.createYawnCriteria(DbFulfillmentInboundShipmentItemTable) {
                addEq(it.token, token)
            }.uniqueResult()!!

            with(dbItem) {
                assertThat(vendorInventoryId).isNull()
                assertThat(productToken).isEqualTo(product)
            }
        }
    }

    @Test
    fun `unique key accepts two lines with no vendor inventory id in the same container`() {
        val containerToken = seedContainerToken()

        fulfillmentInboundShipmentItemDbSeeder.seed(containerToken, vendorInventoryId = null)
        fulfillmentInboundShipmentItemDbSeeder.seed(containerToken, vendorInventoryId = null)

        transactor.callPrimaryReadOnly { session ->
            val dbItems = session.createYawnCriteria(DbFulfillmentInboundShipmentItemTable) {
                addEq(it.inboundShipmentContainerToken, containerToken)
            }.list()

            assertThat(dbItems.map { it.vendorInventoryId }).containsExactly(null, null)
        }
    }

    private fun seedContainerToken(): Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER> =
        fulfillmentInboundShipmentContainerDbSeeder.seed(
            inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seed(),
        )

    private fun createShipment(session: WriteSession): DbFulfillmentInboundShipment {
        return dbFulfillmentInboundShipmentFactory.create(
            session = session,
            brandToken = Token.generate<BRAND>(),
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            status = Status.DRAFT,
            packageType = PackageType.BOX,
            packagingStrategy = PackagingStrategy.MULTIPLE_SKUS_PER_CONTAINER,
            createdVia = CreatedVia.BRAND_PORTAL,
        )
    }

    private fun createContainer(
        session: WriteSession,
        shipment: DbFulfillmentInboundShipment,
        containerNumber: Int = 1,
    ): DbFulfillmentInboundShipmentContainer {
        return dbFulfillmentInboundShipmentContainerFactory.create(
            session = session,
            inboundShipmentToken = shipment.token,
            containerType = ContainerType.BOX,
            containerNumber = containerNumber,
        )
    }
}
