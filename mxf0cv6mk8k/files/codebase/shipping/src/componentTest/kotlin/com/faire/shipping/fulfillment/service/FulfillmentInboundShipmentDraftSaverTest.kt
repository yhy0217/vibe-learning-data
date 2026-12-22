package com.faire.shipping.fulfillment.service

import com.faire.api.isBadRequest
import com.faire.api.isConflict
import com.faire.api.isNotFound
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_CONTAINER
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.TestCrdbDefaultCustomModuleAddOn
import com.faire.proto.shipping.InboundShipmentPackageType.PackageType
import com.faire.proto.shipping.InboundShipmentPackagingStrategy.PackagingStrategy
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentContainerDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentItemDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentTestHelper
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentEntitiesModule
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentDraftFactory.CARRIER
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentDraftFactory.EXPECTED_ARRIVAL_DATE
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentDraftFactory.EXPECTED_QUANTITY
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentDraftFactory.OTHER_PRODUCT_OPTION_TOKEN
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentDraftFactory.PRODUCT_OPTION_TOKEN
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentDraftFactory.PRODUCT_TOKEN
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentDraftFactory.TRACKING_NUMBER
import com.faire.shipping.persistence.crdb.ShippingCatalogsEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingOrdersEntitiesModule
import com.faire.shipping.proto.FulfillmentInboundShipmentContainer.ContainerType
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.Instant

