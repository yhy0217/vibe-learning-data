package com.faire.shipping.documents

import com.amazonaws.services.s3.model.AmazonS3Exception
import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT_DOCUMENT
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.shipments.ShipmentDocumentQueries
import com.faire.shipping.persistence.ShipmentDocumentOwnerRouter
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * This job receives lists of shipment document tokens and marks those documents as deleted.
 * This is done in conjunction with MarkShipmentDocumentsDeletedJob for chunking purposes.
 */
private val logger = Logger.getLogger(ProductArea.SHIPPING)

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class DeleteShipmentDocumentsJobHandler @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val s3Client: S3Client,
    private val shipmentDocumentOwnerRouter: ShipmentDocumentOwnerRouter,
) : JobHandler<DeleteShipmentDocumentsJob> {
    override fun handle(job: DeleteShipmentDocumentsJob): JobRun {
        shipmentDocumentOwnerRouter.forEachShipmentDocumentOwnerBucket(
            job.shipmentDocumentTokens,
            { it },
        ) { bucketTokens ->
            deleteShipmentDocuments(bucketTokens)
        }
        return JobRun.done()
    }

    private fun deleteShipmentDocuments(shipmentDocumentTokens: List<Token<SHIPMENT_DOCUMENT>>) {
        val shipmentDocumentPathMap = transactor.callPrimaryReadOnly { session ->
            ShipmentDocumentQueries.findByTokens(session, shipmentDocumentTokens)
                .associate { it.token to it.filePath!! }
        }

        val documentDeletionResults = shipmentDocumentPathMap.entries.map { (token, filePath) ->
            try {
                s3Client.deleteDocument(filePath)
                Result.success(token)
            } catch (e: AmazonS3Exception) {
                Result.failure(e)
            }
        }
        val failureMessages = documentDeletionResults.mapNotNull { it.exceptionOrNull()?.message }
        logger.warn("Some shipment documents could not be deleted from S3. Exception messages: $failureMessages")

        transactor.callPrimary { session ->
            val tokensToMarkDeleted = documentDeletionResults.mapNotNull { it.getOrNull() }
            val dbShipmentDocuments = ShipmentDocumentQueries.findByTokens(session, tokensToMarkDeleted)
            for (dbShipmentDocument in dbShipmentDocuments) {
                dbShipmentDocument.isDeleted = true
                session.save(dbShipmentDocument)
            }
        }
    }
}
