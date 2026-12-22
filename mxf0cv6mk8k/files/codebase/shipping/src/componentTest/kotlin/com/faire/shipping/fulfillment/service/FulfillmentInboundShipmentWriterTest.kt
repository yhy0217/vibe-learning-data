package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_CENTER
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.TestCrdbDefaultCustomModuleAddOn
import com.faire.persistence.Transactor
import com.faire.proto.shipping.InboundShipmentCreatedVia.CreatedVia
import com.faire.proto.shipping.InboundShipmentPackageType.PackageType
import com.faire.proto.shipping.InboundShipmentPackagingStrategy.PackagingStrategy
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipment
import com.faire.shipping.fulfillment.persistence.entities.FulfillmentEntitiesModule
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentQueries
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.BOX_LABELS_URI
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.EXPECTED_ARRIVAL_DATE
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.EXTERNAL_ID
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.LAST_SYNCED_AT
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.PURCHASE_ORDER_NUMBER
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.VENDOR_INSERTED_AT
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.VENDOR_STATUS
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorResponseFactory.VENDOR_UPDATED_AT
import com.faire.shipping.persistence.crdb.ShippingCatalogsEntitiesModule
import com.faire.shipping.persistence.crdb.ShippingOrdersEntitiesModule
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.Rule
import org.junit.Test