private const val UPDATED_PURCHASE_ORDER_NUMBER = "PO-2"
private const val OTHER_TRACKING_NUMBER = "1Z999AA10999999999"
private const val SEEDED_QUANTITY = 1
private val NOW = DateTime(2026, 11, 2, 9, 0)
private val EARLIER_CONFIRMED_AT = DateTime(2026, 11, 1, 9, 0)
private val DELETED_AT = DateTime(2026, 11, 1, 10, 0)
private val BRAND_TOKEN = Token.generate<BRAND>()
private val CORRECTED_PRODUCT_TOKEN = Token.generate<PRODUCT>()

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentDraftSaverTest {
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
    private lateinit var fulfillmentInboundShipmentDraftSaver: FulfillmentInboundShipmentDraftSaver

    @Inject
    private lateinit var fulfillmentInboundShipmentDbSeeder: FulfillmentInboundShipmentDbSeeder

    @Inject
    private lateinit var fulfillmentInboundShipmentContainerDbSeeder: FulfillmentInboundShipmentContainerDbSeeder

    @Inject
    private lateinit var fulfillmentInboundShipmentItemDbSeeder: FulfillmentInboundShipmentItemDbSeeder

    @Inject
    private lateinit var fulfillmentInboundShipmentTestHelper: FulfillmentInboundShipmentTestHelper

    @Inject
    private lateinit var clock: TestClock

    @Before
    fun setUp() {
        clock.setNow(NOW)
    }

    @Test
    fun `save updates the draft's header and keeps the first dangerous goods confirmation`() {
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seedDraft(
            brandToken = BRAND_TOKEN,
            dangerousGoodsConfirmedAt = EARLIER_CONFIRMED_AT,
        )

        save(
            inboundShipmentToken,
            FulfillmentInboundShipmentDraftFactory.draft(
                packageType = PackageType.PALLET,
                packagingStrategy = PackagingStrategy.ONE_SKU_PER_CONTAINER,
                purchaseOrderNumber = UPDATED_PURCHASE_ORDER_NUMBER,
                dangerousGoodsConfirmed = true,
            ),
        )

        fulfillmentInboundShipmentTestHelper.assertStoredHeader(inboundShipmentToken) {
            assertThat(status).isEqualTo(Status.DRAFT)
            assertThat(packageType).isEqualTo(PackageType.PALLET)
            assertThat(packagingStrategy).isEqualTo(PackagingStrategy.ONE_SKU_PER_CONTAINER)
            assertThat(purchaseOrderNumber).isEqualTo(UPDATED_PURCHASE_ORDER_NUMBER)
            assertThat(expectedArrivalDate).isEqualTo(EXPECTED_ARRIVAL_DATE)
            assertThat(dangerousGoodsConfirmedAt).isEqualTo(EARLIER_CONFIRMED_AT)
        }
        fulfillmentInboundShipmentTestHelper.assertStoredStatusChanges(inboundShipmentToken) { assertThat(this).isEmpty() }
    }

    @Test
    fun `save clears the dangerous goods confirmation when the brand unconfirms it`() {
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seedDraft(
            brandToken = BRAND_TOKEN,
            dangerousGoodsConfirmedAt = EARLIER_CONFIRMED_AT,
        )

        save(inboundShipmentToken, FulfillmentInboundShipmentDraftFactory.draft(dangerousGoodsConfirmed = false))

        fulfillmentInboundShipmentTestHelper.assertStoredHeader(inboundShipmentToken) { assertThat(dangerousGoodsConfirmedAt).isNull() }
    }

    @Test
    fun `kept containers are updated and renumbered, new ones are added and dropped ones are soft-deleted`() {
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seedDraft(brandToken = BRAND_TOKEN)
        val droppedContainerToken = fulfillmentInboundShipmentContainerDbSeeder.seed(
            inboundShipmentToken = inboundShipmentToken,
            containerNumber = 1,
        )
        val keptContainerToken = fulfillmentInboundShipmentContainerDbSeeder.seed(
            inboundShipmentToken = inboundShipmentToken,
            containerNumber = 2,
            trackingCode = TRACKING_NUMBER,
        )

        save(
            inboundShipmentToken,
            FulfillmentInboundShipmentDraftFactory.draft(
                packageType = PackageType.PALLET,
                containers = listOf(
                    FulfillmentInboundShipmentDraftFactory.container(
                        inboundShipmentContainerToken = keptContainerToken,
                        trackingNumber = OTHER_TRACKING_NUMBER,
                    ),
                    FulfillmentInboundShipmentDraftFactory.container(),
                ),
            ),
        )

        fulfillmentInboundShipmentTestHelper.assertStoredContainers(inboundShipmentToken) {
            assertThat(this).hasSize(3)
            with(single { it.token == keptContainerToken }) {
                assertThat(containerNumber).isEqualTo(1)
                assertThat(containerType).isEqualTo(ContainerType.PALLET)
                assertThat(carrier).isEqualTo(CARRIER)
                assertThat(trackingCode).isEqualTo(OTHER_TRACKING_NUMBER)
                assertThat(deletedAt).isNull()
            }
            with(single { it.token !in setOf(keptContainerToken, droppedContainerToken) }) {
                assertThat(containerNumber).isEqualTo(2)
                assertThat(containerType).isEqualTo(ContainerType.PALLET)
                assertThat(carrier).isEqualTo(CARRIER)
                assertThat(trackingCode).isEqualTo(TRACKING_NUMBER)
                assertThat(deletedAt).isNull()
            }
            assertThat(single { it.token == droppedContainerToken }.deletedAt).isEqualTo(NOW)
        }
    }

    @Test
    fun `a kept item is updated in place and a re-added item is restored`() {
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seedDraft(brandToken = BRAND_TOKEN)
        val containerToken = fulfillmentInboundShipmentContainerDbSeeder.seed(inboundShipmentToken = inboundShipmentToken)
        val liveItemToken = seedItem(containerToken, PRODUCT_OPTION_TOKEN)
        val deletedItemToken = seedItem(containerToken, OTHER_PRODUCT_OPTION_TOKEN, deletedAt = DELETED_AT)

        save(
            inboundShipmentToken,
            FulfillmentInboundShipmentDraftFactory.draft(
                containers = listOf(draftContainer(containerToken, PRODUCT_OPTION_TOKEN, OTHER_PRODUCT_OPTION_TOKEN)),
            ),
        )

        fulfillmentInboundShipmentTestHelper.assertStoredItems(inboundShipmentToken) {
            assertThat(map { it.token }).containsExactlyInAnyOrder(liveItemToken, deletedItemToken)
            assertThat(map { it.expectedQuantity }).containsOnly(EXPECTED_QUANTITY)
            assertThat(map { it.deletedAt }).containsOnly(null)
        }
    }

    @Test
    fun `save corrects the product token of a kept item`() {
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seedDraft(brandToken = BRAND_TOKEN)
        val containerToken = fulfillmentInboundShipmentContainerDbSeeder.seed(inboundShipmentToken = inboundShipmentToken)
        val itemToken = seedItem(containerToken, PRODUCT_OPTION_TOKEN)
        val correctedItem = FulfillmentInboundShipmentDraftFactory.item().copy(productToken = CORRECTED_PRODUCT_TOKEN)

        save(
            inboundShipmentToken,
            FulfillmentInboundShipmentDraftFactory.draft(
                containers = listOf(
                    FulfillmentInboundShipmentDraftFactory.container(
                        inboundShipmentContainerToken = containerToken,
                        items = listOf(correctedItem),
                    ),
                ),
            ),
        )

        fulfillmentInboundShipmentTestHelper.assertStoredItems(inboundShipmentToken) {
            with(single()) {
                assertThat(token).isEqualTo(itemToken)
                assertThat(productToken).isEqualTo(CORRECTED_PRODUCT_TOKEN)
            }
        }
    }

    @Test
    fun `items left out are soft-deleted, including moved items and items of dropped containers`() {
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seedDraft(brandToken = BRAND_TOKEN)
        val keptContainerToken = fulfillmentInboundShipmentContainerDbSeeder.seed(
            inboundShipmentToken = inboundShipmentToken,
        )
        val droppedContainerToken = fulfillmentInboundShipmentContainerDbSeeder.seed(
            inboundShipmentToken = inboundShipmentToken,
            containerNumber = 2,
        )
        val movedItemToken = seedItem(keptContainerToken, PRODUCT_OPTION_TOKEN)
        val keptItemToken = seedItem(keptContainerToken, OTHER_PRODUCT_OPTION_TOKEN)
        val droppedContainerItemToken = seedItem(droppedContainerToken, PRODUCT_OPTION_TOKEN)

        save(
            inboundShipmentToken,
            FulfillmentInboundShipmentDraftFactory.draft(
                containers = listOf(
                    draftContainer(keptContainerToken, OTHER_PRODUCT_OPTION_TOKEN),
                    draftContainer(inboundShipmentContainerToken = null, PRODUCT_OPTION_TOKEN),
                ),
            ),
        )

        val newContainerToken = fulfillmentInboundShipmentTestHelper.findLiveContainerTokensByNumber(inboundShipmentToken).getValue(2)
        fulfillmentInboundShipmentTestHelper.assertStoredItems(inboundShipmentToken) {
            assertThat(this).hasSize(4)
            assertThat(single { it.token == movedItemToken }.deletedAt).isEqualTo(NOW)
            assertThat(single { it.token == droppedContainerItemToken }.deletedAt).isEqualTo(NOW)
            with(single { it.token == keptItemToken }) {
                assertThat(expectedQuantity).isEqualTo(EXPECTED_QUANTITY)
                assertThat(deletedAt).isNull()
            }
            with(single { it.inboundShipmentContainerToken == newContainerToken }) {
                assertThat(productOptionToken).isEqualTo(PRODUCT_OPTION_TOKEN)
                assertThat(expectedQuantity).isEqualTo(EXPECTED_QUANTITY)
                assertThat(deletedAt).isNull()
            }
        }
    }

    @Test
    fun `saving a failed submission reopens it as a draft and records the change`() {
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seedDraft(
            brandToken = BRAND_TOKEN,
            status = Status.FAILED,
        )

        save(inboundShipmentToken, FulfillmentInboundShipmentDraftFactory.draft(dangerousGoodsConfirmed = true))

        fulfillmentInboundShipmentTestHelper.assertStoredHeader(inboundShipmentToken) {
            assertThat(status).isEqualTo(Status.DRAFT)
            assertThat(dangerousGoodsConfirmedAt).isEqualTo(NOW)
        }
        fulfillmentInboundShipmentTestHelper.assertStoredStatusChanges(inboundShipmentToken) {
            with(single()) {
                assertThat(fromStatus).isEqualTo(Status.FAILED)
                assertThat(toStatus).isEqualTo(Status.DRAFT)
                assertThat(recordedAt).isEqualTo(Instant.ofEpochMilli(NOW.millis))
            }
        }
    }

    @Test
    fun `save does not find another brand's or a deleted draft`() {
        val otherBrandDraftToken = fulfillmentInboundShipmentDbSeeder.seedDraft(brandToken = Token.generate())
        val deletedDraftToken = fulfillmentInboundShipmentDbSeeder.seedDraft(
            brandToken = BRAND_TOKEN,
            deletedAt = DELETED_AT,
        )

        assertThatThrownBy { save(otherBrandDraftToken, FulfillmentInboundShipmentDraftFactory.draft()) }
            .isNotFound("Inbound shipment not found")
        assertThatThrownBy { save(deletedDraftToken, FulfillmentInboundShipmentDraftFactory.draft()) }
            .isNotFound("Inbound shipment not found")
    }

    @Test
    fun `save refuses a shipment that was already submitted`() {
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seedDraft(
            brandToken = BRAND_TOKEN,
            status = Status.SUBMITTED,
        )

        assertThatThrownBy { save(inboundShipmentToken, FulfillmentInboundShipmentDraftFactory.draft()) }
            .isConflict("Inbound shipment is SUBMITTED and can't be edited")
        fulfillmentInboundShipmentTestHelper.assertStoredContainers(inboundShipmentToken) { assertThat(this).isEmpty() }
    }

    @Test
    fun `save rejects an invalid draft and writes nothing`() {
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seedDraft(brandToken = BRAND_TOKEN)

        val draft = FulfillmentInboundShipmentDraftFactory.draft(
            containers = listOf(
                FulfillmentInboundShipmentDraftFactory.container(
                    items = List(2) { FulfillmentInboundShipmentDraftFactory.item() },
                ),
            ),
        )

        assertThatThrownBy { save(inboundShipmentToken, draft) }
            .isBadRequest("Container 1 lists product option ${PRODUCT_OPTION_TOKEN.id} more than once")
        fulfillmentInboundShipmentTestHelper.assertStoredContainers(inboundShipmentToken) { assertThat(this).isEmpty() }
    }

    @Test
    fun `save rejects a container that was deleted or belongs to another shipment, and writes nothing`() {
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seedDraft(brandToken = BRAND_TOKEN)
        val deletedContainerToken = fulfillmentInboundShipmentContainerDbSeeder.seed(
            inboundShipmentToken = inboundShipmentToken,
            deletedAt = DELETED_AT,
        )
        val otherDraftContainerToken = fulfillmentInboundShipmentContainerDbSeeder.seed(
            inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seedDraft(brandToken = BRAND_TOKEN),
        )

        listOf(deletedContainerToken, otherDraftContainerToken).forEach { containerToken ->
            assertThatThrownBy { save(inboundShipmentToken, draftNaming(containerToken)) }
                .isBadRequest("Container 2 has token ${containerToken.id}, which is not a live container of this shipment")
        }
        fulfillmentInboundShipmentTestHelper.assertStoredContainers(inboundShipmentToken) {
            assertThat(single().token).isEqualTo(deletedContainerToken)
        }
    }

    private fun seedItem(
        containerToken: Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>,
        productOptionToken: Token<PRODUCT_OPTION>,
        deletedAt: DateTime? = null,
    ): Token<FULFILLMENT_INBOUND_SHIPMENT_ITEM> = fulfillmentInboundShipmentItemDbSeeder.seed(
        inboundShipmentContainerToken = containerToken,
        expectedQuantity = SEEDED_QUANTITY,
        productOptionToken = productOptionToken,
        productToken = PRODUCT_TOKEN,
        deletedAt = deletedAt,
    )

    private fun draftContainer(
        inboundShipmentContainerToken: Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>?,
        vararg productOptionTokens: Token<PRODUCT_OPTION>,
    ): FulfillmentInboundShipmentDraft.Container = FulfillmentInboundShipmentDraftFactory.container(
        inboundShipmentContainerToken = inboundShipmentContainerToken,
        items = productOptionTokens.map { FulfillmentInboundShipmentDraftFactory.item(productOptionToken = it) },
    )

    private fun draftNaming(
        containerToken: Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>,
    ): FulfillmentInboundShipmentDraft = FulfillmentInboundShipmentDraftFactory.draft(
        containers = listOf(
            FulfillmentInboundShipmentDraftFactory.container(),
            FulfillmentInboundShipmentDraftFactory.container(inboundShipmentContainerToken = containerToken),
        ),
    )

    private fun save(
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        draft: FulfillmentInboundShipmentDraft,
    ) {
        fulfillmentInboundShipmentDraftSaver.save(
            brandToken = BRAND_TOKEN,
            inboundShipmentToken = inboundShipmentToken,
            requestedDraft = draft,
        )
    }
}
