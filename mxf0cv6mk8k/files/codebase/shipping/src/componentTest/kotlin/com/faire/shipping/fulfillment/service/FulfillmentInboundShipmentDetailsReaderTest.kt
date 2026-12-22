package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_ITEM
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.TestCrdbDefaultCustomModuleAddOn
import com.faire.proto.shipping.InboundShipmentContainer
import com.faire.proto.shipping.InboundShipmentCreatedVia
import com.faire.proto.shipping.InboundShipmentCreatedVia.CreatedVia
import com.faire.proto.shipping.InboundShipmentDetails
import com.faire.proto.shipping.InboundShipmentFulfillmentCenter
import com.faire.proto.shipping.InboundShipmentPackageType
import com.faire.proto.shipping.InboundShipmentPackageType.PackageType
import com.faire.proto.shipping.InboundShipmentPackagingStrategy
import com.faire.proto.shipping.InboundShipmentPackagingStrategy.PackagingStrategy
import com.faire.proto.shipping.InboundShipmentStatus
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.proto.shipping.InboundShipmentSubmissionIssue
import com.faire.proto.shipping.InboundShipmentSummary
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.fulfillment.FakeWireAdapterModule
import com.faire.shipping.fulfillment.persistence.FulfillmentCenterDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentContainerDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentDbSeeder
import com.faire.shipping.fulfillment.persistence.FulfillmentInboundShipmentItemDbSeeder
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentCenter
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipment.SubmissionError
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentEntitiesModule
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentInboundShipmentRejectionCode
import com.faire.shipping.persistence.crdb.ShippingCatalogsEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingOrdersEntitiesModule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

