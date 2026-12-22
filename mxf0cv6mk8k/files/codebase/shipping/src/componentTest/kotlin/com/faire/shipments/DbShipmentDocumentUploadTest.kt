package com.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.TokenType.SHIPMENT_DOCUMENT
import com.faire.common.TokenType.SHIPMENT_DOCUMENT_BATCH
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.Transactor
import com.faire.persistence.inject.EntitiesModule
import com.faire.proto.shipping.ShipmentDocument
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipments.backend_views.DbMigratingShippingAddressView
import com.faire.shipments.backend_views.DbMigratingShippingAddressViewById
import com.faire.shipments.backend_views.DbMigratingShippingBrandViewById
import com.faire.shipments.backend_views.DbMonolithReplicatedShipment
import com.faire.shipments.backend_views.DbShippingRetailerViewById
import com.faire.shipping.persistence.entities.DbEasyPostShipment
import com.faire.shipping.persistence.entities.DbShipmentTracker
import com.faire.shipping.persistence.entities.DbShippingPhysicalMeasurements
import com.faire.shipping.persistence.entities.DbShippingShipment
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.SHIPPING)
internal class DbShipmentDocumentUploadTest {
    @get:Rule
    val rule = FaireCockroachDbPersistenceTestRule.Builder()
        .withMigrationResourcePath(SHIPPING_CRDB_MIGRATION_PATH)
        .extraModules(
            EntitiesModule(
                DbEasyPostShipment::class,
                DbMigratingShippingAddressView::class,
                DbMigratingShippingAddressViewById::class,
                DbMigratingShippingBrandViewById::class,
                DbMonolithReplicatedShipment::class,
                DbScheduledPickup::class,
                DbScheduledPickupShipment::class,
                DbShipmentDocument::class,
                DbShipmentDocumentBatch::class,
                DbShipmentDocumentUpload::class,
                DbShippingPhysicalMeasurements::class,
                DbShippingRetailerViewById::class,
                DbShippingShipment::class,
                DbShipmentTracker::class,
            ),
            ShippingCrdbSchemaSuppressionsModule,
        )
        .build()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shipmentFactory: DbShippingShipment.Factory

    @Inject
    private lateinit var dbShipmentDocumentFactory: DbShipmentDocument.Factory

    @Inject
    private lateinit var dbShipmentDocumentBatchFactory: DbShipmentDocumentBatch.Factory

    @Inject
    private lateinit var dbShipmentDocumentUploadFactory: DbShipmentDocumentUpload.Factory

    @Test
    fun `should be able to create a DbShipmentDocumentUpload entity with a DbShipmentDocument reference`() {
        val brandOrderToken = Token.generate<BRAND_ORDER>()
        val brandToken = Token.generate<BRAND>()
        val vendorBatchId = "batch id"
        val vendorDocumentId = "doc id"
        val errorMessage = "error message"

        val created = transactor.callPrimary { session ->
            val dbShipment = shipmentFactory.create(
                session = session,
                brandOwnerToken = brandToken,
            )
            val dbShipmentDocumentBatch = dbShipmentDocumentBatchFactory.create(
                session = session,
                brandOrderToken = brandOrderToken,
            )
            val dbShipmentDocument = dbShipmentDocumentFactory.create(
                session = session,
                dbShipmentDocumentBatch = dbShipmentDocumentBatch,
                type = ShipmentDocument.Type.TYPE_UNKNOWN,
                fileName = "",
                filePath = "",
                fileExtension = ShipmentDocument.Extension.PDF,
            )
            repeat(2) {
                dbShipmentDocumentUploadFactory.create(
                    session = session,
                    dbShipment = dbShipment,
                    dbShipmentDocument = dbShipmentDocument,
                    vendorBatchId = vendorBatchId,
                    vendorDocumentId = vendorDocumentId,
                    wasSuccessful = false,
                    errorMessage = errorMessage,
                )
            }
            CreatedDocumentUploads(
                batchToken = dbShipmentDocumentBatch.token,
                shipmentDocumentToken = dbShipmentDocument.token,
                shipmentToken = dbShipment.token,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbShipmentDocumentUploads = ShipmentDocumentUploadQueries.findByBatchToken(
                session = session,
                shipmentDocumentBatchToken = created.batchToken,
            )
            assertThat(dbShipmentDocumentUploads).hasSize(2)
            for (dbShipmentDocumentUpload in dbShipmentDocumentUploads) {
                with(dbShipmentDocumentUpload) {
                    assertThat(shipment!!.token).isEqualTo(created.shipmentToken)
                    assertThat(shipmentDocument.token).isEqualTo(created.shipmentDocumentToken)
                    assertThat(this.vendorDocumentId).isEqualTo(vendorDocumentId)
                    assertThat(this.vendorBatchId).isEqualTo(vendorBatchId)
                    assertThat(wasSuccessful).isFalse()
                    assertThat(this.errorMessage).isEqualTo(errorMessage)
                }
            }
        }
    }
}

private data class CreatedDocumentUploads(
    val batchToken: Token<SHIPMENT_DOCUMENT_BATCH>,
    val shipmentDocumentToken: Token<SHIPMENT_DOCUMENT>,
    val shipmentToken: Token<SHIPMENT>,
)