private const val OTHER_EXTERNAL_ID = "wro_456"
private const val UPDATED_PURCHASE_ORDER_NUMBER = "PO-2"
private val EXPECTED_ARRIVED_AT = DateTime(2026, 1, 20, 9, 0)
private val EXPECTED_RECEIVING_STARTED_AT = DateTime(2026, 1, 21, 9, 0)
private val EXPECTED_COMPLETED_AT = DateTime(2026, 1, 22, 9, 0)
private val EXPECTED_CANCELLED_AT = DateTime(2026, 1, 23, 9, 0)
private val EARLIER_VENDOR_UPDATED_AT = DateTime(2026, 1, 12, 12, 0)
private val LATER_VENDOR_UPDATED_AT = DateTime(2026, 1, 18, 12, 0)
private val EARLIER_LAST_SYNCED_AT = DateTime(2026, 8, 20, 11, 0)
private val LATER_LAST_SYNCED_AT = DateTime(2026, 8, 27, 11, 0)

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundShipmentWriterTest {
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
    private lateinit var fulfillmentInboundShipmentWriter: FulfillmentInboundShipmentWriter

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Test
    fun `create maps vendor fields and uses vendorInsertedAt as submittedAt and createdAt`() {
        val brandToken = Token.generate<BRAND>()
        val storedFulfillmentCenterToken = Token.generate<FULFILLMENT_CENTER>()

        val withoutCenter = createOrUpdate(
            brandToken = brandToken,
            inboundShipment = FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(),
            fulfillmentCenterToken = null,
            lastSyncedAt = LAST_SYNCED_AT,
        )
        val withCenter = createOrUpdate(
            brandToken = brandToken,
            inboundShipment = FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(
                vendorId = OTHER_EXTERNAL_ID,
                arrivedAt = EXPECTED_ARRIVED_AT,
                receivingStartedAt = EXPECTED_RECEIVING_STARTED_AT,
                completedAt = EXPECTED_COMPLETED_AT,
            ),
            fulfillmentCenterToken = storedFulfillmentCenterToken,
            lastSyncedAt = LAST_SYNCED_AT,
        )

        assertThat(withoutCenter.vendorFieldsWritten).isTrue()
        assertThat(withCenter.vendorFieldsWritten).isTrue()

        assertStored(withoutCenter.inboundShipmentToken) {
            assertThat(createdVia).isEqualTo(CreatedVia.VENDOR_PORTAL)
            assertThat(submittedAt).isEqualTo(VENDOR_INSERTED_AT)
            assertThat(createdAt).isEqualTo(VENDOR_INSERTED_AT)
            assertThat(vendorLastUpdatedAt).isEqualTo(VENDOR_UPDATED_AT)
            assertThat(lastSyncedAt).isEqualTo(LAST_SYNCED_AT)
            assertThat(status).isEqualTo(Status.AWAITING)
            assertThat(vendorStatus).isEqualTo(VENDOR_STATUS)
            assertThat(packageType).isEqualTo(PackageType.BOX)
            assertThat(packagingStrategy).isEqualTo(PackagingStrategy.ONE_SKU_PER_CONTAINER)
            assertThat(expectedArrivalDate).isEqualTo(EXPECTED_ARRIVAL_DATE)
            assertThat(purchaseOrderNumber).isEqualTo(PURCHASE_ORDER_NUMBER)
            assertThat(boxLabelsUri).isEqualTo(BOX_LABELS_URI)
            assertThat(fulfillmentCenterToken).isNull()
        }
        assertStored(withCenter.inboundShipmentToken) {
            assertThat(fulfillmentCenterToken).isEqualTo(storedFulfillmentCenterToken)
            assertThat(arrivedAt).isEqualTo(EXPECTED_ARRIVED_AT)
            assertThat(receivingStartedAt).isEqualTo(EXPECTED_RECEIVING_STARTED_AT)
            assertThat(completedAt).isEqualTo(EXPECTED_COMPLETED_AT)
            assertThat(lastSyncedAt).isEqualTo(LAST_SYNCED_AT)
        }
    }

    @Test
    fun `a later GET reporting no arrival date keeps the stored one`() {
        val brandToken = Token.generate<BRAND>()

        val created = createOrUpdate(
            brandToken = brandToken,
            inboundShipment = FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(),
            lastSyncedAt = LAST_SYNCED_AT,
        )
        assertStored(created.inboundShipmentToken) {
            assertThat(expectedArrivalDate).isEqualTo(EXPECTED_ARRIVAL_DATE)
        }

        createOrUpdate(
            brandToken = brandToken,
            inboundShipment = FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(
                vendorLastUpdatedAt = LATER_VENDOR_UPDATED_AT,
                expectedArrivalDate = null,
            ),
            lastSyncedAt = LATER_LAST_SYNCED_AT,
        )

        assertStored(created.inboundShipmentToken) {
            assertThat(expectedArrivalDate).isEqualTo(EXPECTED_ARRIVAL_DATE)
        }
    }

    @Test
    fun `equal or newer vendorLastUpdatedAt copies vendor fields`() {
        val brandToken = Token.generate<BRAND>()
        createOrUpdate(
            brandToken = brandToken,
            inboundShipment = FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(
                status = Status.COMPLETED_WITH_DISCREPANCIES,
                vendorStatus = "Completed",
                vendorLastUpdatedAt = EARLIER_VENDOR_UPDATED_AT,
            ),
            lastSyncedAt = EARLIER_LAST_SYNCED_AT,
        )

        val equalTimestamp = createOrUpdate(
            brandToken = brandToken,
            inboundShipment = FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(
                status = Status.COMPLETED_WITHOUT_DISCREPANCIES,
                vendorStatus = "Completed",
                vendorLastUpdatedAt = EARLIER_VENDOR_UPDATED_AT,
                purchaseOrderNumber = UPDATED_PURCHASE_ORDER_NUMBER,
            ),
            lastSyncedAt = LAST_SYNCED_AT,
        )
        assertThat(equalTimestamp.vendorFieldsWritten).isTrue()
        assertStored(equalTimestamp.inboundShipmentToken) {
            assertThat(status).isEqualTo(Status.COMPLETED_WITHOUT_DISCREPANCIES)
            assertThat(purchaseOrderNumber).isEqualTo(UPDATED_PURCHASE_ORDER_NUMBER)
            assertThat(lastSyncedAt).isEqualTo(LAST_SYNCED_AT)
        }

        val newerTimestamp = createOrUpdate(
            brandToken = brandToken,
            inboundShipment = FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(
                status = Status.COMPLETED_WITH_DISCREPANCIES,
                vendorStatus = "Completed",
                vendorLastUpdatedAt = VENDOR_UPDATED_AT,
            ),
            lastSyncedAt = LATER_LAST_SYNCED_AT,
        )
        with(newerTimestamp) {
            assertThat(vendorFieldsWritten).isTrue()
            assertThat(inboundShipmentToken).isEqualTo(equalTimestamp.inboundShipmentToken)
        }
        assertStored(newerTimestamp.inboundShipmentToken) {
            assertThat(status).isEqualTo(Status.COMPLETED_WITH_DISCREPANCIES)
            assertThat(lastSyncedAt).isEqualTo(LATER_LAST_SYNCED_AT)
        }
    }

    @Test
    fun `null fulfillmentCenterToken on a later GET keeps the stored warehouse`() {
        val brandToken = Token.generate<BRAND>()
        val storedFulfillmentCenterToken = Token.generate<FULFILLMENT_CENTER>()
        val created = createOrUpdate(
            brandToken = brandToken,
            inboundShipment = FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(status = Status.AWAITING),
            fulfillmentCenterToken = storedFulfillmentCenterToken,
            lastSyncedAt = EARLIER_LAST_SYNCED_AT,
        )

        val laterGet = createOrUpdate(
            brandToken = brandToken,
            inboundShipment = FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(
                status = Status.ARRIVED,
                vendorLastUpdatedAt = LATER_VENDOR_UPDATED_AT,
            ),
            fulfillmentCenterToken = null,
            lastSyncedAt = LAST_SYNCED_AT,
        )
        with(laterGet) {
            assertThat(vendorFieldsWritten).isTrue()
            assertThat(inboundShipmentToken).isEqualTo(created.inboundShipmentToken)
        }
        assertStored(created.inboundShipmentToken) {
            assertThat(fulfillmentCenterToken).isEqualTo(storedFulfillmentCenterToken)
            assertThat(status).isEqualTo(Status.ARRIVED)
            assertThat(lastSyncedAt).isEqualTo(LAST_SYNCED_AT)
        }
    }

    @Test
    fun `null vendor snapshot fields on a later GET keep stored values`() {
        val brandToken = Token.generate<BRAND>()
        val storedFulfillmentCenterToken = Token.generate<FULFILLMENT_CENTER>()
        val created = createOrUpdate(
            brandToken = brandToken,
            inboundShipment = FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(
                status = Status.COMPLETED_WITHOUT_DISCREPANCIES,
                arrivedAt = EXPECTED_ARRIVED_AT,
                receivingStartedAt = EXPECTED_RECEIVING_STARTED_AT,
                completedAt = EXPECTED_COMPLETED_AT,
                cancelledAt = EXPECTED_CANCELLED_AT,
            ),
            fulfillmentCenterToken = storedFulfillmentCenterToken,
            lastSyncedAt = EARLIER_LAST_SYNCED_AT,
        )

        val laterGet = createOrUpdate(
            brandToken = brandToken,
            inboundShipment = FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(
                status = Status.ARRIVED,
                vendorLastUpdatedAt = LATER_VENDOR_UPDATED_AT,
                purchaseOrderNumber = null,
                boxLabelsUri = null,
                arrivedAt = null,
                receivingStartedAt = null,
                completedAt = null,
                cancelledAt = null,
            ),
            fulfillmentCenterToken = null,
            lastSyncedAt = LAST_SYNCED_AT,
        )
        with(laterGet) {
            assertThat(vendorFieldsWritten).isTrue()
            assertThat(inboundShipmentToken).isEqualTo(created.inboundShipmentToken)
        }
        assertStored(created.inboundShipmentToken) {
            assertThat(purchaseOrderNumber).isEqualTo(PURCHASE_ORDER_NUMBER)
            assertThat(boxLabelsUri).isEqualTo(BOX_LABELS_URI)
            assertThat(arrivedAt).isEqualTo(EXPECTED_ARRIVED_AT)
            assertThat(receivingStartedAt).isEqualTo(EXPECTED_RECEIVING_STARTED_AT)
            assertThat(completedAt).isEqualTo(EXPECTED_COMPLETED_AT)
            assertThat(cancelledAt).isEqualTo(EXPECTED_CANCELLED_AT)
            assertThat(fulfillmentCenterToken).isEqualTo(storedFulfillmentCenterToken)
            assertThat(status).isEqualTo(Status.ARRIVED)
            assertThat(lastSyncedAt).isEqualTo(LAST_SYNCED_AT)
        }
    }

    @Test
    fun `STATUS_UNKNOWN on create writes vendor fields`() {
        val brandToken = Token.generate<BRAND>()
        val result = createOrUpdate(
            brandToken = brandToken,
            inboundShipment = FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(status = Status.STATUS_UNKNOWN),
            lastSyncedAt = LAST_SYNCED_AT,
        )

        assertThat(result.vendorFieldsWritten).isTrue()
        assertStored(result.inboundShipmentToken) {
            assertThat(status).isEqualTo(Status.STATUS_UNKNOWN)
            assertThat(vendorStatus).isEqualTo(VENDOR_STATUS)
            assertThat(vendorLastUpdatedAt).isEqualTo(VENDOR_UPDATED_AT)
            assertThat(lastSyncedAt).isEqualTo(LAST_SYNCED_AT)
        }
    }

    @Test
    fun `stale GET or UNKNOWN over known skips vendor fields and still sets lastSyncedAt`() {
        val brandToken = Token.generate<BRAND>()
        val created = createOrUpdate(
            brandToken = brandToken,
            inboundShipment = FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(status = Status.AWAITING),
            lastSyncedAt = EARLIER_LAST_SYNCED_AT,
        )

        val stale = createOrUpdate(
            brandToken = brandToken,
            inboundShipment = FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(
                status = Status.ARRIVED,
                vendorLastUpdatedAt = EARLIER_VENDOR_UPDATED_AT,
            ),
            lastSyncedAt = LAST_SYNCED_AT,
        )
        with(stale) {
            assertThat(vendorFieldsWritten).isFalse()
            assertThat(inboundShipmentToken).isEqualTo(created.inboundShipmentToken)
        }
        assertStored(created.inboundShipmentToken) {
            assertThat(status).isEqualTo(Status.AWAITING)
            assertThat(lastSyncedAt).isEqualTo(LAST_SYNCED_AT)
        }

        val unknown = createOrUpdate(
            brandToken = brandToken,
            inboundShipment = FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(
                status = Status.STATUS_UNKNOWN,
                vendorStatus = "Mystery",
                vendorLastUpdatedAt = LATER_VENDOR_UPDATED_AT,
            ),
            lastSyncedAt = LATER_LAST_SYNCED_AT,
        )
        assertThat(unknown.vendorFieldsWritten).isFalse()
        assertStored(created.inboundShipmentToken) {
            assertThat(status).isEqualTo(Status.AWAITING)
            assertThat(vendorStatus).isEqualTo(VENDOR_STATUS)
            assertThat(lastSyncedAt).isEqualTo(LATER_LAST_SYNCED_AT)
        }
    }

    @Test
    fun `update keeps the stored createdAt`() {
        val brandToken = Token.generate<BRAND>()
        val inboundShipmentToken = seedExisting(
            brandToken = brandToken,
            createdVia = CreatedVia.VENDOR_PORTAL,
            status = Status.AWAITING,
            vendorLastUpdatedAt = EARLIER_VENDOR_UPDATED_AT,
        )
        val storedCreatedAt = transactor.callPrimaryReadOnly { session ->
            FulfillmentInboundShipmentQueries.findByToken(session, inboundShipmentToken).createdAt
        }

        createOrUpdate(
            brandToken = brandToken,
            inboundShipment = FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(),
            lastSyncedAt = LAST_SYNCED_AT,
        )

        assertThat(storedCreatedAt).isNotEqualTo(VENDOR_INSERTED_AT)
        assertStored(inboundShipmentToken) {
            assertThat(createdAt).isEqualTo(storedCreatedAt)
            assertThat(submittedAt).isEqualTo(VENDOR_INSERTED_AT)
        }
    }

    @Test
    fun `BRAND_PORTAL keeps submittedAt when vendor fields update`() {
        val brandToken = Token.generate<BRAND>()
        val originalSubmittedAt = DateTime(2026, 1, 5, 8, 0)
        val inboundShipmentToken = seedExisting(
            brandToken = brandToken,
            createdVia = CreatedVia.BRAND_PORTAL,
            status = Status.SUBMITTED,
            submittedAt = originalSubmittedAt,
            vendorLastUpdatedAt = EARLIER_VENDOR_UPDATED_AT,
            lastSyncedAt = EARLIER_LAST_SYNCED_AT,
        )

        val result = createOrUpdate(
            brandToken = brandToken,
            inboundShipment = FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(status = Status.AWAITING),
            lastSyncedAt = LAST_SYNCED_AT,
        )
        with(result) {
            assertThat(vendorFieldsWritten).isTrue()
            assertThat(this.inboundShipmentToken).isEqualTo(inboundShipmentToken)
        }
        assertStored(inboundShipmentToken) {
            assertThat(createdVia).isEqualTo(CreatedVia.BRAND_PORTAL)
            assertThat(submittedAt).isEqualTo(originalSubmittedAt)
            assertThat(status).isEqualTo(Status.AWAITING)
            assertThat(vendorLastUpdatedAt).isEqualTo(VENDOR_UPDATED_AT)
            assertThat(lastSyncedAt).isEqualTo(LAST_SYNCED_AT)
        }
    }

    @Test
    fun `brand mismatch skips all writes`() {
        val ownerBrandToken = Token.generate<BRAND>()
        val created = createOrUpdate(
            brandToken = ownerBrandToken,
            inboundShipment = FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(status = Status.AWAITING),
            lastSyncedAt = EARLIER_LAST_SYNCED_AT,
        )

        val mismatch = createOrUpdate(
            brandToken = Token.generate<BRAND>(),
            inboundShipment = FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(
                status = Status.ARRIVED,
                vendorLastUpdatedAt = LATER_VENDOR_UPDATED_AT,
            ),
            lastSyncedAt = LAST_SYNCED_AT,
        )
        with(mismatch) {
            assertThat(vendorFieldsWritten).isFalse()
            assertThat(inboundShipmentToken).isEqualTo(created.inboundShipmentToken)
        }
        assertThat(
            TestErrorAppender.removeMessagesContaining(
                "Skipping inbound shipment write because brand token does not match the existing row",
            ),
        ).isTrue()
        assertStored(created.inboundShipmentToken) {
            assertThat(brandToken).isEqualTo(ownerBrandToken)
            assertThat(status).isEqualTo(Status.AWAITING)
            assertThat(lastSyncedAt).isEqualTo(EARLIER_LAST_SYNCED_AT)
            assertThat(vendorLastUpdatedAt).isEqualTo(VENDOR_UPDATED_AT)
        }
    }

    @Test
    fun `factory-created unique-key row is updated on first vendor GET`() {
        val brandToken = Token.generate<BRAND>()
        val preInsertedToken = seedExisting(
            brandToken = brandToken,
            createdVia = CreatedVia.VENDOR_PORTAL,
            status = Status.DRAFT,
            packageType = PackageType.PALLET,
            packagingStrategy = PackagingStrategy.PACKAGING_STRATEGY_UNKNOWN,
        )

        val result = createOrUpdate(
            brandToken = brandToken,
            inboundShipment = FulfillmentInboundShipmentVendorResponseFactory.vendorInboundShipment(status = Status.AWAITING),
            lastSyncedAt = LAST_SYNCED_AT,
        )
        with(result) {
            assertThat(vendorFieldsWritten).isTrue()
            assertThat(inboundShipmentToken).isEqualTo(preInsertedToken)
        }
        assertStored(preInsertedToken) {
            assertThat(status).isEqualTo(Status.AWAITING)
            assertThat(vendorLastUpdatedAt).isEqualTo(VENDOR_UPDATED_AT)
            assertThat(lastSyncedAt).isEqualTo(LAST_SYNCED_AT)
            assertThat(submittedAt).isEqualTo(VENDOR_INSERTED_AT)
        }
    }

    private fun createOrUpdate(
        brandToken: Token<BRAND>,
        inboundShipment: FulfillmentInboundShipmentResponse,
        fulfillmentCenterToken: Token<FULFILLMENT_CENTER>? = null,
        lastSyncedAt: DateTime,
    ): FulfillmentInboundShipmentCreateOrUpdateResult =
        transactor.callPrimary { session ->
            fulfillmentInboundShipmentWriter.createOrUpdate(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                inboundShipment = inboundShipment,
                fulfillmentCenterToken = fulfillmentCenterToken,
                lastSyncedAt = lastSyncedAt,
            )
        }

    private fun seedExisting(
        brandToken: Token<BRAND>,
        createdVia: CreatedVia,
        status: Status,
        packageType: PackageType = PackageType.BOX,
        packagingStrategy: PackagingStrategy = PackagingStrategy.ONE_SKU_PER_CONTAINER,
        submittedAt: DateTime? = null,
        vendorLastUpdatedAt: DateTime? = null,
        lastSyncedAt: DateTime? = null,
    ): Token<FULFILLMENT_INBOUND_SHIPMENT> =
        transactor.callPrimary { session ->
            val dbInboundShipment = dbFulfillmentInboundShipmentFactory.create(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                status = status,
                packageType = packageType,
                packagingStrategy = packagingStrategy,
                createdVia = createdVia,
                vendorId = EXTERNAL_ID,
            )
            if (vendorLastUpdatedAt != null) {
                dbInboundShipment.setVendorFields(
                    status = status,
                    vendorStatus = VENDOR_STATUS,
                    packageType = packageType,
                    packagingStrategy = packagingStrategy,
                    expectedArrivalDate = EXPECTED_ARRIVAL_DATE,
                    purchaseOrderNumber = PURCHASE_ORDER_NUMBER,
                    boxLabelsUri = BOX_LABELS_URI,
                    submittedAt = submittedAt,
                    arrivedAt = null,
                    receivingStartedAt = null,
                    completedAt = null,
                    cancelledAt = null,
                    vendorLastUpdatedAt = vendorLastUpdatedAt,
                    fulfillmentCenterToken = null,
                )
            }
            if (lastSyncedAt != null) {
                dbInboundShipment.markLastSyncedAt(lastSyncedAt)
            }
            if (vendorLastUpdatedAt != null || lastSyncedAt != null) {
                session.update(dbInboundShipment)
            }
            dbInboundShipment.token
        }

    private fun assertStored(
        token: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        assertions: DbFulfillmentInboundShipment.() -> Unit,
    ) {
        transactor.callPrimaryReadOnly { session ->
            FulfillmentInboundShipmentQueries.findByToken(session, token).assertions()
        }
    }
}