private const val FULFILLMENT_CENTER_NAME = "US (IL) Midwest Hub 2"

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentDetailsReaderTest {
    @get:Rule
    val rule = FaireCockroachDbPersistenceTestRule.Builder()
        .withMigrationResourcePath(SHIPPING_CRDB_MIGRATION_PATH)
        .extraModules(
            TestCrdbDefaultCustomModuleAddOn,
            FulfillmentEntitiesModule,
            ShippingOrdersEntitiesModule,
            ShippingCatalogsEntitiesModule,
            ShippingCrdbSchemaSuppressionsModule,
            FakeWireAdapterModule,
        )
        .build()

    @Inject
    private lateinit var fulfillmentInboundShipmentDetailsReader: FulfillmentInboundShipmentDetailsReader

    @Inject
    private lateinit var fulfillmentInboundShipmentDbSeeder: FulfillmentInboundShipmentDbSeeder

    @Inject
    private lateinit var fulfillmentInboundShipmentContainerDbSeeder: FulfillmentInboundShipmentContainerDbSeeder

    @Inject
    private lateinit var fulfillmentInboundShipmentItemDbSeeder: FulfillmentInboundShipmentItemDbSeeder

    @Inject
    private lateinit var fulfillmentCenterDbSeeder: FulfillmentCenterDbSeeder

    @Inject
    private lateinit var clock: TestClock

    private val brandToken = Token.generate<BRAND>()

    @Test
    fun `returns a draft with its containers in order, their items and its fulfillment center`() {
        val fulfillmentCenterToken = fulfillmentCenterDbSeeder.seed()
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seed(
            brandToken = brandToken,
            status = Status.DRAFT,
            packageType = PackageType.PALLET,
            packagingStrategy = PackagingStrategy.MULTIPLE_SKUS_PER_CONTAINER,
            createdVia = CreatedVia.BRAND_PORTAL,
            fulfillmentCenterToken = fulfillmentCenterToken,
            expectedArrivalDate = FulfillmentInboundShipmentDraftFactory.EXPECTED_ARRIVAL_DATE,
            purchaseOrderNumber = FulfillmentInboundShipmentDraftFactory.PURCHASE_ORDER_NUMBER,
            dangerousGoodsConfirmedAt = clock.currentDateTime(),
        )
        val secondContainerToken = fulfillmentInboundShipmentContainerDbSeeder.seed(
            inboundShipmentToken = inboundShipmentToken,
            containerNumber = 2,
            carrier = FulfillmentInboundShipmentDraftFactory.CARRIER,
        )
        val firstContainerToken = fulfillmentInboundShipmentContainerDbSeeder.seed(
            inboundShipmentToken = inboundShipmentToken,
            containerNumber = 1,
            carrier = FulfillmentInboundShipmentDraftFactory.CARRIER,
            trackingCode = FulfillmentInboundShipmentDraftFactory.TRACKING_NUMBER,
        )
        val firstContainerItemToken = fulfillmentInboundShipmentItemDbSeeder.seed(
            inboundShipmentContainerToken = firstContainerToken,
            expectedQuantity = 12,
            stowedQuantity = 10,
            productOptionToken = FulfillmentInboundShipmentDraftFactory.PRODUCT_OPTION_TOKEN,
            productToken = FulfillmentInboundShipmentDraftFactory.PRODUCT_TOKEN,
        )
        val secondContainerItemToken = fulfillmentInboundShipmentItemDbSeeder.seed(
            inboundShipmentContainerToken = secondContainerToken,
            expectedQuantity = 3,
            productOptionToken = FulfillmentInboundShipmentDraftFactory.PRODUCT_OPTION_TOKEN,
            productToken = FulfillmentInboundShipmentDraftFactory.PRODUCT_TOKEN,
        )

        assertThat(findOrNull(inboundShipmentToken)).isEqualTo(
            InboundShipmentDetails(
                summary = InboundShipmentSummary(
                    token = inboundShipmentToken.id,
                    purchaseOrderNumber = FulfillmentInboundShipmentDraftFactory.PURCHASE_ORDER_NUMBER,
                    status = InboundShipmentStatus.Status.DRAFT,
                    createdAt = clock.currentTimeMillis(),
                    expectedArrivalDate = FulfillmentInboundShipmentDraftFactory.EXPECTED_ARRIVAL_DATE.toString(),
                    quantityTotals = InboundShipmentSummary.QuantityTotals(expected = 15L, stowed = 10L),
                    createdVia = InboundShipmentCreatedVia.CreatedVia.BRAND_PORTAL,
                ),
                packageType = InboundShipmentPackageType.PackageType.PALLET,
                packagingStrategy = InboundShipmentPackagingStrategy.PackagingStrategy.MULTIPLE_SKUS_PER_CONTAINER,
                fulfillmentCenter = InboundShipmentFulfillmentCenter(token = fulfillmentCenterToken.id),
                dangerousGoodsConfirmed = true,
                carrier = FulfillmentInboundShipmentDraftFactory.CARRIER,
                containers = listOf(
                    InboundShipmentContainer(
                        token = firstContainerToken.id,
                        containerNumber = 1L,
                        trackingNumber = FulfillmentInboundShipmentDraftFactory.TRACKING_NUMBER,
                        items = listOf(item(token = firstContainerItemToken, expectedQuantity = 12L, stowedQuantity = 10L)),
                    ),
                    InboundShipmentContainer(
                        token = secondContainerToken.id,
                        containerNumber = 2L,
                        items = listOf(item(token = secondContainerItemToken, expectedQuantity = 3L)),
                    ),
                ),
            ),
        )
    }

    @Test
    fun `leaves out deleted containers and items`() {
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seedDraft(brandToken = brandToken)
        val containerToken = fulfillmentInboundShipmentContainerDbSeeder.seed(inboundShipmentToken = inboundShipmentToken)
        val itemToken = fulfillmentInboundShipmentItemDbSeeder.seed(inboundShipmentContainerToken = containerToken)
        fulfillmentInboundShipmentItemDbSeeder.seed(
            inboundShipmentContainerToken = containerToken,
            deletedAt = clock.currentDateTime(),
        )
        fulfillmentInboundShipmentContainerDbSeeder.seed(
            inboundShipmentToken = inboundShipmentToken,
            containerNumber = 2,
            deletedAt = clock.currentDateTime(),
        )

        val containers = findOrNull(inboundShipmentToken)!!.containers

        assertThat(containers.map { Pair(it.token, it.items.map { item -> item.token }) })
            .containsExactly(Pair(containerToken.id, listOf(itemToken.id)))
    }

    @Test
    fun `counts mismatched SKUs using grouped stowed quantities rather than received quantities`() {
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seed(
            brandToken = brandToken,
            status = Status.COMPLETED_WITH_DISCREPANCIES,
        )
        val firstContainer = fulfillmentInboundShipmentContainerDbSeeder.seed(inboundShipmentToken = inboundShipmentToken)
        val secondContainer = fulfillmentInboundShipmentContainerDbSeeder.seed(
            inboundShipmentToken = inboundShipmentToken,
            containerNumber = 2,
        )
        listOf(Pair(firstContainer, 6), Pair(secondContainer, 4)).forEach { (containerToken, expectedQuantity) ->
            fulfillmentInboundShipmentItemDbSeeder.seed(
                inboundShipmentContainerToken = containerToken,
                vendorInventoryId = "split",
                expectedQuantity = expectedQuantity,
                receivedQuantity = expectedQuantity + 1,
                stowedQuantity = 5,
            )
        }
        fulfillmentInboundShipmentItemDbSeeder.seed(
            inboundShipmentContainerToken = firstContainer,
            vendorInventoryId = "short",
            expectedQuantity = 10,
            receivedQuantity = 8,
            stowedQuantity = 8,
        )

        assertThat(findOrNull(inboundShipmentToken)!!.summary!!.mismatchedSkuCount).isEqualTo(1L)
    }

    @Test
    fun `returns the progress dates saved from the vendor`() {
        val arrivedAt = clock.currentDateTime().plusHours(1)
        val completedAt = arrivedAt.plusHours(5)
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seed(
            brandToken = brandToken,
            status = Status.COMPLETED_WITHOUT_DISCREPANCIES,
            arrivedAt = arrivedAt,
            completedAt = completedAt,
        )

        with(findOrNull(inboundShipmentToken)!!) {
            assertThat(listOf(this.arrivedAt, this.completedAt, cancelledAt))
                .containsExactly(arrivedAt.millis, completedAt.millis, null)
        }
    }

    @Test
    fun `returns when a cancelled shipment was cancelled`() {
        val cancelledAt = clock.currentDateTime().plusHours(1)
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seed(
            brandToken = brandToken,
            status = Status.CANCELLED,
            cancelledAt = cancelledAt,
        )

        assertThat(findOrNull(inboundShipmentToken)!!.cancelledAt).isEqualTo(cancelledAt.millis)
    }

    @Test
    fun `returns a ShipBob shipment with its fulfillment center before the warehouse address replicates`() {
        val fulfillmentCenterToken = fulfillmentCenterDbSeeder.seed(
            displayName = FULFILLMENT_CENTER_NAME,
            addressToken = Token.generate<ADDRESS>(),
        )
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seed(
            brandToken = brandToken,
            createdVia = CreatedVia.VENDOR_PORTAL,
            fulfillmentCenterToken = fulfillmentCenterToken,
        )

        with(findOrNull(inboundShipmentToken)!!) {
            assertThat(summary!!.createdVia).isEqualTo(InboundShipmentCreatedVia.CreatedVia.VENDOR_PORTAL)
            assertThat(fulfillmentCenter).isEqualTo(
                InboundShipmentFulfillmentCenter(
                    token = fulfillmentCenterToken.id,
                    name = FULFILLMENT_CENTER_NAME,
                    warehouseAddress = null,
                ),
            )
        }
    }

    @Test
    fun `a failed shipment returns a message for each stored rejection code`() {
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seed(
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

        val issues = findOrNull(inboundShipmentToken)!!.lastSubmissionIssues.map { it.issueCode }

        assertThat(issues).containsExactly(
            InboundShipmentSubmissionIssue.IssueCode.ARRIVAL_DATE_REJECTED,
            InboundShipmentSubmissionIssue.IssueCode.REFERENCE_INVALID,
        )
    }

    @Test
    fun `a shipment whose fulfillment center is inactive returns no fulfillment center`() {
        val inboundShipmentToken = fulfillmentInboundShipmentDbSeeder.seedDraft(
            brandToken = brandToken,
            fulfillmentCenterToken = fulfillmentCenterDbSeeder.seed(status = DbFulfillmentCenter.Companion.Status.INACTIVE),
        )

        assertThat(findOrNull(inboundShipmentToken)!!.fulfillmentCenter).isNull()
    }

    @Test
    fun `returns null for another brand's or a deleted shipment`() {
        val otherBrandsShipment = fulfillmentInboundShipmentDbSeeder.seedDraft(brandToken = Token.generate())
        val deletedShipment = fulfillmentInboundShipmentDbSeeder.seedDraft(
            brandToken = brandToken,
            deletedAt = clock.currentDateTime(),
        )

        assertThat(listOf(otherBrandsShipment, deletedShipment).map { findOrNull(it) })
            .containsOnlyNulls()
    }

    private fun findOrNull(inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>): InboundShipmentDetails? =
        fulfillmentInboundShipmentDetailsReader.findOrNull(
            brandToken = brandToken,
            inboundShipmentToken = inboundShipmentToken,
        )

    private fun item(
        token: Token<FULFILLMENT_INBOUND_SHIPMENT_ITEM>,
        expectedQuantity: Long,
        stowedQuantity: Long? = null,
    ): InboundShipmentContainer.Item = InboundShipmentContainer.Item(
        token = token.id,
        productOptionToken = FulfillmentInboundShipmentDraftFactory.PRODUCT_OPTION_TOKEN.id,
        productToken = FulfillmentInboundShipmentDraftFactory.PRODUCT_TOKEN.id,
        expectedQuantity = expectedQuantity,
        stowedQuantity = stowedQuantity,
    )
}
