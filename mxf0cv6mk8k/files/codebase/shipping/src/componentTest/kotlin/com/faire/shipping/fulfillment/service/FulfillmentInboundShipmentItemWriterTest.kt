package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_CONTAINER
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.ReadSession
import com.faire.persistence.TestCrdbDefaultCustomModuleAddOn
import com.faire.persistence.Transactor
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentContainerDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentItemDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentTestHelper
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipmentContainer
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipmentItem
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentEntitiesModule
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentContainerQueries
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.CONTAINER_NUMBER
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.EXPECTED_QUANTITY
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.EXTERNAL_CONTAINER_ID
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.LOT_EXPIRATION_DATE
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.LOT_NUMBER
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.OTHER_CONTAINER_NUMBER
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.OTHER_EXTERNAL_CONTAINER_ID
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.OTHER_VENDOR_INVENTORY_ID
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.RECEIVED_QUANTITY
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.STOWED_QUANTITY
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.VENDOR_INVENTORY_ID
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.VENDOR_PRODUCT_NAME
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.VENDOR_SKU
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.VENDOR_STATUS
import com.faire.shipping.persistence.crdb.ShippingCatalogsEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingOrdersEntitiesModule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.Rule
import org.junit.Test
import java.time.Duration

private const val UPDATED_VENDOR_SKU = "SKU-100-B"
private const val UPDATED_EXPECTED_QUANTITY = 10
private const val UPDATED_RECEIVED_QUANTITY = 8
private const val UPDATED_STOWED_QUANTITY = 7
private const val SEEDED_EXPECTED_QUANTITY = 1
private const val DUPLICATE_ITEM_EXPECTED_QUANTITY = 99
private const val MAX_ITEMS_PER_CONTAINER = 1000
private const val OTHER_LOT_NUMBER = "LOT-B"
private val SYNCED_AT = DateTime(2026, 2, 2, 9, 0)
private val DELETED_AT = DateTime(2026, 1, 15, 9, 0)

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentItemWriterTest {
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
    private lateinit var fulfillmentInboundShipmentDbSeeder: FulfillmentInboundShipmentDbSeeder

    @Inject
    private lateinit var fulfillmentInboundShipmentContainerDbSeeder: FulfillmentInboundShipmentContainerDbSeeder

    @Inject
    private lateinit var dbFulfillmentInboundShipmentItemFactory: DbFulfillmentInboundShipmentItem.Factory

    @Inject
    private lateinit var fulfillmentInboundShipmentItemDbSeeder: FulfillmentInboundShipmentItemDbSeeder

    @Inject
    private lateinit var fulfillmentInboundShipmentItemWriter: FulfillmentInboundShipmentItemWriter

    @Inject
    private lateinit var fulfillmentInboundShipmentTestHelper: FulfillmentInboundShipmentTestHelper

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `create lot row persists zeros and leaves vendorProductName null`() {
        val inboundShipmentToken = seedInboundShipment()
        val containerToken = seedInboundShipmentContainer(inboundShipmentToken)

        createOrUpdate(
            inboundShipmentToken = inboundShipmentToken,
            vendorContainers = listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    items = listOf(
                        FulfillmentInboundShipmentVendorResponseFactory.vendorItem(
                            expectedQuantity = 0,
                            receivedQuantity = 0,
                            stowedQuantity = 0,
                        ),
                    ),
                ),
            ),
            containerTokensByExternalId = mapOf(EXTERNAL_CONTAINER_ID to containerToken),
        )

        assertStoredItems(containerToken) {
            with(single()) {
                assertThat(this.inboundShipmentToken).isEqualTo(inboundShipmentToken)
                assertThat(inboundShipmentContainerToken).isEqualTo(containerToken)
                assertThat(vendorInventoryId).isEqualTo(VENDOR_INVENTORY_ID)
                assertThat(vendorSku).isEqualTo(VENDOR_SKU)
                assertThat(vendorProductName).isNull()
                assertThat(productOptionToken).isNull()
                assertThat(expectedQuantity).isEqualTo(0)
                assertThat(receivedQuantity).isEqualTo(0)
                assertThat(stowedQuantity).isEqualTo(0)
                assertThat(lotNumber).isEqualTo(LOT_NUMBER)
                assertThat(lotExpirationDate).isEqualTo(LOT_EXPIRATION_DATE)
            }
        }
    }

    @Test
    fun `duplicate snapshot line keeps the first and skips the extra`() {
        val inboundShipmentToken = seedInboundShipment()
        val containerToken = seedInboundShipmentContainer(inboundShipmentToken)

        createOrUpdate(
            inboundShipmentToken = inboundShipmentToken,
            vendorContainers = listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    items = listOf(
                        FulfillmentInboundShipmentVendorResponseFactory.vendorItem(),
                        FulfillmentInboundShipmentVendorResponseFactory.vendorItem(
                            expectedQuantity = DUPLICATE_ITEM_EXPECTED_QUANTITY,
                            receivedQuantity = DUPLICATE_ITEM_EXPECTED_QUANTITY,
                            stowedQuantity = DUPLICATE_ITEM_EXPECTED_QUANTITY,
                        ),
                    ),
                ),
            ),
            containerTokensByExternalId = mapOf(EXTERNAL_CONTAINER_ID to containerToken),
        )

        assertStoredItems(containerToken) {
            with(single()) {
                assertThat(expectedQuantity).isEqualTo(EXPECTED_QUANTITY)
                assertThat(receivedQuantity).isEqualTo(RECEIVED_QUANTITY)
                assertThat(stowedQuantity).isEqualTo(STOWED_QUANTITY)
            }
        }
    }

    @Test
    fun `lot match ignores expiration and keeps stored date`() {
        val inboundShipmentToken = seedInboundShipment()
        val containerToken = seedInboundShipmentContainer(inboundShipmentToken)

        createOrUpdate(
            inboundShipmentToken = inboundShipmentToken,
            vendorContainers = listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    items = listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorItem(expectedQuantity = 1)),
                ),
            ),
            containerTokensByExternalId = mapOf(EXTERNAL_CONTAINER_ID to containerToken),
        )
        createOrUpdate(
            inboundShipmentToken = inboundShipmentToken,
            vendorContainers = listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    items = listOf(
                        FulfillmentInboundShipmentVendorResponseFactory.vendorItem(expectedQuantity = 2, lotExpirationDate = null),
                    ),
                ),
            ),
            containerTokensByExternalId = mapOf(EXTERNAL_CONTAINER_ID to containerToken),
        )

        assertStoredItems(containerToken) {
            with(single()) {
                assertThat(expectedQuantity).isEqualTo(2)
                assertThat(lotExpirationDate).isEqualTo(LOT_EXPIRATION_DATE)
            }
        }
    }

    @Test
    fun `fills in vendor sku and product name`() {
        val inboundShipmentToken = seedInboundShipment()
        val containerToken = seedInboundShipmentContainer(inboundShipmentToken)

        createOrUpdate(
            inboundShipmentToken = inboundShipmentToken,
            vendorContainers = listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    items = listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorItem(vendorSku = null, vendorProductName = null)),
                ),
            ),
            containerTokensByExternalId = mapOf(EXTERNAL_CONTAINER_ID to containerToken),
        )
        createOrUpdate(
            inboundShipmentToken = inboundShipmentToken,
            vendorContainers = listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    items = listOf(
                        FulfillmentInboundShipmentVendorResponseFactory.vendorItem(
                            vendorSku = UPDATED_VENDOR_SKU,
                            vendorProductName = VENDOR_PRODUCT_NAME,
                        ),
                    ),
                ),
            ),
            containerTokensByExternalId = mapOf(EXTERNAL_CONTAINER_ID to containerToken),
        )

        assertStoredItems(containerToken) {
            with(single()) {
                assertThat(vendorSku).isEqualTo(UPDATED_VENDOR_SKU)
                assertThat(vendorProductName).isEqualTo(VENDOR_PRODUCT_NAME)
            }
        }
    }

    @Test
    fun `null vendor sku and product name do not wipe stored values`() {
        val inboundShipmentToken = seedInboundShipment()
        val containerToken = seedInboundShipmentContainer(inboundShipmentToken)

        createOrUpdate(
            inboundShipmentToken = inboundShipmentToken,
            vendorContainers = listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    items = listOf(
                        FulfillmentInboundShipmentVendorResponseFactory.vendorItem(
                            vendorSku = UPDATED_VENDOR_SKU,
                            vendorProductName = VENDOR_PRODUCT_NAME,
                        ),
                    ),
                ),
            ),
            containerTokensByExternalId = mapOf(EXTERNAL_CONTAINER_ID to containerToken),
        )
        createOrUpdate(
            inboundShipmentToken = inboundShipmentToken,
            vendorContainers = listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    items = listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorItem(vendorSku = null, vendorProductName = null)),
                ),
            ),
            containerTokensByExternalId = mapOf(EXTERNAL_CONTAINER_ID to containerToken),
        )

        assertStoredItems(containerToken) {
            with(single()) {
                assertThat(vendorSku).isEqualTo(UPDATED_VENDOR_SKU)
                assertThat(vendorProductName).isEqualTo(VENDOR_PRODUCT_NAME)
            }
        }
    }

    @Test
    fun `non-lot second GET updates the existing row`() {
        val inboundShipmentToken = seedInboundShipment()
        val containerToken = seedInboundShipmentContainer(inboundShipmentToken)

        createOrUpdate(
            inboundShipmentToken = inboundShipmentToken,
            vendorContainers = listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    items = listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorItem(lotNumber = null, lotExpirationDate = null)),
                ),
            ),
            containerTokensByExternalId = mapOf(EXTERNAL_CONTAINER_ID to containerToken),
        )
        createOrUpdate(
            inboundShipmentToken = inboundShipmentToken,
            vendorContainers = listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    items = listOf(
                        FulfillmentInboundShipmentVendorResponseFactory.vendorItem(
                            expectedQuantity = UPDATED_EXPECTED_QUANTITY,
                            receivedQuantity = UPDATED_RECEIVED_QUANTITY,
                            stowedQuantity = UPDATED_STOWED_QUANTITY,
                            lotNumber = null,
                            lotExpirationDate = null,
                        ),
                    ),
                ),
            ),
            containerTokensByExternalId = mapOf(EXTERNAL_CONTAINER_ID to containerToken),
        )

        assertStoredItems(containerToken) {
            with(single()) {
                assertThat(lotNumber).isNull()
                assertThat(expectedQuantity).isEqualTo(UPDATED_EXPECTED_QUANTITY)
                assertThat(receivedQuantity).isEqualTo(UPDATED_RECEIVED_QUANTITY)
                assertThat(stowedQuantity).isEqualTo(UPDATED_STOWED_QUANTITY)
            }
        }
    }

    @Test
    fun `duplicate live rows for one non-lot line keep the oldest and soft-delete the rest`() {
        val inboundShipmentToken = seedInboundShipment()
        val containerToken = seedInboundShipmentContainer(inboundShipmentToken)
        val oldestItemToken = fulfillmentInboundShipmentItemDbSeeder.seed(
            inboundShipmentContainerToken = containerToken,
            vendorInventoryId = VENDOR_INVENTORY_ID,
        )
        clock.advance(Duration.ofMinutes(1))
        val duplicateItemToken = fulfillmentInboundShipmentItemDbSeeder.seed(
            inboundShipmentContainerToken = containerToken,
            vendorInventoryId = VENDOR_INVENTORY_ID,
        )
        clock.setNow(SYNCED_AT)

        createOrUpdate(
            inboundShipmentToken = inboundShipmentToken,
            vendorContainers = listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    items = listOf(
                        FulfillmentInboundShipmentVendorResponseFactory.vendorItem(
                            expectedQuantity = UPDATED_EXPECTED_QUANTITY,
                            lotNumber = null,
                            lotExpirationDate = null,
                        ),
                    ),
                ),
            ),
            containerTokensByExternalId = mapOf(EXTERNAL_CONTAINER_ID to containerToken),
        )

        fulfillmentInboundShipmentTestHelper.assertStoredItems(inboundShipmentToken) {
            with(single { it.token == oldestItemToken }) {
                assertThat(expectedQuantity).isEqualTo(UPDATED_EXPECTED_QUANTITY)
                assertThat(deletedAt).isNull()
            }
            assertThat(single { it.token == duplicateItemToken }.deletedAt).isEqualTo(SYNCED_AT)
        }
    }

    @Test
    fun `soft-deleted rows do not count toward the items per container limit`() {
        val inboundShipmentToken = seedInboundShipment()
        val containerToken = seedInboundShipmentContainer(inboundShipmentToken)
        transactor.callPrimary { session ->
            val dbInboundShipmentContainer = getStoredInboundShipmentContainer(session, containerToken)
            repeat(MAX_ITEMS_PER_CONTAINER) {
                val dbDeletedItem = dbFulfillmentInboundShipmentItemFactory.create(
                    session = session,
                    container = dbInboundShipmentContainer,
                    vendorInventoryId = null,
                    expectedQuantity = SEEDED_EXPECTED_QUANTITY,
                )
                dbDeletedItem.markDeleted(DELETED_AT)
                session.update(dbDeletedItem)
            }
        }

        createOrUpdate(
            inboundShipmentToken = inboundShipmentToken,
            vendorContainers = listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    items = listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorItem()),
                ),
            ),
            containerTokensByExternalId = mapOf(EXTERNAL_CONTAINER_ID to containerToken),
        )

        assertStoredItems(containerToken) {
            assertThat(single().vendorInventoryId).isEqualTo(VENDOR_INVENTORY_ID)
        }
    }

    @Test
    fun `missing container map key skips that box's items`() {
        val inboundShipmentToken = seedInboundShipment()
        val writtenContainerToken = seedInboundShipmentContainer(inboundShipmentToken)
        val skippedContainerToken = seedInboundShipmentContainer(
            inboundShipmentToken = inboundShipmentToken,
            externalContainerId = OTHER_EXTERNAL_CONTAINER_ID,
            containerNumber = OTHER_CONTAINER_NUMBER,
        )

        createOrUpdate(
            inboundShipmentToken = inboundShipmentToken,
            vendorContainers = listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    items = listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorItem()),
                ),
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    externalContainerId = OTHER_EXTERNAL_CONTAINER_ID,
                    containerNumber = OTHER_CONTAINER_NUMBER,
                    items = listOf(
                        FulfillmentInboundShipmentVendorResponseFactory.vendorItem(vendorInventoryId = OTHER_VENDOR_INVENTORY_ID),
                    ),
                ),
            ),
            containerTokensByExternalId = mapOf(EXTERNAL_CONTAINER_ID to writtenContainerToken),
        )

        assertStoredItems(writtenContainerToken) {
            assertThat(this).hasSize(1)
            assertThat(single().vendorInventoryId).isEqualTo(VENDOR_INVENTORY_ID)
        }
        assertStoredItems(skippedContainerToken) {
            assertThat(this).isEmpty()
        }
    }

    @Test
    fun `mixed lot and non-lot lines on one box persist as separate rows and refresh on a second GET`() {
        val inboundShipmentToken = seedInboundShipment()
        val containerToken = seedInboundShipmentContainer(inboundShipmentToken)

        createOrUpdate(
            inboundShipmentToken = inboundShipmentToken,
            vendorContainers = listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    items = listOf(
                        FulfillmentInboundShipmentVendorResponseFactory.vendorItem(),
                        FulfillmentInboundShipmentVendorResponseFactory.vendorItem(
                            vendorInventoryId = OTHER_VENDOR_INVENTORY_ID,
                            lotNumber = null,
                            lotExpirationDate = null,
                        ),
                    ),
                ),
            ),
            containerTokensByExternalId = mapOf(EXTERNAL_CONTAINER_ID to containerToken),
        )
        createOrUpdate(
            inboundShipmentToken = inboundShipmentToken,
            vendorContainers = listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    items = listOf(
                        FulfillmentInboundShipmentVendorResponseFactory.vendorItem(expectedQuantity = UPDATED_EXPECTED_QUANTITY),
                        FulfillmentInboundShipmentVendorResponseFactory.vendorItem(
                            vendorInventoryId = OTHER_VENDOR_INVENTORY_ID,
                            expectedQuantity = UPDATED_RECEIVED_QUANTITY,
                            lotNumber = null,
                            lotExpirationDate = null,
                        ),
                    ),
                ),
            ),
            containerTokensByExternalId = mapOf(EXTERNAL_CONTAINER_ID to containerToken),
        )

        assertStoredItems(containerToken) {
            assertThat(this).hasSize(2)
            with(single { it.lotNumber == LOT_NUMBER }) {
                assertThat(vendorInventoryId).isEqualTo(VENDOR_INVENTORY_ID)
                assertThat(expectedQuantity).isEqualTo(UPDATED_EXPECTED_QUANTITY)
            }
            with(single { it.lotNumber == null }) {
                assertThat(vendorInventoryId).isEqualTo(OTHER_VENDOR_INVENTORY_ID)
                assertThat(expectedQuantity).isEqualTo(UPDATED_RECEIVED_QUANTITY)
            }
        }
    }

    @Test
    fun `create sets the matched product option and product tokens`() {
        val inboundShipmentToken = seedInboundShipment()
        val containerToken = seedInboundShipmentContainer(inboundShipmentToken)
        val matchedProductOption = generateMatchedProductOption()

        createOrUpdate(
            inboundShipmentToken = inboundShipmentToken,
            vendorContainers = listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    items = listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorItem()),
                ),
            ),
            containerTokensByExternalId = mapOf(EXTERNAL_CONTAINER_ID to containerToken),
            matchedProductOptionByVendorInventoryId = mapOf(VENDOR_INVENTORY_ID to matchedProductOption),
        )

        assertStoredItems(containerToken) {
            with(single()) {
                assertThat(productOptionToken).isEqualTo(matchedProductOption.productOptionToken)
                assertThat(productToken).isEqualTo(matchedProductOption.productToken)
            }
        }
    }

    @Test
    fun `update fills missing product option and product tokens`() {
        val inboundShipmentToken = seedInboundShipment()
        val containerToken = seedInboundShipmentContainer(inboundShipmentToken)
        val matchedProductOption = generateMatchedProductOption()

        createOrUpdate(
            inboundShipmentToken = inboundShipmentToken,
            vendorContainers = listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    items = listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorItem()),
                ),
            ),
            containerTokensByExternalId = mapOf(EXTERNAL_CONTAINER_ID to containerToken),
        )
        createOrUpdate(
            inboundShipmentToken = inboundShipmentToken,
            vendorContainers = listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    items = listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorItem()),
                ),
            ),
            containerTokensByExternalId = mapOf(EXTERNAL_CONTAINER_ID to containerToken),
            matchedProductOptionByVendorInventoryId = mapOf(VENDOR_INVENTORY_ID to matchedProductOption),
        )

        assertStoredItems(containerToken) {
            with(single()) {
                assertThat(productOptionToken).isEqualTo(matchedProductOption.productOptionToken)
                assertThat(productToken).isEqualTo(matchedProductOption.productToken)
            }
        }
    }

    @Test
    fun `update fills a missing product token when the stored option is the matched option`() {
        val inboundShipmentToken = seedInboundShipment()
        val containerToken = seedInboundShipmentContainer(inboundShipmentToken)
        val matchedProductOption = generateMatchedProductOption()
        fulfillmentInboundShipmentItemDbSeeder.seed(
            inboundShipmentContainerToken = containerToken,
            vendorInventoryId = VENDOR_INVENTORY_ID,
            productOptionToken = matchedProductOption.productOptionToken,
            lotNumber = LOT_NUMBER,
            lotExpirationDate = LOT_EXPIRATION_DATE,
        )

        createOrUpdate(
            inboundShipmentToken = inboundShipmentToken,
            vendorContainers = listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    items = listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorItem()),
                ),
            ),
            containerTokensByExternalId = mapOf(EXTERNAL_CONTAINER_ID to containerToken),
            matchedProductOptionByVendorInventoryId = mapOf(VENDOR_INVENTORY_ID to matchedProductOption),
        )

        assertStoredItems(containerToken) {
            assertThat(single().productToken).isEqualTo(matchedProductOption.productToken)
        }
    }

    @Test
    fun `update keeps a stored product option that differs from the match and does not take its product token`() {
        val inboundShipmentToken = seedInboundShipment()
        val containerToken = seedInboundShipmentContainer(inboundShipmentToken)
        val storedProductOptionToken = Token.generate<PRODUCT_OPTION>()
        fulfillmentInboundShipmentItemDbSeeder.seed(
            inboundShipmentContainerToken = containerToken,
            vendorInventoryId = VENDOR_INVENTORY_ID,
            productOptionToken = storedProductOptionToken,
            lotNumber = LOT_NUMBER,
            lotExpirationDate = LOT_EXPIRATION_DATE,
        )

        createOrUpdate(
            inboundShipmentToken = inboundShipmentToken,
            vendorContainers = listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    items = listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorItem()),
                ),
            ),
            containerTokensByExternalId = mapOf(EXTERNAL_CONTAINER_ID to containerToken),
            matchedProductOptionByVendorInventoryId = mapOf(VENDOR_INVENTORY_ID to generateMatchedProductOption()),
        )

        assertStoredItems(containerToken) {
            with(single()) {
                assertThat(productOptionToken).isEqualTo(storedProductOptionToken)
                assertThat(productToken).isNull()
            }
        }
    }

    @Test
    fun `a vendor container with no items leaves its stored items live`() {
        val inboundShipmentToken = seedInboundShipment()
        val containerToken = seedInboundShipmentContainer(inboundShipmentToken)
        val storedItemToken = fulfillmentInboundShipmentItemDbSeeder.seed(
            inboundShipmentContainerToken = containerToken,
            vendorInventoryId = VENDOR_INVENTORY_ID,
        )

        createOrUpdate(
            inboundShipmentToken = inboundShipmentToken,
            vendorContainers = listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(items = listOf())),
            containerTokensByExternalId = mapOf(EXTERNAL_CONTAINER_ID to containerToken),
        )

        assertStoredItems(containerToken) {
            assertThat(map { it.token }).containsExactly(storedItemToken)
        }
    }

    @Test
    fun `an item the vendor stops sending is soft-deleted`() {
        clock.setNow(SYNCED_AT)
        val inboundShipmentToken = seedInboundShipment()
        val containerToken = seedInboundShipmentContainer(inboundShipmentToken)
        val containerTokensByExternalId = mapOf(EXTERNAL_CONTAINER_ID to containerToken)
        createOrUpdate(
            inboundShipmentToken = inboundShipmentToken,
            vendorContainers = listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    items = listOf(
                        FulfillmentInboundShipmentVendorResponseFactory.vendorItem(),
                        FulfillmentInboundShipmentVendorResponseFactory.vendorItem(vendorInventoryId = OTHER_VENDOR_INVENTORY_ID),
                    ),
                ),
            ),
            containerTokensByExternalId = containerTokensByExternalId,
        )

        createOrUpdate(
            inboundShipmentToken = inboundShipmentToken,
            vendorContainers = listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    items = listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorItem()),
                ),
            ),
            containerTokensByExternalId = containerTokensByExternalId,
        )

        fulfillmentInboundShipmentTestHelper.assertStoredItems(inboundShipmentToken) {
            assertThat(map { it.vendorInventoryId to it.deletedAt }).containsExactlyInAnyOrder(
                VENDOR_INVENTORY_ID to null,
                OTHER_VENDOR_INVENTORY_ID to SYNCED_AT,
            )
        }
    }

    @Test
    fun `a soft-deleted item the vendor sends again is restored instead of inserted`() {
        val inboundShipmentToken = seedInboundShipment()
        val containerToken = seedInboundShipmentContainer(inboundShipmentToken)
        val deletedItemToken = fulfillmentInboundShipmentItemDbSeeder.seed(
            inboundShipmentContainerToken = containerToken,
            vendorInventoryId = VENDOR_INVENTORY_ID,
            lotNumber = LOT_NUMBER,
            lotExpirationDate = LOT_EXPIRATION_DATE,
            deletedAt = DELETED_AT,
        )

        createOrUpdate(
            inboundShipmentToken = inboundShipmentToken,
            vendorContainers = listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    items = listOf(
                        FulfillmentInboundShipmentVendorResponseFactory.vendorItem(expectedQuantity = UPDATED_EXPECTED_QUANTITY),
                    ),
                ),
            ),
            containerTokensByExternalId = mapOf(EXTERNAL_CONTAINER_ID to containerToken),
        )

        fulfillmentInboundShipmentTestHelper.assertStoredItems(inboundShipmentToken) {
            assertThat(map { Triple(it.token, it.expectedQuantity, it.deletedAt) })
                .containsExactly(Triple(deletedItemToken, UPDATED_EXPECTED_QUANTITY, null))
        }
    }

    @Test
    fun `a lot change soft-deletes the old lot row and adds a row for the new lot`() {
        clock.setNow(SYNCED_AT)
        val inboundShipmentToken = seedInboundShipment()
        val containerToken = seedInboundShipmentContainer(inboundShipmentToken)
        val containerTokensByExternalId = mapOf(EXTERNAL_CONTAINER_ID to containerToken)
        createOrUpdate(
            inboundShipmentToken = inboundShipmentToken,
            vendorContainers = listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    items = listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorItem()),
                ),
            ),
            containerTokensByExternalId = containerTokensByExternalId,
        )

        createOrUpdate(
            inboundShipmentToken = inboundShipmentToken,
            vendorContainers = listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    items = listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorItem(lotNumber = OTHER_LOT_NUMBER)),
                ),
            ),
            containerTokensByExternalId = containerTokensByExternalId,
        )

        fulfillmentInboundShipmentTestHelper.assertStoredItems(inboundShipmentToken) {
            assertThat(map { it.lotNumber to it.deletedAt }).containsExactlyInAnyOrder(
                LOT_NUMBER to SYNCED_AT,
                OTHER_LOT_NUMBER to null,
            )
        }
    }

    @Test
    fun `a soft-deleted non-lot item the vendor sends again is restored instead of inserted`() {
        val inboundShipmentToken = seedInboundShipment()
        val containerToken = seedInboundShipmentContainer(inboundShipmentToken)
        val deletedItemToken = fulfillmentInboundShipmentItemDbSeeder.seed(
            inboundShipmentContainerToken = containerToken,
            vendorInventoryId = VENDOR_INVENTORY_ID,
            deletedAt = DELETED_AT,
        )

        createOrUpdate(
            inboundShipmentToken = inboundShipmentToken,
            vendorContainers = listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    items = listOf(
                        FulfillmentInboundShipmentVendorResponseFactory.vendorItem(
                            expectedQuantity = UPDATED_EXPECTED_QUANTITY,
                            lotNumber = null,
                            lotExpirationDate = null,
                        ),
                    ),
                ),
            ),
            containerTokensByExternalId = mapOf(EXTERNAL_CONTAINER_ID to containerToken),
        )

        fulfillmentInboundShipmentTestHelper.assertStoredItems(inboundShipmentToken) {
            assertThat(map { Triple(it.token, it.expectedQuantity, it.deletedAt) })
                .containsExactly(Triple(deletedItemToken, UPDATED_EXPECTED_QUANTITY, null))
        }
    }

    @Test
    fun `a live item without a vendor inventory id is soft-deleted and the vendor line is inserted`() {
        clock.setNow(SYNCED_AT)
        val inboundShipmentToken = seedInboundShipment()
        val containerToken = seedInboundShipmentContainer(inboundShipmentToken)
        val itemWithoutInventoryIdToken = fulfillmentInboundShipmentItemDbSeeder.seed(
            inboundShipmentContainerToken = containerToken,
            vendorInventoryId = null,
        )

        createOrUpdate(
            inboundShipmentToken = inboundShipmentToken,
            vendorContainers = listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    items = listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorItem(lotNumber = null, lotExpirationDate = null)),
                ),
            ),
            containerTokensByExternalId = mapOf(EXTERNAL_CONTAINER_ID to containerToken),
        )

        fulfillmentInboundShipmentTestHelper.assertStoredItems(inboundShipmentToken) {
            assertThat(single { it.token == itemWithoutInventoryIdToken }.deletedAt).isEqualTo(SYNCED_AT)
            with(single { it.token != itemWithoutInventoryIdToken }) {
                assertThat(vendorInventoryId).isEqualTo(VENDOR_INVENTORY_ID)
                assertThat(deletedAt).isNull()
            }
        }
    }

    @Test
    fun `soft-deleting an item on one box leaves the same item on another box live`() {
        clock.setNow(SYNCED_AT)
        val inboundShipmentToken = seedInboundShipment()
        val containerToken = seedInboundShipmentContainer(inboundShipmentToken)
        val otherContainerToken = seedInboundShipmentContainer(
            inboundShipmentToken = inboundShipmentToken,
            externalContainerId = OTHER_EXTERNAL_CONTAINER_ID,
            containerNumber = OTHER_CONTAINER_NUMBER,
        )
        val droppedItemToken = fulfillmentInboundShipmentItemDbSeeder.seed(
            inboundShipmentContainerToken = containerToken,
            vendorInventoryId = OTHER_VENDOR_INVENTORY_ID,
        )
        val otherContainerItemToken = fulfillmentInboundShipmentItemDbSeeder.seed(
            inboundShipmentContainerToken = otherContainerToken,
            vendorInventoryId = OTHER_VENDOR_INVENTORY_ID,
        )

        createOrUpdate(
            inboundShipmentToken = inboundShipmentToken,
            vendorContainers = listOf(
                FulfillmentInboundShipmentVendorResponseFactory.vendorContainer(
                    items = listOf(FulfillmentInboundShipmentVendorResponseFactory.vendorItem(lotNumber = null, lotExpirationDate = null)),
                ),
            ),
            containerTokensByExternalId = mapOf(
                EXTERNAL_CONTAINER_ID to containerToken,
                OTHER_EXTERNAL_CONTAINER_ID to otherContainerToken,
            ),
        )

        fulfillmentInboundShipmentTestHelper.assertStoredItems(inboundShipmentToken) {
            assertThat(single { it.token == droppedItemToken }.deletedAt).isEqualTo(SYNCED_AT)
            assertThat(single { it.token == otherContainerItemToken }.deletedAt).isNull()
        }
    }

    private fun createOrUpdate(
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        vendorContainers: List<FulfillmentInboundShipmentContainerResponse>,
        containerTokensByExternalId: Map<String, Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>>,
        matchedProductOptionByVendorInventoryId: Map<String, MatchedProductOption> = mapOf(),
    ) {
        transactor.callPrimary { session ->
            fulfillmentInboundShipmentItemWriter.createOrUpdate(
                session = session,
                inboundShipmentToken = inboundShipmentToken,
                vendorContainers = vendorContainers,
                containerTokensByExternalId = containerTokensByExternalId,
                matchedProductOptionByVendorInventoryId = matchedProductOptionByVendorInventoryId,
            )
        }
    }

    private fun assertStoredItems(
        inboundShipmentContainerToken: Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>,
        assertions: List<DbFulfillmentInboundShipmentItem>.() -> Unit,
    ) {
        transactor.callPrimaryReadOnly { session ->
            FulfillmentInboundShipmentItemQueries.findByInboundShipmentContainerToken(
                session = session,
                inboundShipmentContainerToken = inboundShipmentContainerToken,
                maxResults = MAX_ITEMS_PER_CONTAINER,
            ).assertions()
        }
    }

    private fun generateMatchedProductOption(): MatchedProductOption = MatchedProductOption(
        productToken = Token.generate<PRODUCT>(),
        productOptionToken = Token.generate<PRODUCT_OPTION>(),
    )

    private fun seedInboundShipment(): Token<FULFILLMENT_INBOUND_SHIPMENT> =
        fulfillmentInboundShipmentDbSeeder.seed()

    private fun seedInboundShipmentContainer(
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        externalContainerId: String = EXTERNAL_CONTAINER_ID,
        containerNumber: Int = CONTAINER_NUMBER,
    ): Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER> =
        fulfillmentInboundShipmentContainerDbSeeder.seed(
            inboundShipmentToken = inboundShipmentToken,
            containerNumber = containerNumber,
            externalContainerId = externalContainerId,
            vendorStatus = VENDOR_STATUS,
        )

    private fun getStoredInboundShipmentContainer(
        session: ReadSession,
        inboundShipmentContainerToken: Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>,
    ): DbFulfillmentInboundShipmentContainer {
        return FulfillmentInboundShipmentContainerQueries.findByToken(
            session = session,
            token = inboundShipmentContainerToken,
        )
    }
}
