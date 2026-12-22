package com.faire.shipping.documents

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT_DOCUMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.vendor.amazon.s3.FakeAmazonS3
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.persistence.Transactor
import com.faire.proto.shipping.ShipmentDocument
import com.faire.shipments.DbShipmentDocument
import com.faire.shipments.DbShipmentDocumentBatch
import com.faire.shipments.ShipmentDocumentQueries
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingBrandOrderSeeder
import com.faire.shipping.backend_views.ShippingRetailerSeeder
import jakarta.inject.Inject
import jakarta.inject.Named
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val INVARIANT_KEYS = listOf("not_in_scope", "not_explicit", "config_mismatch", "mismatch")
    .map { check -> "migrating_entity_write_validator.$check.DbShipmentDocument" }

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class DeleteShipmentDocumentsJobHandlerTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject private lateinit var handler: DeleteShipmentDocumentsJobHandler
    @Inject private lateinit var transactor: Transactor
    @Inject private lateinit var s3Client: S3Client
    @Inject private lateinit var amazonS3: FakeAmazonS3
    @Inject private lateinit var shippingBrandOrderSeeder: ShippingBrandOrderSeeder
    @Inject private lateinit var shippingRetailerSeeder: ShippingRetailerSeeder
    @Inject private lateinit var shipmentDocumentBatchFactory: DbShipmentDocumentBatch.Factory
    @Inject private lateinit var shipmentDocumentFactory: DbShipmentDocument.Factory
    @Inject private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    @field:Named("documents-bucket-name")
    private lateinit var documentsBucketName: String

    @Test
    fun `deletes every document from S3 and marks it deleted`() {
        val documentA = createStoredDocument()
        val documentB = createStoredDocument()

        handle(DeleteShipmentDocumentsJob(listOf(documentA, documentB)))

        for (document in listOf(documentA, documentB)) {
            assertThat(isDeleted(document)).isTrue()
            assertThat(s3Client.getDocumentSize(filePathOf(document))).isNull()
        }
    }

    @Test
    fun `leaves a document undeleted when its S3 deletion fails`() {
        val failingDocument = createStoredDocument()
        val deletedDocument = createStoredDocument()
        amazonS3.throwOnDeleteObject(documentsBucketName, filePathOf(failingDocument))

        handle(DeleteShipmentDocumentsJob(listOf(failingDocument, deletedDocument)))

        assertThat(isDeleted(failingDocument)).isFalse()
        assertThat(s3Client.getDocumentSize(filePathOf(failingDocument))).isNotNull()
        assertThat(isDeleted(deletedDocument)).isTrue()
        assertThat(s3Client.getDocumentSize(filePathOf(deletedDocument))).isNull()
        assertThat(TestErrorAppender.takeLastMessageContaining("Failed to delete file")).isNotNull()
    }

    private fun handle(job: DeleteShipmentDocumentsJob) {
        actionScopedRequestInformationProvider.enteringActionScope {
            handler.handle(job)
        }
    }

    private fun createStoredDocument(): Token<SHIPMENT_DOCUMENT> {
        val brandOrderToken = shippingBrandOrderSeeder.create(
            retailerToken = shippingRetailerSeeder.create(),
            brandToken = Token.generate(),
        )
        val (documentToken, filePath) = transactor.callPrimary { session ->
            val batch = shipmentDocumentBatchFactory.create(session, brandOrderToken)
            val filePath = "shipments/${brandOrderToken.id}/${batch.token.id}/document.pdf"
            val document = shipmentDocumentFactory.create(
                session = session,
                dbShipmentDocumentBatch = batch,
                type = ShipmentDocument.Type.CERTIFICATE_OF_ORIGIN,
                fileName = "certificate_of_origin.pdf",
                filePath = filePath,
                fileExtension = ShipmentDocument.Extension.PDF,
            )
            document.token to filePath
        }
        s3Client.putDocument(filePath, "document content")
        return documentToken
    }

    private fun filePathOf(shipmentDocumentToken: Token<SHIPMENT_DOCUMENT>): String {
        return transactor.callReplicaReadOnly { session ->
            ShipmentDocumentQueries.findByToken(session, shipmentDocumentToken).filePath!!
        }
    }

    private fun isDeleted(shipmentDocumentToken: Token<SHIPMENT_DOCUMENT>): Boolean {
        return transactor.callReplicaReadOnly { session ->
            ShipmentDocumentQueries.findByToken(session, shipmentDocumentToken).isDeleted
        }
    }
}
