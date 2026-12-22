package com.faire.shipping.fulfillment.service

import com.faire.api.isIllegalStateException
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_CENTER
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_CONTAINER
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.TestCrdbDefaultCustomModuleAddOn
import com.faire.persistence.Transactor
import com.faire.proto.shipping.InboundShipmentCreatedVia.CreatedVia
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.fulfillment.persistence.FulfillmentCenterDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentContainerDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentItemDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentTestHelper
import com.faire.shipping.fulfillment.persistence.FulfillmentProductVendorMatchDbSeeder
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipment
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipmentContainer
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipmentItem
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentEntitiesModule
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentContainerQueries
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentQueries
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.CONTAINER_NUMBER
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.EXPECTED_QUANTITY
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.EXTERNAL_CONTAINER_ID
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.EXTERNAL_FULFILLMENT_CENTER_ID
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.EXTERNAL_ID
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.LAST_SYNCED_AT
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.LOT_EXPIRATION_DATE
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.LOT_NUMBER
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.OTHER_CONTAINER_NUMBER
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.OTHER_EXTERNAL_CONTAINER_ID
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.OTHER_VENDOR_INVENTORY_ID
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.PURCHASE_ORDER_NUMBER
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.VENDOR_INVENTORY_ID
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.VENDOR_SKU
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.VENDOR_UPDATED_AT
import com.faire.shipping.persistence.crdb.ShippingCatalogsEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingOrdersEntitiesModule
import com.faire.shipping.proto.FulfillmentVendor
import io.mockk.mockk
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.joda.time.LocalDate
import org.junit.Rule
import org.junit.Test
import com.faire.shipping.proto.FulfillmentInboundShipmentContainer.Status as ContainerStatus

private const val STOWED_VENDOR_STATUS = "Stowed"
private const val CANCELLED_VENDOR_STATUS = "Cancelled"
private const val COMPLETED_VENDOR_STATUS = "Completed"
private const val UPDATED_PURCHASE_ORDER_NUMBER = "PO-2"
private const val STALE_EXPECTED_QUANTITY = 99
private const val NEW_EXTERNAL_CONTAINER_ID = "box_300"
private const val OTHER_NEW_EXTERNAL_CONTAINER_ID = "box_400"
private const val EDITED_EXPECTED_QUANTITY = 10
private const val OTHER_LOT_NUMBER = "LOT-B"
private const val VENDOR_PRODUCT_ID = "vp_1"
private const val MISSING_FAIRE_FULFILLMENT_CENTER_MESSAGE =
    "No Faire fulfillment center for SHIPBOB warehouse fc_1 on inbound shipment wro_123"
