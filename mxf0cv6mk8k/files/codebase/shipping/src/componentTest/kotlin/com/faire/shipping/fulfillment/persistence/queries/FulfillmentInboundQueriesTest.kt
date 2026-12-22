package com.faire.shipping.fulfillment.persistence.queries

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_CONTAINER
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_ITEM
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.TestCrdbDefaultCustomModuleAddOn
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.shipping.InboundShipmentCreatedVia.CreatedVia
import com.faire.proto.shipping.InboundShipmentPackageType.PackageType
import com.faire.proto.shipping.InboundShipmentPackagingStrategy.PackagingStrategy
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentContainerDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentItemDbSeeder
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipment
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipmentContainer
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipmentItem
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentEntitiesModule
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentItemQueries
import com.faire.shipping.fulfillment.service.shipbob.InboundShipmentPollFilters
import com.faire.shipping.persistence.crdb.ShippingCatalogsEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingOrdersEntitiesModule
import com.faire.shipping.proto.FulfillmentInboundShipmentContainer.ContainerType
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.LocalDate
import org.junit.Rule
import org.junit.Test

private const val EXTERNAL_SHIPMENT_ID = "wro_123"
private const val EXTERNAL_CONTAINER_ID = "box_100"
private const val MISSING_EXTERNAL_ID = "missing"
private const val AWAITING_EXTERNAL_ID = "wro_awaiting"
private const val ARRIVED_EXTERNAL_ID = "wro_arrived"
private const val RECEIVING_EXTERNAL_ID = "wro_receiving"
private const val SUBMITTED_EXTERNAL_ID = "wro_submitted"
private const val STATUS_UNKNOWN_EXTERNAL_ID = "wro_status_unknown"
private const val DRAFT_EXTERNAL_ID = "wro_draft"
private const val FAILED_EXTERNAL_ID = "wro_failed"
private const val COMPLETED_WITHOUT_DISCREPANCIES_EXTERNAL_ID = "wro_completed_without_discrepancies"
private const val COMPLETED_WITH_DISCREPANCIES_EXTERNAL_ID = "wro_completed_with_discrepancies"
private const val CANCELLED_EXTERNAL_ID = "wro_cancelled"
private const val OTHER_BRAND_EXTERNAL_ID = "wro_other_brand"
private const val OTHER_VENDOR_EXTERNAL_ID = "wro_other_vendor"
private const val DELETED_EXTERNAL_ID = "wro_deleted"
private const val OPEN_POLL_MAX_RESULTS = 20
private const val CAPPED_MAX_RESULTS = 2
private val CAPPED_EXTERNAL_IDS = listOf("wro_capped_1", "wro_capped_2", "wro_capped_3")
private val EXCLUDED_STATUS_EXTERNAL_IDS = mapOf(
    Status.DRAFT to DRAFT_EXTERNAL_ID,
    Status.FAILED to FAILED_EXTERNAL_ID,
    Status.COMPLETED_WITHOUT_DISCREPANCIES to COMPLETED_WITHOUT_DISCREPANCIES_EXTERNAL_ID,
    Status.COMPLETED_WITH_DISCREPANCIES to COMPLETED_WITH_DISCREPANCIES_EXTERNAL_ID,
    Status.CANCELLED to CANCELLED_EXTERNAL_ID,
)
private const val VENDOR_INVENTORY_ID = "21091185"
private const val OTHER_VENDOR_INVENTORY_ID = "21091186"
private const val MAY_LOT_NUMBER = "May26"
private const val JUNE_LOT_NUMBER = "June26"
private const val EXPECTED_QUANTITY = 10
private const val MAX_ITEMS_PER_CONTAINER = 1000
private val MAY_LOT_EXPIRATION = LocalDate(2028, 5, 3)
private val JUNE_LOT_EXPIRATION = LocalDate(2028, 6, 1)
private val OTHER_CONTAINER_MAY_LOT_EXPIRATION = LocalDate(2026, 7, 31)
private val DELETED_AT = DateTime(2026, 10, 21, 9, 0)

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundQueriesTest {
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
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbFulfillmentInboundShipmentFactory: DbFulfillmentInboundShipment.Factory

    @Inject
    private lateinit var fulfillmentInboundShipmentDbSeeder: FulfillmentInboundShipmentDbSeeder

    @Inject
    private lateinit var fulfillmentInboundShipmentContainerDbSeeder: FulfillmentInboundShipmentContainerDbSeeder

    @Inject
    private lateinit var fulfillmentInboundShipmentItemDbSeeder: FulfillmentInboundShipmentItemDbSeeder

    @Inject
    private lateinit var dbFulfillmentInboundShipmentContainerFactory: DbFulfillmentInboundShipmentContainer.Factory

    @Inject
    private lateinit var dbFulfillmentInboundShipmentItemFactory: DbFulfillmentInboundShipmentItem.Factory

    @Test
    fun `singleOrNullByVendorAndVendorId returns the matching vendor row and ignores drafts`() {
        val (shipbobToken, otherVendorToken) = transactor.callPrimary { session ->
            val shipbob = createShipment(session, externalId = EXTERNAL_SHIPMENT_ID)
            val otherVendor = createShipment(
                session = session,
                fulfillmentVendor = FulfillmentVendor.FULFILLMENT_VENDOR_UNKNOWN,
                externalId = EXTERNAL_SHIPMENT_ID,
            )
            createShipment(session, externalId = null)
            shipbob.token to otherVendor.token
        }

        transactor.callPrimaryReadOnly { session ->
            val shipbob = FulfillmentInboundShipmentQueries.singleOrNullByVendorAndVendorId(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                vendorId = EXTERNAL_SHIPMENT_ID,
            )!!
            val otherVendor = FulfillmentInboundShipmentQueries.singleOrNullByVendorAndVendorId(
                session = session,
                fulfillmentVendor = FulfillmentVendor.FULFILLMENT_VENDOR_UNKNOWN,
                vendorId = EXTERNAL_SHIPMENT_ID,
            )!!

            assertThat(shipbob.token).isEqualTo(shipbobToken)
            assertThat(otherVendor.token).isEqualTo(otherVendorToken)
            assertThat(shipbob.token).isNotEqualTo(otherVendor.token)
            assertThat(
                FulfillmentInboundShipmentQueries.singleOrNullByVendorAndVendorId(
                    session = session,
                    fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                    vendorId = MISSING_EXTERNAL_ID,
                ),
            ).isNull()
        }
    }

    @Test
    fun `findByBrandVendorAndStatuses returns identified open rows for that brand and vendor`() {
        val brandToken = Token.generate<BRAND>()
        val otherBrandToken = Token.generate<BRAND>()
        val expectedTokens = setOf(
            fulfillmentInboundShipmentDbSeeder.seed(
                brandToken = brandToken,
                status = Status.AWAITING,
                externalId = AWAITING_EXTERNAL_ID,
            ),
            fulfillmentInboundShipmentDbSeeder.seed(
                brandToken = brandToken,
                status = Status.ARRIVED,
                externalId = ARRIVED_EXTERNAL_ID,
            ),
            fulfillmentInboundShipmentDbSeeder.seed(
                brandToken = brandToken,
                status = Status.RECEIVING,
                externalId = RECEIVING_EXTERNAL_ID,
            ),
            fulfillmentInboundShipmentDbSeeder.seed(
                brandToken = brandToken,
                status = Status.SUBMITTED,
                externalId = SUBMITTED_EXTERNAL_ID,
            ),
            fulfillmentInboundShipmentDbSeeder.seed(
                brandToken = brandToken,
                status = Status.STATUS_UNKNOWN,
                externalId = STATUS_UNKNOWN_EXTERNAL_ID,
            ),
        )
        fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken, status = Status.AWAITING)
        for ((status, externalId) in EXCLUDED_STATUS_EXTERNAL_IDS) {
            fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken, status = status, externalId = externalId)
        }
        fulfillmentInboundShipmentDbSeeder.seed(
            brandToken = otherBrandToken,
            status = Status.AWAITING,
            externalId = OTHER_BRAND_EXTERNAL_ID,
        )
        fulfillmentInboundShipmentDbSeeder.seed(
            brandToken = brandToken,
            fulfillmentVendor = FulfillmentVendor.FULFILLMENT_VENDOR_UNKNOWN,
            status = Status.AWAITING,
            externalId = OTHER_VENDOR_EXTERNAL_ID,
        )

        transactor.callPrimaryReadOnly { session ->
            val found = FulfillmentInboundShipmentQueries.findByBrandVendorAndStatuses(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                statuses = InboundShipmentPollFilters.NON_TERMINAL_FAIRE_STATUSES,
                maxResults = OPEN_POLL_MAX_RESULTS,
            )
            assertThat(found.map { it.token }).containsExactlyInAnyOrderElementsOf(expectedTokens)
            assertThat(found.map { it.vendorId }).doesNotContainNull()
        }
    }

    @Test
    fun `findByBrandVendorAndStatuses returns no more than maxResults rows`() {
        val brandToken = Token.generate<BRAND>()
        for (externalId in CAPPED_EXTERNAL_IDS) {
            fulfillmentInboundShipmentDbSeeder.seed(
                brandToken = brandToken,
                status = Status.AWAITING,
                externalId = externalId,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val found = FulfillmentInboundShipmentQueries.findByBrandVendorAndStatuses(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                statuses = InboundShipmentPollFilters.NON_TERMINAL_FAIRE_STATUSES,
                maxResults = CAPPED_MAX_RESULTS,
            )
            assertThat(found).hasSize(CAPPED_MAX_RESULTS)
            assertThat(found.map { it.vendorId }).isSubsetOf(CAPPED_EXTERNAL_IDS)
        }
    }

    @Test
    fun `container queries find by shipment`() {
        val fixture = transactor.callPrimary { session ->
            val shipment = createShipment(session)
            val otherShipment = createShipment(session)
            val identified = createContainer(
                session = session,
                inboundShipmentToken = shipment.token,
                containerNumber = 1,
                externalContainerId = EXTERNAL_CONTAINER_ID,
            )
            val draft = createContainer(
                session = session,
                inboundShipmentToken = shipment.token,
                containerNumber = 2,
                externalContainerId = null,
            )
            val otherShipmentContainer = createContainer(
                session = session,
                inboundShipmentToken = otherShipment.token,
                containerNumber = 1,
                externalContainerId = EXTERNAL_CONTAINER_ID,
            )
            ShipmentsWithContainersFixture(
                shipmentToken = shipment.token,
                otherShipmentToken = otherShipment.token,
                identifiedContainerToken = identified.token,
                draftContainerToken = draft.token,
                otherShipmentContainerToken = otherShipmentContainer.token,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            assertThat(
                FulfillmentInboundShipmentContainerQueries.findByInboundShipmentToken(
                    session = session,
                    inboundShipmentToken = fixture.shipmentToken,
                ).map { it.token },
            ).containsExactlyInAnyOrder(fixture.identifiedContainerToken, fixture.draftContainerToken)
            assertThat(
                FulfillmentInboundShipmentContainerQueries.findByInboundShipmentToken(
                    session = session,
                    inboundShipmentToken = fixture.otherShipmentToken,
                ).map { it.token },
            ).containsExactly(fixture.otherShipmentContainerToken)
            assertThat(
                FulfillmentInboundShipmentContainerQueries.findByInboundShipmentToken(
                    session = session,
                    inboundShipmentToken = Token.generate<FULFILLMENT_INBOUND_SHIPMENT>(),
                ),
            ).isEmpty()
        }
    }

    @Test
    fun `item queries find by container and shipment`() {
        val fixture = transactor.callPrimary { session ->
            val shipment = createShipment(session)
            val emptyShipment = createShipment(session)
            val firstContainer = createContainer(
                session = session,
                inboundShipmentToken = shipment.token,
                containerNumber = 1,
            )
            val secondContainer = createContainer(
                session = session,
                inboundShipmentToken = shipment.token,
                containerNumber = 2,
            )
            val mayLot = createItem(
                session = session,
                container = firstContainer,
                lotNumber = MAY_LOT_NUMBER,
                lotExpirationDate = MAY_LOT_EXPIRATION,
            )
            val juneLot = createItem(
                session = session,
                container = firstContainer,
                lotNumber = JUNE_LOT_NUMBER,
                lotExpirationDate = JUNE_LOT_EXPIRATION,
            )
            val nonLot = createItem(session = session, container = firstContainer)
            val sameLotOtherContainer = createItem(
                session = session,
                container = secondContainer,
                lotNumber = MAY_LOT_NUMBER,
                lotExpirationDate = OTHER_CONTAINER_MAY_LOT_EXPIRATION,
            )
            ContainersWithLotItemsFixture(
                shipmentToken = shipment.token,
                emptyShipmentToken = emptyShipment.token,
                firstContainerToken = firstContainer.token,
                secondContainerToken = secondContainer.token,
                mayLotToken = mayLot.token,
                juneLotToken = juneLot.token,
                nonLotToken = nonLot.token,
                sameLotOtherContainerToken = sameLotOtherContainer.token,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            assertThat(
                FulfillmentInboundShipmentItemQueries.findByInboundShipmentContainerToken(
                    session = session,
                    inboundShipmentContainerToken = fixture.firstContainerToken,
                    maxResults = MAX_ITEMS_PER_CONTAINER,
                ).map { it.token },
            ).containsExactlyInAnyOrder(fixture.mayLotToken, fixture.juneLotToken, fixture.nonLotToken)
            assertThat(
                FulfillmentInboundShipmentItemQueries.findByInboundShipmentContainerToken(
                    session = session,
                    inboundShipmentContainerToken = fixture.secondContainerToken,
                    maxResults = MAX_ITEMS_PER_CONTAINER,
                ).map { it.token },
            ).containsExactly(fixture.sameLotOtherContainerToken)
            assertThat(
                FulfillmentInboundShipmentItemQueries.findByInboundShipmentToken(
                    session = session,
                    inboundShipmentToken = fixture.shipmentToken,
                ).map { it.token },
            ).containsExactlyInAnyOrder(
                fixture.mayLotToken,
                fixture.juneLotToken,
                fixture.nonLotToken,
                fixture.sameLotOtherContainerToken,
            )
            assertThat(
                FulfillmentInboundShipmentItemQueries.findByInboundShipmentToken(
                    session = session,
                    inboundShipmentToken = fixture.emptyShipmentToken,
                ),
            ).isEmpty()
        }
    }

    @Test
    fun `findByBrandVendorAndStatuses skips soft-deleted shipments`() {
        val brandToken = Token.generate<BRAND>()
        val liveShipmentToken = fulfillmentInboundShipmentDbSeeder.seed(
            brandToken = brandToken,
            status = Status.AWAITING,
            externalId = AWAITING_EXTERNAL_ID,
        )
        fulfillmentInboundShipmentDbSeeder.seed(
            brandToken = brandToken,
            status = Status.AWAITING,
            externalId = DELETED_EXTERNAL_ID,
            deletedAt = DELETED_AT,
        )

        transactor.callPrimaryReadOnly { session ->
            val found = FulfillmentInboundShipmentQueries.findByBrandVendorAndStatuses(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                statuses = InboundShipmentPollFilters.NON_TERMINAL_FAIRE_STATUSES,
                maxResults = OPEN_POLL_MAX_RESULTS,
            )
            assertThat(found.map { it.token }).containsExactly(liveShipmentToken)
        }
    }

    @Test
    fun `container query skips soft-deleted containers`() {
        val shipmentToken = fulfillmentInboundShipmentDbSeeder.seed()
        val liveContainerToken = fulfillmentInboundShipmentContainerDbSeeder.seed(inboundShipmentToken = shipmentToken)
        fulfillmentInboundShipmentContainerDbSeeder.seed(
            inboundShipmentToken = shipmentToken,
            containerNumber = 2,
            deletedAt = DELETED_AT,
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(
                FulfillmentInboundShipmentContainerQueries.findByInboundShipmentToken(
                    session = session,
                    inboundShipmentToken = shipmentToken,
                ).map { it.token },
            ).containsExactly(liveContainerToken)
        }
    }

    @Test
    fun `container query with includeDeleted returns soft-deleted containers`() {
        val shipmentToken = fulfillmentInboundShipmentDbSeeder.seed()
        val liveContainerToken = fulfillmentInboundShipmentContainerDbSeeder.seed(inboundShipmentToken = shipmentToken)
        val deletedContainerToken = fulfillmentInboundShipmentContainerDbSeeder.seed(
            inboundShipmentToken = shipmentToken,
            containerNumber = 2,
            deletedAt = DELETED_AT,
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(
                FulfillmentInboundShipmentContainerQueries.findByInboundShipmentToken(
                    session = session,
                    inboundShipmentToken = shipmentToken,
                    includeDeleted = true,
                ).map { it.token },
            ).containsExactlyInAnyOrder(liveContainerToken, deletedContainerToken)
        }
    }

    @Test
    fun `findByInboundShipmentContainerToken skips soft-deleted items`() {
        val fixture = seedLiveAndDeletedItem()

        transactor.callPrimaryReadOnly { session ->
            assertThat(
                FulfillmentInboundShipmentItemQueries.findByInboundShipmentContainerToken(
                    session = session,
                    inboundShipmentContainerToken = fixture.containerToken,
                    maxResults = MAX_ITEMS_PER_CONTAINER,
                ).map { it.token },
            ).containsExactly(fixture.liveItemToken)
        }
    }

    @Test
    fun `findDeletedByInboundShipmentContainerTokenAndVendorInventoryIds returns only deleted items with those ids`() {
        val fixture = seedLiveAndDeletedItem()
        fulfillmentInboundShipmentItemDbSeeder.seed(
            inboundShipmentContainerToken = fixture.containerToken,
            vendorInventoryId = OTHER_VENDOR_INVENTORY_ID,
            deletedAt = DELETED_AT,
        )
        fulfillmentInboundShipmentItemDbSeeder.seed(
            inboundShipmentContainerToken = fixture.containerToken,
            deletedAt = DELETED_AT,
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(
                FulfillmentInboundShipmentItemQueries.findDeletedByInboundShipmentContainerTokenAndVendorInventoryIds(
                    session = session,
                    inboundShipmentContainerToken = fixture.containerToken,
                    vendorInventoryIds = setOf(VENDOR_INVENTORY_ID),
                ).map { it.token },
            ).containsExactly(fixture.deletedItemToken)
        }
    }

    @Test
    fun `findByInboundShipmentToken skips soft-deleted items`() {
        val fixture = seedLiveAndDeletedItem()

        transactor.callPrimaryReadOnly { session ->
            assertThat(
                FulfillmentInboundShipmentItemQueries.findByInboundShipmentToken(
                    session = session,
                    inboundShipmentToken = fixture.shipmentToken,
                ).map { it.token },
            ).containsExactly(fixture.liveItemToken)
        }
    }

    @Test
    fun `findByInboundShipmentToken with includeDeleted returns soft-deleted items`() {
        val fixture = seedLiveAndDeletedItem()

        transactor.callPrimaryReadOnly { session ->
            assertThat(
                FulfillmentInboundShipmentItemQueries.findByInboundShipmentToken(
                    session = session,
                    inboundShipmentToken = fixture.shipmentToken,
                    includeDeleted = true,
                ).map { it.token },
            ).containsExactlyInAnyOrder(fixture.liveItemToken, fixture.deletedItemToken)
        }
    }

    private fun seedLiveAndDeletedItem(): LiveAndDeletedItemFixture {
        val shipmentToken = fulfillmentInboundShipmentDbSeeder.seed()
        val containerToken = fulfillmentInboundShipmentContainerDbSeeder.seed(inboundShipmentToken = shipmentToken)
        val liveItemToken = fulfillmentInboundShipmentItemDbSeeder.seed(
            inboundShipmentContainerToken = containerToken,
            vendorInventoryId = VENDOR_INVENTORY_ID,
            lotNumber = MAY_LOT_NUMBER,
        )
        val deletedItemToken = fulfillmentInboundShipmentItemDbSeeder.seed(
            inboundShipmentContainerToken = containerToken,
            vendorInventoryId = VENDOR_INVENTORY_ID,
            lotNumber = JUNE_LOT_NUMBER,
            deletedAt = DELETED_AT,
        )
        return LiveAndDeletedItemFixture(
            shipmentToken = shipmentToken,
            containerToken = containerToken,
            liveItemToken = liveItemToken,
            deletedItemToken = deletedItemToken,
        )
    }

    private fun createShipment(
        session: WriteSession,
        fulfillmentVendor: FulfillmentVendor = FulfillmentVendor.SHIPBOB,
        externalId: String? = null,
    ): DbFulfillmentInboundShipment {
        return dbFulfillmentInboundShipmentFactory.create(
            session = session,
            brandToken = Token.generate<BRAND>(),
            fulfillmentVendor = fulfillmentVendor,
            status = Status.AWAITING,
            packageType = PackageType.BOX,
            packagingStrategy = PackagingStrategy.PACKAGING_STRATEGY_UNKNOWN,
            createdVia = CreatedVia.VENDOR_PORTAL,
            vendorId = externalId,
        )
    }

    private fun createContainer(
        session: WriteSession,
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        containerNumber: Int,
        externalContainerId: String? = null,
    ): DbFulfillmentInboundShipmentContainer {
        return dbFulfillmentInboundShipmentContainerFactory.create(
            session = session,
            inboundShipmentToken = inboundShipmentToken,
            containerType = ContainerType.BOX,
            containerNumber = containerNumber,
            externalContainerId = externalContainerId,
        )
    }

    private fun createItem(
        session: WriteSession,
        container: DbFulfillmentInboundShipmentContainer,
        lotNumber: String? = null,
        lotExpirationDate: LocalDate? = null,
    ): DbFulfillmentInboundShipmentItem {
        return dbFulfillmentInboundShipmentItemFactory.create(
            session = session,
            container = container,
            vendorInventoryId = VENDOR_INVENTORY_ID,
            expectedQuantity = EXPECTED_QUANTITY,
            lotNumber = lotNumber,
            lotExpirationDate = lotExpirationDate,
        )
    }

    private data class ShipmentsWithContainersFixture(
        val shipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        val otherShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        val identifiedContainerToken: Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>,
        val draftContainerToken: Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>,
        val otherShipmentContainerToken: Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>,
    )

    private data class LiveAndDeletedItemFixture(
        val shipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        val containerToken: Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>,
        val liveItemToken: Token<FULFILLMENT_INBOUND_SHIPMENT_ITEM>,
        val deletedItemToken: Token<FULFILLMENT_INBOUND_SHIPMENT_ITEM>,
    )

    private data class ContainersWithLotItemsFixture(
        val shipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        val emptyShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        val firstContainerToken: Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>,
        val secondContainerToken: Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>,
        val mayLotToken: Token<FULFILLMENT_INBOUND_SHIPMENT_ITEM>,
        val juneLotToken: Token<FULFILLMENT_INBOUND_SHIPMENT_ITEM>,
        val nonLotToken: Token<FULFILLMENT_INBOUND_SHIPMENT_ITEM>,
        val sameLotOtherContainerToken: Token<FULFILLMENT_INBOUND_SHIPMENT_ITEM>,
    )
}
