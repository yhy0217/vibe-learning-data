package com.faire.shipping.fulfillment.persistence.queries

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.TestCrdbDefaultCustomModuleAddOn
import com.faire.persistence.Transactor
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentContainerDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentItemDbSeeder
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentEntitiesModule
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentItemQueries
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentQuantityTotals
import com.faire.shipping.persistence.crdb.ShippingCatalogsEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingOrdersEntitiesModule
import com.faire.yawn.pagination.PageNumber
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.LocalDate
import org.junit.Rule
import org.junit.Test
import java.time.Duration

private const val PAGE_SIZE = 50
private val DELETED_AT = DateTime(2026, 10, 21, 9, 0)
private val NEWEST_FIRST = FulfillmentInboundShipmentListSort(
    column = FulfillmentInboundShipmentListSort.Column.CREATED_AT,
    descending = true,
)

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentListQueriesTest {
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
    private lateinit var clock: TestClock

    @Inject
    private lateinit var fulfillmentInboundShipmentDbSeeder: FulfillmentInboundShipmentDbSeeder

    @Inject
    private lateinit var fulfillmentInboundShipmentContainerDbSeeder: FulfillmentInboundShipmentContainerDbSeeder

    @Inject
    private lateinit var fulfillmentInboundShipmentItemDbSeeder: FulfillmentInboundShipmentItemDbSeeder

    private val brandToken = Token.generate<BRAND>()

    @Test
    fun `findByBrand returns only the brand's live shipments in the requested statuses`() {
        val draft = fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken, status = Status.DRAFT)
        val failed = fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken, status = Status.FAILED)
        fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken, status = Status.AWAITING)
        fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken, status = Status.DRAFT, deletedAt = DELETED_AT)
        fulfillmentInboundShipmentDbSeeder.seed(brandToken = Token.generate(), status = Status.DRAFT)

        val found = findPage(filter(statuses = setOf(Status.DRAFT, Status.FAILED)))

        assertThat(found).containsExactlyInAnyOrder(draft, failed)
    }

    @Test
    fun `findByBrand with no statuses returns every status`() {
        val tokens = Status.entries.map { fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken, status = it) }

        assertThat(findPage(filter())).containsExactlyInAnyOrderElementsOf(tokens)
    }

    @Test
    fun `findByBrand filters on created at or after inclusive and created before exclusive`() {
        val start = clock.currentDateTime()
        fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken)
        clock.advance(Duration.ofDays(1))
        val atFrom = fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken)
        clock.advance(Duration.ofDays(1))
        val beforeTo = fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken)
        clock.advance(Duration.ofDays(1))
        fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken)

        val found = findPage(filter(createdAtOrAfter = start.plusDays(1), createdBefore = start.plusDays(3)))

        assertThat(found).containsExactlyInAnyOrder(atFrom, beforeTo)
    }

    @Test
    fun `findByBrand sorts by created in either direction`() {
        val oldest = fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken)
        clock.advance(Duration.ofHours(1))
        val middle = fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken)
        clock.advance(Duration.ofHours(1))
        val newest = fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken)

        assertThat(findPage(filter(), NEWEST_FIRST)).containsExactly(newest, middle, oldest)
        assertThat(findPage(filter(), NEWEST_FIRST.copy(descending = false))).containsExactly(oldest, middle, newest)
    }

    @Test
    fun `findByBrand breaks created ties by token so pages never overlap`() {
        val tokens = (1..5).map { fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken) }

        val firstPage = findPage(filter(), NEWEST_FIRST, pageNumber = 1, pageSize = 3)
        val secondPage = findPage(filter(), NEWEST_FIRST, pageNumber = 2, pageSize = 3)

        assertThat(firstPage + secondPage).containsExactlyElementsOf(tokens.sortedByDescending { it.id })
    }

    @Test
    fun `findByBrand sorts shipments with no expected arrival last in both directions`() {
        val noArrival = fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken)
        val early = fulfillmentInboundShipmentDbSeeder.seed(
            brandToken = brandToken,
            expectedArrivalDate = LocalDate(2026, 11, 3),
        )
        val late = fulfillmentInboundShipmentDbSeeder.seed(
            brandToken = brandToken,
            expectedArrivalDate = LocalDate(2026, 11, 20),
        )
        val byArrival = FulfillmentInboundShipmentListSort(
            column = FulfillmentInboundShipmentListSort.Column.EXPECTED_ARRIVAL_DATE,
            descending = false,
        )

        assertThat(findPage(filter(), byArrival)).containsExactly(early, late, noArrival)
        assertThat(findPage(filter(), byArrival.copy(descending = true))).containsExactly(late, early, noArrival)
    }

    @Test
    fun `sumQuantitiesByInboundShipmentTokens sums live items per shipment`() {
        val stowedShipment = fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken)
        val stowedContainer = fulfillmentInboundShipmentContainerDbSeeder.seed(inboundShipmentToken = stowedShipment)
        fulfillmentInboundShipmentItemDbSeeder.seed(
            inboundShipmentContainerToken = stowedContainer,
            vendorInventoryId = "101",
            expectedQuantity = 10,
            stowedQuantity = 9,
        )
        fulfillmentInboundShipmentItemDbSeeder.seed(
            inboundShipmentContainerToken = stowedContainer,
            vendorInventoryId = "102",
            expectedQuantity = 5,
            stowedQuantity = 5,
        )
        fulfillmentInboundShipmentItemDbSeeder.seed(
            inboundShipmentContainerToken = stowedContainer,
            vendorInventoryId = "103",
            expectedQuantity = 100,
            stowedQuantity = 100,
            deletedAt = DELETED_AT,
        )
        val draftShipment = fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken, status = Status.DRAFT)
        val draftContainer = fulfillmentInboundShipmentContainerDbSeeder.seed(inboundShipmentToken = draftShipment)
        fulfillmentInboundShipmentItemDbSeeder.seed(
            inboundShipmentContainerToken = draftContainer,
            vendorInventoryId = null,
            expectedQuantity = 7,
        )
        val emptyShipment = fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken)

        val sums = transactor.callPrimaryReadOnly { session ->
            FulfillmentInboundShipmentItemQueries.sumQuantitiesByInboundShipmentTokens(
                session = session,
                inboundShipmentTokens = setOf(stowedShipment, draftShipment, emptyShipment),
            )
        }

        assertThat(sums).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                stowedShipment to FulfillmentInboundShipmentQuantityTotals(expected = 15L, stowed = 14L),
                draftShipment to FulfillmentInboundShipmentQuantityTotals(expected = 7L, stowed = null),
            ),
        )
    }

    @Test
    fun `sumQuantitiesByInboundShipmentTokens returns nothing for no shipments`() {
        val sums = transactor.callPrimaryReadOnly { session ->
            FulfillmentInboundShipmentItemQueries.sumQuantitiesByInboundShipmentTokens(
                session = session,
                inboundShipmentTokens = setOf(),
            )
        }

        assertThat(sums).isEmpty()
    }

    @Test
    fun `countByStatusForBrand counts the brand's live shipments per status`() {
        repeat(2) { fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken, status = Status.DRAFT) }
        fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken, status = Status.AWAITING)
        fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken, status = Status.DRAFT, deletedAt = DELETED_AT)
        fulfillmentInboundShipmentDbSeeder.seed(brandToken = Token.generate(), status = Status.DRAFT)

        val counts = transactor.callPrimaryReadOnly { session ->
            FulfillmentInboundShipmentQueries.countByStatusForBrand(session, brandToken)
        }

        assertThat(counts).isEqualTo(mapOf(Status.DRAFT to 2L, Status.AWAITING to 1L))
    }

    @Test
    fun `search matches the external id exactly`() {
        val match = fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken, externalId = "10290")
        fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken, externalId = "102901")

        val search = FulfillmentInboundShipmentSearchTerms(vendorId = "10290", inboundShipmentToken = null)

        assertThat(findPage(filter(search = search))).containsExactly(match)
    }

    @Test
    fun `search matches the inbound shipment token exactly`() {
        val match = fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken)
        fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken)

        val search = FulfillmentInboundShipmentSearchTerms(vendorId = null, inboundShipmentToken = match)

        assertThat(findPage(filter(search = search))).containsExactly(match)
    }

    @Test
    fun `search returns a row when either id matches`() {
        val byExternalId = fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken, externalId = "10290")
        val byToken = fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken)
        fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken, externalId = "55555")

        val search = FulfillmentInboundShipmentSearchTerms(vendorId = "10290", inboundShipmentToken = byToken)

        assertThat(findPage(filter(search = search))).containsExactlyInAnyOrder(byExternalId, byToken)
    }

    @Test
    fun `search with no id to match returns nothing`() {
        fulfillmentInboundShipmentDbSeeder.seed(brandToken = brandToken, purchaseOrderNumber = "Spring restock")

        val search = FulfillmentInboundShipmentSearchTerms(vendorId = null, inboundShipmentToken = null)

        assertThat(findPage(filter(search = search))).isEmpty()
    }

    @Test
    fun `search never returns another brand's shipments`() {
        fulfillmentInboundShipmentDbSeeder.seed(brandToken = Token.generate(), externalId = "10290")

        val search = FulfillmentInboundShipmentSearchTerms(vendorId = "10290", inboundShipmentToken = null)

        assertThat(findPage(filter(search = search))).isEmpty()
    }

    private fun filter(
        statuses: Set<Status>? = null,
        createdAtOrAfter: DateTime? = null,
        createdBefore: DateTime? = null,
        search: FulfillmentInboundShipmentSearchTerms? = null,
    ): FulfillmentInboundShipmentListFilter = FulfillmentInboundShipmentListFilter(
        brandToken = brandToken,
        statuses = statuses,
        createdAtOrAfter = createdAtOrAfter,
        createdBefore = createdBefore,
        search = search,
    )

    private fun findPage(
        filter: FulfillmentInboundShipmentListFilter,
        sort: FulfillmentInboundShipmentListSort = NEWEST_FIRST,
        pageNumber: Int = 1,
        pageSize: Int = PAGE_SIZE,
    ): List<Token<FULFILLMENT_INBOUND_SHIPMENT>> = transactor.callPrimaryReadOnly { session ->
        FulfillmentInboundShipmentQueries.findByBrand(
            session = session,
            filter = filter,
            sort = sort,
            page = PageNumber.oneIndexed(pageNumber) / pageSize,
        ).results.map { it.token }
    }
}