private val EARLIER_VENDOR_UPDATED_AT = DateTime(2026, 1, 12, 12, 0)
private val EARLIER_LAST_SYNCED_AT = DateTime(2026, 8, 20, 11, 0)

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentIngestorTest {
    @get:Rule
    val rule = FaireCockroachDbPersistenceTestRule.Builder()
        .withMigrationResourcePath(SHIPPING_CRDB_MIGRATION_PATH)
        .extraModules(
            TestCrdbDefaultCustomModuleAddOn,
            FulfillmentEntitiesModule,
            ShippingOrdersEntitiesModule,
            ShippingCatalogsEntitiesModule,
            ShippingCrdbSchemaSuppressionsModule,
            StubVendorClientModule,
        )
        .build()

    private object StubVendorClientModule : KAbstractModule() {
        override fun configure() {
            bind<FulfillmentVendorClient>().toInstance(mockk(relaxed = true))
        }
    }

    @Inject
    private lateinit var fulfillmentInboundShipmentIngestor: FulfillmentInboundShipmentIngestor

    @Inject
    private lateinit var fulfillmentInboundShipmentDbSeeder: FulfillmentInboundShipmentDbSeeder

    @Inject
    private lateinit var fulfillmentCenterDbSeeder: FulfillmentCenterDbSeeder

    @Inject
    private lateinit var fulfillmentProductVendorMatchDbSeeder: FulfillmentProductVendorMatchDbSeeder

    @Inject
    private lateinit var fulfillmentInboundShipmentContainerDbSeeder: FulfillmentInboundShipmentContainerDbSeeder

    @Inject
    private lateinit var fulfillmentInboundShipmentItemDbSeeder: FulfillmentInboundShipmentItemDbSeeder

    @Inject
    private lateinit var fulfillmentInboundShipmentTestHelper: FulfillmentInboundShipmentTestHelper

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `persists inbound shipment, containers, items, and Faire fulfillment center token`() {
        val brandToken = Token.generate<BRAND>()
        val fulfillmentCenterToken = seedFulfillmentCenter()
        clock.setNow(LAST_SYNCED_AT)

        val result = createOrUpdate(
            brandToken = brandToken,
            vendorContainers = listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    items = listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorItem()),
                ),
            ),
        )

        assertThat(result.vendorFieldsWritten).isTrue()
        assertStoredHeader(result.inboundShipmentToken) {
            assertThat(this.brandToken).isEqualTo(brandToken)
            assertThat(vendorId).isEqualTo(EXTERNAL_ID)
            assertThat(this.fulfillmentCenterToken).isEqualTo(fulfillmentCenterToken)
            assertThat(lastSyncedAt).isEqualTo(LAST_SYNCED_AT)
        }
        assertStoredContainers(result.inboundShipmentToken) {
            assertThat(single().externalContainerId).isEqualTo(EXTERNAL_CONTAINER_ID)
        }
        assertStoredItems(result.inboundShipmentToken) {
            with(single()) {
                assertThat(vendorInventoryId).isEqualTo(VENDOR_INVENTORY_ID)
                assertThat(vendorSku).isEqualTo(VENDOR_SKU)
                assertThat(expectedQuantity).isEqualTo(EXPECTED_QUANTITY)
                assertThat(productOptionToken).isNull()
            }
        }
    }

    @Test
    fun `stale vendor snapshot skips containers and items and still stamps lastSyncedAt`() {
        val brandToken = Token.generate<BRAND>()
        seedFulfillmentCenter()
        clock.setNow(EARLIER_LAST_SYNCED_AT)
        val created = createOrUpdate(
            brandToken = brandToken,
            inboundShipment = FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(
                vendorLastUpdatedAt = VENDOR_UPDATED_AT,
            ),
            vendorContainers = listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    items = listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorItem()),
                ),
            ),
        )

        clock.setNow(LAST_SYNCED_AT)
        val stale = createOrUpdate(
            brandToken = brandToken,
            inboundShipment = FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(
                vendorLastUpdatedAt = EARLIER_VENDOR_UPDATED_AT,
                purchaseOrderNumber = UPDATED_PURCHASE_ORDER_NUMBER,
            ),
            vendorContainers = listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    items = listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorItem(expectedQuantity = STALE_EXPECTED_QUANTITY)),
                ),
            ),
        )

        with(stale) {
            assertThat(vendorFieldsWritten).isFalse()
            assertThat(inboundShipmentToken).isEqualTo(created.inboundShipmentToken)
        }
        assertStoredHeader(stale.inboundShipmentToken) {
            assertThat(purchaseOrderNumber).isEqualTo(PURCHASE_ORDER_NUMBER)
            assertThat(lastSyncedAt).isEqualTo(LAST_SYNCED_AT)
        }
        assertStoredItems(stale.inboundShipmentToken) {
            assertThat(single().expectedQuantity).isEqualTo(EXPECTED_QUANTITY)
        }
    }

    @Test
    fun `brand mismatch skips containers and items and does not stamp lastSyncedAt`() {
        val existingBrandToken = Token.generate<BRAND>()
        val incomingBrandToken = Token.generate<BRAND>()
        val inboundShipmentToken = seedExistingInboundShipment(existingBrandToken)
        seedFulfillmentCenter()
        clock.setNow(LAST_SYNCED_AT)

        val result = createOrUpdate(
            brandToken = incomingBrandToken,
            vendorContainers = listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    items = listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorItem()),
                ),
            ),
        )

        assertThat(
            TestErrorAppender.removeMessagesContaining(
                "Skipping inbound shipment write because brand token does not match the existing row",
            ),
        ).isTrue()
        with(result) {
            assertThat(vendorFieldsWritten).isFalse()
            assertThat(this.inboundShipmentToken).isEqualTo(inboundShipmentToken)
        }
        assertStoredHeader(inboundShipmentToken) {
            assertThat(brandToken).isEqualTo(existingBrandToken)
            assertThat(lastSyncedAt).isNull()
        }
        assertStoredContainers(inboundShipmentToken) {
            assertThat(this).isEmpty()
        }
        assertStoredItems(inboundShipmentToken) {
            assertThat(this).isEmpty()
        }
    }

    @Test
    fun `missing Faire fulfillment center throws and does not persist`() {
        val brandToken = Token.generate<BRAND>()

        assertThatThrownBy {
            createOrUpdate(
                brandToken = brandToken,
                vendorContainers = listOf(
                    FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                        items = listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorItem()),
                    ),
                ),
            )
        }.isIllegalStateException(MISSING_FAIRE_FULFILLMENT_CENTER_MESSAGE)

        transactor.callPrimaryReadOnly { session ->
            assertThat(
                FulfillmentInboundShipmentQueries.singleOrNullByVendorAndVendorId(
                    session = session,
                    fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                    vendorId = EXTERNAL_ID,
                ),
            ).isNull()
        }
    }

    @Test
    fun `empty vendor containers persist the inbound shipment and write no children`() {
        val brandToken = Token.generate<BRAND>()
        seedFulfillmentCenter()
        clock.setNow(LAST_SYNCED_AT)

        val result = createOrUpdate(
            brandToken = brandToken,
            vendorContainers = listOf(),
        )

        assertThat(result.vendorFieldsWritten).isTrue()
        assertStoredHeader(result.inboundShipmentToken) {
            assertThat(vendorId).isEqualTo(EXTERNAL_ID)
            assertThat(lastSyncedAt).isEqualTo(LAST_SYNCED_AT)
        }
        assertStoredContainers(result.inboundShipmentToken) {
            assertThat(this).isEmpty()
        }
        assertStoredItems(result.inboundShipmentToken) {
            assertThat(this).isEmpty()
        }
    }

    @Test
    fun `skipped vendor box is omitted from items while sibling is written`() {
        val brandToken = Token.generate<BRAND>()
        val inboundShipmentToken = seedExistingInboundShipment(brandToken)
        seedFulfillmentCenter()
        fulfillmentInboundShipmentContainerDbSeeder.seed(
            inboundShipmentToken = inboundShipmentToken,
            containerNumber = CONTAINER_NUMBER,
            status = ContainerStatus.STOWED,
            externalContainerId = EXTERNAL_CONTAINER_ID,
            vendorStatus = STOWED_VENDOR_STATUS,
        )
        clock.setNow(LAST_SYNCED_AT)

        val result = createOrUpdate(
            brandToken = brandToken,
            vendorContainers = listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    status = ContainerStatus.CANCELLED,
                    vendorStatus = CANCELLED_VENDOR_STATUS,
                    items = listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorItem()),
                ),
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    externalContainerId = OTHER_EXTERNAL_CONTAINER_ID,
                    containerNumber = OTHER_CONTAINER_NUMBER,
                    status = ContainerStatus.AWAITING,
                    vendorStatus = COMPLETED_VENDOR_STATUS,
                    items = listOf(
                        FulfillmentInboundShipmentVendorResponseFactory.vendorItem(vendorInventoryId = OTHER_VENDOR_INVENTORY_ID),
                    ),
                ),
            ),
        )

        assertThat(result.inboundShipmentToken).isEqualTo(inboundShipmentToken)
        val siblingContainerToken = storedContainerToken(inboundShipmentToken, OTHER_EXTERNAL_CONTAINER_ID)
        assertStoredContainers(inboundShipmentToken) {
            assertThat(this).hasSize(2)
            assertThat(single { it.externalContainerId == EXTERNAL_CONTAINER_ID }.status)
                .isEqualTo(ContainerStatus.STOWED)
        }
        assertStoredItems(inboundShipmentToken) {
            with(single()) {
                assertThat(vendorInventoryId).isEqualTo(OTHER_VENDOR_INVENTORY_ID)
                assertThat(inboundShipmentContainerToken).isEqualTo(siblingContainerToken)
            }
        }
    }

    @Test
    fun `same vendor inventory on two boxes persists two item rows`() {
        val brandToken = Token.generate<BRAND>()
        seedFulfillmentCenter()
        clock.setNow(LAST_SYNCED_AT)

        val result = createOrUpdate(
            brandToken = brandToken,
            vendorContainers = listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    items = listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorItem()),
                ),
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    externalContainerId = OTHER_EXTERNAL_CONTAINER_ID,
                    containerNumber = OTHER_CONTAINER_NUMBER,
                    items = listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorItem()),
                ),
            ),
        )

        assertStoredContainers(result.inboundShipmentToken) {
            assertThat(this).hasSize(2)
        }
        assertStoredItems(result.inboundShipmentToken) {
            assertThat(this).hasSize(2)
            assertThat(asSequence().map { it.vendorInventoryId }.distinct().toList())
                .containsExactly(VENDOR_INVENTORY_ID)
            assertThat(asSequence().map { it.inboundShipmentContainerToken }.distinct().toList())
                .hasSize(2)
        }
    }

    @Test
    fun `sets product option and product tokens from unique vendor inventory match`() {
        val brandToken = Token.generate<BRAND>()
        val matchedProductToken = Token.generate<PRODUCT>()
        val matchedProductOptionToken = Token.generate<PRODUCT_OPTION>()
        seedFulfillmentCenter()
        seedVendorMatch(productOptionToken = matchedProductOptionToken, productToken = matchedProductToken)
        clock.setNow(LAST_SYNCED_AT)

        val result = createOrUpdate(
            brandToken = brandToken,
            vendorContainers = listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    items = listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorItem()),
                ),
            ),
        )

        assertStoredItems(result.inboundShipmentToken) {
            with(single()) {
                assertThat(productOptionToken).isEqualTo(matchedProductOptionToken)
                assertThat(productToken).isEqualTo(matchedProductToken)
            }
        }
    }

    @Test
    fun `sets product option token when a product-level match sits beside the option match`() {
        val brandToken = Token.generate<BRAND>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        seedFulfillmentCenter()
        seedVendorMatch(productOptionToken = null)
        seedVendorMatch(productOptionToken = productOptionToken)
        clock.setNow(LAST_SYNCED_AT)

        val result = createOrUpdate(
            brandToken = brandToken,
            vendorContainers = listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    items = listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorItem()),
                ),
            ),
        )

        assertStoredItems(result.inboundShipmentToken) {
            assertThat(single().productOptionToken).isEqualTo(productOptionToken)
        }
    }

    @Test
    fun `leaves product option token null when only a product-level match exists`() {
        val brandToken = Token.generate<BRAND>()
        seedFulfillmentCenter()
        seedVendorMatch(productOptionToken = null)
        clock.setNow(LAST_SYNCED_AT)

        val result = createOrUpdate(
            brandToken = brandToken,
            vendorContainers = listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    items = listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorItem()),
                ),
            ),
        )

        assertStoredItems(result.inboundShipmentToken) {
            assertThat(single().productOptionToken).isNull()
        }
    }

    @Test
    fun `leaves product option token null when the inventory id matches two option tokens`() {
        val brandToken = Token.generate<BRAND>()
        seedFulfillmentCenter()
        seedVendorMatch(productOptionToken = Token.generate())
        seedVendorMatch(productOptionToken = Token.generate())
        clock.setNow(LAST_SYNCED_AT)

        val result = createOrUpdate(
            brandToken = brandToken,
            vendorContainers = listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    items = listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorItem()),
                ),
            ),
        )

        assertStoredItems(result.inboundShipmentToken) {
            assertThat(single().productOptionToken).isNull()
        }
    }

    @Test
    fun `boxes replaced with new ids, a new order, an edited quantity and a new lot keep their stored boxes`() {
        val brandToken = Token.generate<BRAND>()
        seedFulfillmentCenter()
        clock.setNow(LAST_SYNCED_AT)
        val inboundShipmentToken = createOrUpdate(
            brandToken = brandToken,
            vendorContainers = listOf(
                vendorBox(EXTERNAL_CONTAINER_ID, CONTAINER_NUMBER, VENDOR_INVENTORY_ID),
                vendorBox(OTHER_EXTERNAL_CONTAINER_ID, OTHER_CONTAINER_NUMBER, OTHER_VENDOR_INVENTORY_ID),
            ),
        ).inboundShipmentToken
        val containerToken = storedContainerToken(inboundShipmentToken, EXTERNAL_CONTAINER_ID)
        val otherContainerToken = storedContainerToken(inboundShipmentToken, OTHER_EXTERNAL_CONTAINER_ID)

        createOrUpdate(
            brandToken = brandToken,
            vendorContainers = listOf(
                vendorBox(
                    externalContainerId = NEW_EXTERNAL_CONTAINER_ID,
                    containerNumber = CONTAINER_NUMBER,
                    vendorInventoryId = OTHER_VENDOR_INVENTORY_ID,
                    lotNumber = LOT_NUMBER,
                    lotExpirationDate = LOT_EXPIRATION_DATE,
                ),
                vendorBox(
                    externalContainerId = OTHER_NEW_EXTERNAL_CONTAINER_ID,
                    containerNumber = OTHER_CONTAINER_NUMBER,
                    vendorInventoryId = VENDOR_INVENTORY_ID,
                    expectedQuantity = EDITED_EXPECTED_QUANTITY,
                ),
            ),
        )

        assertStoredContainers(inboundShipmentToken) {
            assertThat(map { Triple(it.token, it.externalContainerId, it.containerNumber) }).containsExactlyInAnyOrder(
                Triple(otherContainerToken, NEW_EXTERNAL_CONTAINER_ID, CONTAINER_NUMBER),
                Triple(containerToken, OTHER_NEW_EXTERNAL_CONTAINER_ID, OTHER_CONTAINER_NUMBER),
            )
        }
        assertStoredItems(inboundShipmentToken) {
            assertThat(map { listOf(it.vendorInventoryId, it.expectedQuantity, it.lotNumber, it.lotExpirationDate) })
                .containsExactlyInAnyOrder(
                    listOf(OTHER_VENDOR_INVENTORY_ID, EXPECTED_QUANTITY, LOT_NUMBER, LOT_EXPIRATION_DATE),
                    listOf(VENDOR_INVENTORY_ID, EDITED_EXPECTED_QUANTITY, null, null),
                )
        }
    }

    @Test
    fun `an edit that gives a kept box a new id and removes another box leaves only the vendor's box live`() {
        val brandToken = Token.generate<BRAND>()
        seedFulfillmentCenter()
        clock.setNow(LAST_SYNCED_AT)
        val inboundShipmentToken = createOrUpdate(
            brandToken = brandToken,
            vendorContainers = listOf(
                vendorBox(EXTERNAL_CONTAINER_ID, CONTAINER_NUMBER, VENDOR_INVENTORY_ID),
                vendorBox(OTHER_EXTERNAL_CONTAINER_ID, OTHER_CONTAINER_NUMBER, OTHER_VENDOR_INVENTORY_ID),
            ),
        ).inboundShipmentToken
        val containerToken = storedContainerToken(inboundShipmentToken, EXTERNAL_CONTAINER_ID)

        createOrUpdate(
            brandToken = brandToken,
            vendorContainers = listOf(vendorBox(NEW_EXTERNAL_CONTAINER_ID, CONTAINER_NUMBER, VENDOR_INVENTORY_ID)),
        )

        assertStoredContainers(inboundShipmentToken) {
            assertThat(map { it.token to it.externalContainerId })
                .containsExactly(containerToken to NEW_EXTERNAL_CONTAINER_ID)
        }
        assertStoredItems(inboundShipmentToken) {
            assertThat(map { it.vendorInventoryId to it.expectedQuantity })
                .containsExactly(VENDOR_INVENTORY_ID to EXPECTED_QUANTITY)
        }
    }

    @Test
    fun `a submitted draft box keeps its row through edits and a lot that comes back is restored`() {
        val brandToken = Token.generate<BRAND>()
        seedFulfillmentCenter()
        clock.setNow(LAST_SYNCED_AT)
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seed(
            brandToken = brandToken,
            createdVia = CreatedVia.BRAND_PORTAL,
            externalId = EXTERNAL_ID,
        )
        val draftContainerToken = fulfillmentInboundShipmentContainerDbSeeder.seed(
            inboundShipmentToken = inboundShipmentToken,
        )
        val removedDraftItemToken = fulfillmentInboundShipmentItemDbSeeder.seed(
            inboundShipmentContainerToken = draftContainerToken,
            deletedAt = EARLIER_LAST_SYNCED_AT,
        )
        fulfillmentInboundShipmentItemDbSeeder.seed(
            inboundShipmentContainerToken = draftContainerToken,
            vendorInventoryId = VENDOR_INVENTORY_ID,
        )
        createOrUpdate(
            brandToken = brandToken,
            vendorContainers = listOf(
                vendorBox(EXTERNAL_CONTAINER_ID, CONTAINER_NUMBER, VENDOR_INVENTORY_ID, lotNumber = LOT_NUMBER),
            ),
        )
        val firstLotItemToken = storedLiveItemToken(inboundShipmentToken)

        createOrUpdate(
            brandToken = brandToken,
            vendorContainers = listOf(
                vendorBox(NEW_EXTERNAL_CONTAINER_ID, CONTAINER_NUMBER, VENDOR_INVENTORY_ID, lotNumber = OTHER_LOT_NUMBER),
            ),
        )
        createOrUpdate(
            brandToken = brandToken,
            vendorContainers = listOf(
                vendorBox(OTHER_NEW_EXTERNAL_CONTAINER_ID, CONTAINER_NUMBER, VENDOR_INVENTORY_ID, lotNumber = LOT_NUMBER),
            ),
        )

        assertStoredContainers(inboundShipmentToken) {
            assertThat(map { it.token to it.externalContainerId })
                .containsExactly(draftContainerToken to OTHER_NEW_EXTERNAL_CONTAINER_ID)
        }
        assertStoredItems(inboundShipmentToken) {
            assertThat(map { it.token to it.lotNumber }).containsExactly(firstLotItemToken to LOT_NUMBER)
        }
        fulfillmentInboundShipmentTestHelper.assertStoredItems(inboundShipmentToken) {
            assertThat(single { it.token == removedDraftItemToken }.deletedAt).isEqualTo(EARLIER_LAST_SYNCED_AT)
        }
    }

    @Test
    fun `a box the vendor drops and then sends again is restored with its items`() {
        val brandToken = Token.generate<BRAND>()
        seedFulfillmentCenter()
        clock.setNow(LAST_SYNCED_AT)
        val bothBoxes = listOf(
            vendorBox(EXTERNAL_CONTAINER_ID, CONTAINER_NUMBER, VENDOR_INVENTORY_ID),
            vendorBox(OTHER_EXTERNAL_CONTAINER_ID, OTHER_CONTAINER_NUMBER, OTHER_VENDOR_INVENTORY_ID),
        )
        val inboundShipmentToken = createOrUpdate(brandToken = brandToken, vendorContainers = bothBoxes)
            .inboundShipmentToken
        val droppedBoxToken = storedContainerToken(inboundShipmentToken, OTHER_EXTERNAL_CONTAINER_ID)
        val droppedItemToken = transactor.callPrimaryReadOnly { session ->
            FulfillmentInboundShipmentItemQueries.findByInboundShipmentToken(session, inboundShipmentToken)
                .single { it.vendorInventoryId == OTHER_VENDOR_INVENTORY_ID }
                .token
        }

        createOrUpdate(brandToken = brandToken, vendorContainers = bothBoxes.take(1))

        fulfillmentInboundShipmentTestHelper.assertStoredItems(inboundShipmentToken) {
            assertThat(single { it.token == droppedItemToken }.deletedAt).isEqualTo(LAST_SYNCED_AT)
        }

        createOrUpdate(brandToken = brandToken, vendorContainers = bothBoxes)

        fulfillmentInboundShipmentTestHelper.assertStoredContainers(inboundShipmentToken) {
            assertThat(map { it.externalContainerId to it.deletedAt })
                .containsExactlyInAnyOrder(EXTERNAL_CONTAINER_ID to null, OTHER_EXTERNAL_CONTAINER_ID to null)
            assertThat(single { it.externalContainerId == OTHER_EXTERNAL_CONTAINER_ID }.token)
                .isEqualTo(droppedBoxToken)
        }
        fulfillmentInboundShipmentTestHelper.assertStoredItems(inboundShipmentToken) {
            assertThat(map { it.vendorInventoryId to it.deletedAt })
                .containsExactlyInAnyOrder(VENDOR_INVENTORY_ID to null, OTHER_VENDOR_INVENTORY_ID to null)
            with(single { it.vendorInventoryId == OTHER_VENDOR_INVENTORY_ID }) {
                assertThat(token).isEqualTo(droppedItemToken)
                assertThat(inboundShipmentContainerToken).isEqualTo(droppedBoxToken)
            }
        }
    }

    private fun createOrUpdate(
        brandToken: Token<BRAND>,
        inboundShipment: FulfillmentInboundShipmentResponse = FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(),
        vendorContainers: List<FulfillmentInboundShipmentContainerResponse>,
    ): FulfillmentInboundShipmentCreateOrUpdateResult =
        fulfillmentInboundShipmentIngestor.createOrUpdate(
            brandToken = brandToken,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            inboundShipment = inboundShipment,
            vendorContainers = vendorContainers,
        )

    private fun vendorBox(
        externalContainerId: String,
        containerNumber: Int,
        vendorInventoryId: String,
        expectedQuantity: Int = EXPECTED_QUANTITY,
        lotNumber: String? = null,
        lotExpirationDate: LocalDate? = null,
    ): FulfillmentInboundShipmentContainerResponse = FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
        externalContainerId = externalContainerId,
        containerNumber = containerNumber,
        items = listOf(
            FulfillmentInboundShipmentVendorResponseFactory.vendorItem(
                vendorInventoryId = vendorInventoryId,
                expectedQuantity = expectedQuantity,
                lotNumber = lotNumber,
                lotExpirationDate = lotExpirationDate,
            ),
        ),
    )

    private fun seedFulfillmentCenter(): Token<FULFILLMENT_CENTER> =
        fulfillmentCenterDbSeeder.seed(externalFulfillmentCenterId = EXTERNAL_FULFILLMENT_CENTER_ID)

    private fun seedVendorMatch(
        productOptionToken: Token<PRODUCT_OPTION>?,
        productToken: Token<PRODUCT> = Token.generate(),
    ) {
        fulfillmentProductVendorMatchDbSeeder.seed(
            vendorInventoryId = VENDOR_INVENTORY_ID,
            productToken = productToken,
            productOptionToken = productOptionToken,
            vendorProductId = VENDOR_PRODUCT_ID,
            syncedAt = LAST_SYNCED_AT,
        )
    }

    private fun seedExistingInboundShipment(brandToken: Token<BRAND>): Token<FULFILLMENT_INBOUND_SHIPMENT> =
        fulfillmentInboundShipmentDbSeeder.seed(
            brandToken = brandToken,
            externalId = EXTERNAL_ID,
        )

    private fun storedContainerToken(
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        externalContainerId: String,
    ): Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER> =
        transactor.callPrimaryReadOnly { session ->
            FulfillmentInboundShipmentContainerQueries.findByInboundShipmentToken(
                session = session,
                inboundShipmentToken = inboundShipmentToken,
            ).single { it.externalContainerId == externalContainerId }.token
        }

    private fun storedLiveItemToken(
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
    ): Token<FULFILLMENT_INBOUND_SHIPMENT_ITEM> =
        transactor.callPrimaryReadOnly { session ->
            FulfillmentInboundShipmentItemQueries.findByInboundShipmentToken(
                session = session,
                inboundShipmentToken = inboundShipmentToken,
            ).single().token
        }

    private fun assertStoredHeader(
        token: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        assertions: DbFulfillmentInboundShipment.() -> Unit,
    ) {
        transactor.callPrimaryReadOnly { session ->
            FulfillmentInboundShipmentQueries.findByToken(session, token).assertions()
        }
    }

    private fun assertStoredContainers(
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        assertions: List<DbFulfillmentInboundShipmentContainer>.() -> Unit,
    ) {
        transactor.callPrimaryReadOnly { session ->
            FulfillmentInboundShipmentContainerQueries.findByInboundShipmentToken(
                session,
                inboundShipmentToken,
            ).assertions()
        }
    }

    private fun assertStoredItems(
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        assertions: List<DbFulfillmentInboundShipmentItem>.() -> Unit,
    ) {
        transactor.callPrimaryReadOnly { session ->
            FulfillmentInboundShipmentItemQueries.findByInboundShipmentToken(
                session,
                inboundShipmentToken,
            ).assertions()
        }
    }
}
