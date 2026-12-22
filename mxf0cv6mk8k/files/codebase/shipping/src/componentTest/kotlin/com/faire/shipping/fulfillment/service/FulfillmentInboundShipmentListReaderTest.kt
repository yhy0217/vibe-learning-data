package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_CONTAINER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.TestCrdbDefaultCustomModuleAddOn
import com.faire.proto.data.PaginationData
import com.faire.proto.shipping.InboundShipmentCreatedVia
import com.faire.proto.shipping.InboundShipmentCreatedVia.CreatedVia
import com.faire.proto.shipping.InboundShipmentStatus
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.proto.shipping.InboundShipmentSubmissionIssue
import com.faire.proto.shipping.InboundShipmentSummary
import com.faire.proto.shipping.ListInboundShipmentsResponse
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentContainerDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentItemDbSeeder
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipment.SubmissionError
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentEntitiesModule
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentInboundShipmentRejectionCode
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentListFilter
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentListSort
import com.faire.shipping.persistence.crdb.ShippingCatalogsEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingOrdersEntitiesModule
import com.faire.yawn.pagination.Page
import com.faire.yawn.pagination.PageNumber
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.Duration
import org.joda.time.LocalDate
import org.junit.Rule
import org.junit.Test

private const val EXTERNAL_ID = "10290"
private const val PURCHASE_ORDER_NUMBER = "Spring restock"
private const val PAGE_SIZE = 50
private val EXPECTED_ARRIVAL_DATE = LocalDate(2026, 11, 20)
private val NEWEST_FIRST = FulfillmentInboundShipmentListSort(
    column = FulfillmentInboundShipmentListSort.Column.CREATED_AT,
    descending = true,
)

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentListReaderTest {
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
    private lateinit var fulfillmentInboundShipmentListReader: FulfillmentInboundShipmentListReader

    @Inject
    private lateinit var fulfillmentInboundShipmentDbSeeder: FulfillmentInboundShipmentDbSeeder

    @Inject
    private lateinit var fulfillmentInboundShipmentContainerDbSeeder: FulfillmentInboundShipmentContainerDbSeeder

    @Inject
    private lateinit var fulfillmentInboundShipmentItemDbSeeder: FulfillmentInboundShipmentItemDbSeeder

    @Inject
    private lateinit var clock: TestClock

    private val brandToken = Token.generate<BRAND>()

    @Test
    fun `maps a shipment to its summary with quantity totals`() {
        val token = fulfillmentInboundShipmentDbSeeder.seed(
            brandToken = brandToken,
            status = Status.AWAITING,
            createdVia = CreatedVia.BRAND_PORTAL,
            externalId = EXTERNAL_ID,
            expectedArrivalDate = EXPECTED_ARRIVAL_DATE,
            purchaseOrderNumber = PURCHASE_ORDER_NUMBER,
        )
        val container = fulfillmentInboundShipmentContainerDbSeeder.seed(inboundShipmentToken = token)
        fulfillmentInboundShipmentItemDbSeeder.seed(
            inboundShipmentContainerToken = container,
            vendorInventoryId = "101",
            expectedQuantity = 12,
            stowedQuantity = 10,
        )

        assertThat(list().inboundShipments).containsExactly(
            InboundShipmentSummary(
                token = token.id,
                externalId = EXTERNAL_ID,
                purchaseOrderNumber = PURCHASE_ORDER_NUMBER,
                status = InboundShipmentStatus.Status.AWAITING,
                createdAt = clock.currentTimeMillis(),
                expectedArrivalDate = "2026-11-20",
                quantityTotals = InboundShipmentSummary.QuantityTotals(expected = 12L, stowed = 10L),
                createdVia = InboundShipmentCreatedVia.CreatedVia.BRAND_PORTAL,
            ),
        )
    }

    @Test
    fun `a shipment with no items has zero expected and no stowed total`() {
        fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken, status = Status.DRAFT)

        assertThat(list().inboundShipments.single().quantityTotals)
            .isEqualTo(InboundShipmentSummary.QuantityTotals(expected = 0L, stowed = null))
    }

    @Test
    fun `counts the SKUs that are off on a shipment completed with discrepancies`() {
        val token = fulfillmentInboundShipmentDbSeeder.seed(
            brandToken = brandToken,
            status = Status.COMPLETED_WITH_DISCREPANCIES,
        )
        val firstContainer = fulfillmentInboundShipmentContainerDbSeeder.seed(inboundShipmentToken = token)
        val secondContainer = fulfillmentInboundShipmentContainerDbSeeder.seed(
            inboundShipmentToken = token,
            containerNumber = 2,
        )
        seedItem(firstContainer, vendorInventoryId = "split", expected = 6, received = 5, stowed = 5)
        seedItem(secondContainer, vendorInventoryId = "split", expected = 4, received = 5, stowed = 5)
        seedItem(firstContainer, vendorInventoryId = "short", expected = 10, received = 8, stowed = 8)
        seedItem(firstContainer, vendorInventoryId = "over", expected = 4, received = 6, stowed = 6)
        seedItem(firstContainer, vendorInventoryId = "never-stowed", expected = 3, received = 3, stowed = null)

        assertThat(list().inboundShipments.single().mismatchedSkuCount).isEqualTo(3L)
    }

    @Test
    fun `counts a SKU once when only some of its rows have a product option`() {
        val token = fulfillmentInboundShipmentDbSeeder.seed(
            brandToken = brandToken,
            status = Status.COMPLETED_WITH_DISCREPANCIES,
        )
        val firstContainer = fulfillmentInboundShipmentContainerDbSeeder.seed(inboundShipmentToken = token)
        val secondContainer = fulfillmentInboundShipmentContainerDbSeeder.seed(
            inboundShipmentToken = token,
            containerNumber = 2,
        )
        fulfillmentInboundShipmentItemDbSeeder.seed(
            inboundShipmentContainerToken = firstContainer,
            vendorInventoryId = "101",
            productOptionToken = Token.generate(),
            expectedQuantity = 6,
            receivedQuantity = 5,
            stowedQuantity = 5,
        )
        seedItem(secondContainer, vendorInventoryId = "101", expected = 4, received = 5, stowed = 5)
        seedItem(firstContainer, vendorInventoryId = "short", expected = 10, received = 8, stowed = 8)

        assertThat(list().inboundShipments.single().mismatchedSkuCount).isEqualTo(1L)
    }

    @Test
    fun `does not count a SKU that was over received when the stowed units match expected`() {
        val token = fulfillmentInboundShipmentDbSeeder.seed(
            brandToken = brandToken,
            status = Status.COMPLETED_WITH_DISCREPANCIES,
        )
        val container = fulfillmentInboundShipmentContainerDbSeeder.seed(inboundShipmentToken = token)
        seedItem(container, vendorInventoryId = "101", expected = 10, received = 12, stowed = 10)
        seedItem(container, vendorInventoryId = "102", expected = 5, received = 5, stowed = 5)

        assertThat(list().inboundShipments.single().mismatchedSkuCount).isEqualTo(0L)
    }

    @Test
    fun `counts each shipment completed with discrepancies on the page separately`() {
        val firstToken = fulfillmentInboundShipmentDbSeeder.seed(
            brandToken = brandToken,
            status = Status.COMPLETED_WITH_DISCREPANCIES,
        )
        clock.advance(Duration.standardMinutes(1))
        val secondToken = fulfillmentInboundShipmentDbSeeder.seed(
            brandToken = brandToken,
            status = Status.COMPLETED_WITH_DISCREPANCIES,
        )
        val firstContainer = fulfillmentInboundShipmentContainerDbSeeder.seed(inboundShipmentToken = firstToken)
        val secondContainer = fulfillmentInboundShipmentContainerDbSeeder.seed(inboundShipmentToken = secondToken)
        seedItem(firstContainer, vendorInventoryId = "101", expected = 10, received = 8, stowed = 8)
        seedItem(secondContainer, vendorInventoryId = "101", expected = 2, received = 4, stowed = 4)
        seedItem(secondContainer, vendorInventoryId = "102", expected = 5, received = 3, stowed = 3)

        assertThat(list().inboundShipments.associate { it.token to it.mismatchedSkuCount }).isEqualTo(
            mapOf(firstToken.id to 1L, secondToken.id to 2L),
        )
    }

    @Test
    fun `leaves deleted items out of the mismatched SKU count`() {
        val token = fulfillmentInboundShipmentDbSeeder.seed(
            brandToken = brandToken,
            status = Status.COMPLETED_WITH_DISCREPANCIES,
        )
        val container = fulfillmentInboundShipmentContainerDbSeeder.seed(inboundShipmentToken = token)
        seedItem(container, vendorInventoryId = "101", expected = 10, received = 8, stowed = 8)
        fulfillmentInboundShipmentItemDbSeeder.seed(
            inboundShipmentContainerToken = container,
            vendorInventoryId = "102",
            expectedQuantity = 5,
            receivedQuantity = 1,
            stowedQuantity = 1,
            deletedAt = clock.currentDateTime(),
        )

        assertThat(list().inboundShipments.single().mismatchedSkuCount).isEqualTo(1L)
    }

    @Test
    fun `leaves the mismatched SKU count empty unless the shipment completed with discrepancies`() {
        listOf(Status.RECEIVING, Status.COMPLETED_WITHOUT_DISCREPANCIES).forEach { status ->
            val token = fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken, status = status)
            val container = fulfillmentInboundShipmentContainerDbSeeder.seed(inboundShipmentToken = token)
            seedItem(container, vendorInventoryId = "101", expected = 10, received = 4, stowed = 4)
        }

        assertThat(list().inboundShipments.map { it.mismatchedSkuCount }).containsOnlyNulls()
    }

    @Test
    fun `a failed shipment returns a message for each stored rejection code`() {
        fulfillmentInboundShipmentDbSeeder.seed(
            brandToken = brandToken,
            status = Status.FAILED,
            lastSubmissionError = SubmissionError(
                issues = listOf(
                    SubmissionError.Issue(code = FulfillmentInboundShipmentRejectionCode.ARRIVAL_DATE_REJECTED),
                    SubmissionError.Issue(code = FulfillmentInboundShipmentRejectionCode.REFERENCE_INVALID),
                ),
            ),
            lastSubmissionErrorAt = clock.currentDateTime(),
        )

        val issues = list().inboundShipments.single().lastSubmissionIssues.map { it.issueCode }

        assertThat(issues).containsExactly(
            InboundShipmentSubmissionIssue.IssueCode.ARRIVAL_DATE_REJECTED,
            InboundShipmentSubmissionIssue.IssueCode.REFERENCE_INVALID,
        )
    }

    @Test
    fun `leaves the submission issues empty unless the shipment failed`() {
        fulfillmentInboundShipmentDbSeeder.seed(
            brandToken = brandToken,
            status = Status.SUBMITTED,
            lastSubmissionError = SubmissionError(
                issues = listOf(SubmissionError.Issue(code = FulfillmentInboundShipmentRejectionCode.REFERENCE_INVALID)),
            ),
            lastSubmissionErrorAt = clock.currentDateTime(),
        )

        assertThat(list().inboundShipments.single().lastSubmissionIssues).isEmpty()
    }

    @Test
    fun `pages the results and reports the total for the filtered list`() {
        repeat(3) {
            fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken)
            clock.advance(Duration.standardMinutes(1))
        }
        fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken, deletedAt = clock.currentDateTime())
        fulfillmentInboundShipmentDbSeeder.seed(brandToken = Token.generate())

        with(list(page = PageNumber.oneIndexed(2) / 2)) {
            assertThat(inboundShipments).hasSize(1)
            assertThat(paginationData).isEqualTo(
                PaginationData(pageNumber = 2, pageSize = 2, pageCount = 2, totalResults = 3),
            )
        }
    }

    private fun list(page: Page = PageNumber.oneIndexed(1) / PAGE_SIZE): ListInboundShipmentsResponse =
        fulfillmentInboundShipmentListReader.list(
            filter = FulfillmentInboundShipmentListFilter(
                brandToken = brandToken,
                statuses = null,
                createdAtOrAfter = null,
                createdBefore = null,
                search = null,
            ),
            sort = NEWEST_FIRST,
            page = page,
        )

    private fun seedItem(
        inboundShipmentContainerToken: Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>,
        vendorInventoryId: String,
        expected: Int,
        received: Int,
        stowed: Int?,
    ) {
        fulfillmentInboundShipmentItemDbSeeder.seed(
            inboundShipmentContainerToken = inboundShipmentContainerToken,
            vendorInventoryId = vendorInventoryId,
            expectedQuantity = expected,
            receivedQuantity = received,
            stowedQuantity = stowed,
        )
    }
}
