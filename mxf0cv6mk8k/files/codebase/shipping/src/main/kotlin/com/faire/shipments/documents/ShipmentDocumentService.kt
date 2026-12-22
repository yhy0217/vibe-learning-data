package com.faire.shipments.documents

import com.faire.address.Country
import com.faire.common.SecureRandomString
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.TokenType.SHIPMENT_DOCUMENT
import com.faire.common.TokenType.SHIPMENT_DOCUMENT_BATCH
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.easypost.EasyPostForm
import com.faire.proto.shipping.ShipmentDocument
import com.faire.proto.shipping.ShipmentDocumentBatch
import com.faire.shipments.DbShipmentDocumentBatch
import com.faire.shipments.DbShipmentDocumentUpload
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShipmentDocumentBatchQueries
import com.faire.shipments.ShipmentDocumentQueries
import com.faire.shipments.backend_views.ShippingBrandOrderViewQueries
import com.faire.shipments.documents.ShipmentDocumentApiClient.UploadDocumentsResult
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.vendor.dhl.api.DhlApiException
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import java.io.InputStream

private val logger = Logger.getLogger(ProductArea.SHIPPING)

private const val BUCKET_PATH_PREFIX = "shipments"
private const val MAX_SHIPMENT_DOCUMENT_UPLOAD_ERROR_MESSAGE_LENGTH = 256

@Singleton
internal class ShipmentDocumentService @Inject constructor(
    private val shipmentDocumentApiClients: Map<ShipmentCarrier, @JvmSuppressWildcards ShipmentDocumentApiClient>,
    private val dbShipmentDocumentBatchFactory: DbShipmentDocumentBatch.Factory,
    private val dbShipmentDocumentUploadFactory: DbShipmentDocumentUpload.Factory,
    private val clock: Clock,
    private val jobPublisher: JobPublisher,
    private val s3Client: S3Client,
    @CrdbDefaultCustom private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
) {
    fun uploadDocuments(
        carrier: ShipmentCarrier,
        shipmentDocumentBatchToken: Token<SHIPMENT_DOCUMENT_BATCH>,
        shipmentDocumentUploadMetaData: ShipmentDocumentUploadMetaData,
    ): List<Long> {
        val apiClient = requireNotNull(shipmentDocumentApiClients[carrier]) {
            "Couldn't find API for $carrier"
        }

        val uploadDataWithTracking = transactor.callReplicaReadOnly { session ->
            val dbShipmentDocumentBatch = ShipmentDocumentBatchQueries
                .findByToken(
                    session = session,
                    token = shipmentDocumentBatchToken,
                )

            if (dbShipmentDocumentBatch.canceledAt != null) {
                logger.warn("Shipment document batch $shipmentDocumentBatchToken is canceled")
                return@callReplicaReadOnly null
            }

            val brandOrderToken = shipmentDocumentUploadMetaData.brandOrderToken
            if (brandOrderToken != null && dbShipmentDocumentBatch.brandOrderToken != brandOrderToken) {
                logger.warn(
                    "Shipment document batch does not belong to the brand order",
                    CustomLogDetails.metadata(
                        "shipmentDocumentBatchToken" to shipmentDocumentBatchToken.id,
                        "batchBrandOrderToken" to dbShipmentDocumentBatch.brandOrderToken.id,
                        "brandOrderToken" to brandOrderToken.id,
                    ),
                )
                return@callReplicaReadOnly null
            }

            val shipmentTokensWithEasyPostTracking = shipmentDocumentUploadMetaData.shipmentTokens
                .toShipmentDocumentUploadDataWithTracking(session)

            val shipmentDocuments = ShipmentDocumentQueries
                .findByBatchToken(
                    session = session,
                    shipmentDocumentBatchToken = shipmentDocumentBatchToken,
                    isDeleted = false,
                ).map { wireAdapter.toWire(it) }

            ShipmentDocumentUploadDataWithTracking(
                shipmentTokensWithEasyPostTracking = shipmentTokensWithEasyPostTracking,
                shipmentDocuments = shipmentDocuments,
                shipFromCountry = shipmentDocumentUploadMetaData.shipFromCountry,
                expectedShipDate = shipmentDocumentUploadMetaData.expectedShipDate,
            )
        } ?: return listOf()

        val trackingCodes = uploadDataWithTracking.shipmentTokensWithEasyPostTracking.mapNotNullToSet { it.trackingCode }

        val commercialInvoiceWasSubmittedElectronically = uploadDataWithTracking.shipmentTokensWithEasyPostTracking
            .asSequence()
            .flatMap { it.easyPostForms }
            .find { it.form_type == COMMERCIAL_INVOICE_FORM_TYPE }
            ?.submitted_electronically
            ?: false

        val uploadDocumentsResult = if (!commercialInvoiceWasSubmittedElectronically) {
            getNotEligibleFailure(
                trackingCodes = trackingCodes,
                shipmentDocuments = uploadDataWithTracking.shipmentDocuments,
            )
        } else {
            apiClient.uploadDocuments(
                shipmentDocuments = uploadDataWithTracking.shipmentDocuments,
                shipFromCountry = uploadDataWithTracking.shipFromCountry,
                trackingCodes = trackingCodes,
                expectedShipDate = uploadDataWithTracking.expectedShipDate,
                shipmentTokens = uploadDataWithTracking.shipmentTokensWithEasyPostTracking.map { it.shipmentToken },
            )
        }

        return saveDbShipmentDocumentUpload(uploadDataWithTracking.shipmentTokensWithEasyPostTracking, uploadDocumentsResult)
            .map { it.id }
    }

    fun uploadDocumentsToS3(
        brandOrderToken: Token<BRAND_ORDER>,
        documents: List<Document>,
    ): ShipmentDocumentBatch {
        val (dbShipmentDocumentBatch, brandToken) = transactor.callPrimary { session ->
            val brandToken = ShippingBrandOrderViewQueries.findByToken(session, brandOrderToken).brandToken
            dbShipmentDocumentBatchFactory.create(session, brandOrderToken) to brandToken
        }

        for (doc in documents) {
            val fileExtension = doc.fileName.getExtension()
            val newFileName = "${doc.type.name}_${SecureRandomString.random(8)}.${fileExtension.name}".lowercase()

            val filePath = createFilePath(
                brandOrderToken = brandOrderToken,
                shipmentDocumentBatchToken = dbShipmentDocumentBatch.token,
                fileName = newFileName,
            )
            s3Client.putDocument(
                fileName = filePath,
                inputStream = doc.inputStream,
            )
            jobPublisher.publish(
                ShipmentDocumentCreateJob(
                    shipmentDocumentBatchToken = dbShipmentDocumentBatch.token,
                    type = doc.type,
                    fileName = newFileName,
                    filePath = filePath,
                    fileExtension = fileExtension,
                    brandToken = brandToken,
                ),
            )
        }

        return wireAdapter.toWire(dbShipmentDocumentBatch)
    }

    fun getDocuments(shipmentDocumentBatchToken: Token<SHIPMENT_DOCUMENT_BATCH>): List<ShipmentDocument> {
        return transactor.callReplicaReadOnly { session ->
            ShipmentDocumentQueries.findByBatchToken(
                session = session,
                shipmentDocumentBatchToken = shipmentDocumentBatchToken,
                isDeleted = false,
            ).map { dbShipmentDocument ->
                wireAdapter.toWire(dbShipmentDocument)
            }
        }
    }

    fun getDocumentsForBrandOrder(brandOrderToken: Token<BRAND_ORDER>): List<ShipmentDocument> {
        return transactor.callReplicaReadOnly { session ->
            ShipmentDocumentQueries.findByBrandOrderToken(
                session = session,
                brandOrderToken = brandOrderToken,
                isDeleted = false,
            ).map { dbShipmentDocument ->
                wireAdapter.toWire(dbShipmentDocument)
            }
        }
    }

    fun cancelBatchesForBrandOrder(session: WriteSession, brandOrderToken: Token<BRAND_ORDER>) {
        val dbShipmentDocumentBatches = ShipmentDocumentBatchQueries
            .findNonCanceledByBrandOrderToken(session, brandOrderToken)
        for (dbShipmentDocumentBatch in dbShipmentDocumentBatches) {
            dbShipmentDocumentBatch.canceledAt = clock.currentDateTime()
            session.update(dbShipmentDocumentBatch)
        }
    }

    private fun saveDbShipmentDocumentUpload(
        shipments: List<ShipmentWithEasyPostTracking>,
        uploadDocumentsResult: UploadDocumentsResult,
    ): List<Id<DbShipmentDocumentUpload>> {
        return transactor.callPrimary { session ->
            val dbShipments = ShippingShipmentQueries.findByTokens(session, shipments.map { it.shipmentToken })
            val shipmentDocumentTokens = uploadDocumentsResult.documentsResults.keys.map { shipmentDocument ->
                shipmentDocument.token!!.toToken<SHIPMENT_DOCUMENT>()
            }
            val dbShipmentDocumentsByToken = ShipmentDocumentQueries
                .findAllByTokens(session, shipmentDocumentTokens)
                .associateBy { dbShipmentDocument -> dbShipmentDocument.token }

            uploadDocumentsResult.batchResults.flatMap { (trackingCode, batchResult) ->
                val dbShipment = dbShipments.firstOrNull { it.trackingCode == trackingCode }
                val vendorBatchId = batchResult.getOrNull()?.id
                val batchErrorMessage = getResultErrorMessage(batchResult)

                uploadDocumentsResult.documentsResults.map { (shipmentDocument, result) ->
                    val shipmentDocumentToken = shipmentDocument.token!!.toToken<SHIPMENT_DOCUMENT>()
                    val dbShipmentDocument = dbShipmentDocumentsByToken.getValue(shipmentDocumentToken)
                    val vendorDocumentId = result.getOrNull()?.id
                    val errorMessage = getResultErrorMessage(result) ?: batchErrorMessage
                    val dbShipmentDocumentUpload = dbShipmentDocumentUploadFactory.create(
                        session = session,
                        dbShipment = dbShipment,
                        dbShipmentDocument = dbShipmentDocument,
                        vendorBatchId = vendorBatchId,
                        vendorDocumentId = vendorDocumentId,
                        wasSuccessful = batchResult.isSuccess && result.isSuccess,
                        errorMessage = errorMessage,
                    )
                    dbShipmentDocumentUpload.id
                }
            }
        }
    }

    private fun getResultErrorMessage(result: Result<ShipmentDocumentApiClient.UploadResult>): String? {
        return result.exceptionOrNull()?.let { exception ->
            when (exception) {
                is DhlApiException -> exception.detail
                else -> exception.message
            }?.take(MAX_SHIPMENT_DOCUMENT_UPLOAD_ERROR_MESSAGE_LENGTH)
        }
    }

    private fun createFilePath(
        brandOrderToken: Token<BRAND_ORDER>,
        shipmentDocumentBatchToken: Token<SHIPMENT_DOCUMENT_BATCH>,
        fileName: String,
    ): String {
        return "$BUCKET_PATH_PREFIX/${brandOrderToken.id}/${shipmentDocumentBatchToken.id}/$fileName"
    }

    private fun getNotEligibleFailure(
        trackingCodes: Set<String>,
        shipmentDocuments: List<ShipmentDocument>,
    ): UploadDocumentsResult {
        return UploadDocumentsResult(
            batchResults = trackingCodes.associateWith {
                Result.failure(Exception(NOT_ELIGIBLE_FAILURE_MESSAGE))
            },
            documentsResults = shipmentDocuments.associateWith {
                Result.failure(Exception(NOT_ELIGIBLE_FAILURE_MESSAGE))
            },
        )
    }

    private fun String.getExtension(): ShipmentDocument.Extension {
        return when (this.substringAfterLast('.').lowercase()) {
            "pdf" -> ShipmentDocument.Extension.PDF
            "jpg", "jpeg" -> ShipmentDocument.Extension.JPG
            "png" -> ShipmentDocument.Extension.PNG
            else -> ShipmentDocument.Extension.EXTENSION_UNKNOWN
        }
    }

    private data class ShipmentDocumentUploadDataWithTracking(
        val shipmentTokensWithEasyPostTracking: List<ShipmentWithEasyPostTracking>,
        var shipmentDocuments: List<ShipmentDocument>,
        val shipFromCountry: Country,
        val expectedShipDate: DateTime,
    )

    private data class ShipmentWithEasyPostTracking(
        val shipmentToken: Token<SHIPMENT>,
        val trackingCode: String?,
        val easyPostForms: List<EasyPostForm>,
    )

    private fun List<Token<SHIPMENT>>.toShipmentDocumentUploadDataWithTracking(session: ReadSession): List<ShipmentWithEasyPostTracking> {
        return ShippingShipmentQueries.findByTokens(session, this).map { dbShipment ->
            ShipmentWithEasyPostTracking(
                shipmentToken = dbShipment.token,
                trackingCode = dbShipment.trackingCode,
                easyPostForms = dbShipment.easyPostShipment?.getEasyPostForms() ?: listOf(),
            )
        }
    }

    data class Document(
        val inputStream: InputStream,
        val type: ShipmentDocument.Type,
        val fileName: String,
    )

    data class ShipmentDocumentUploadMetaData(
        val shipmentTokens: List<Token<SHIPMENT>>,
        val shipFromCountry: Country,
        val expectedShipDate: DateTime,
        val brandOrderToken: Token<BRAND_ORDER>? = null,
    )

    companion object {
        const val COMMERCIAL_INVOICE_FORM_TYPE = "commercial_invoice"
        const val DHL_EXPRESS_UPLOAD_DELAY_MINUTES = 10
        const val NOT_ELIGIBLE_FAILURE_MESSAGE = "Shipment not eligible to have documents uploaded"

        fun carrierDocumentUploadDelayMinutes(carrier: ShipmentCarrier): Int =
            if (carrier == ShipmentCarrier.DHL_EXPRESS) {
                DHL_EXPRESS_UPLOAD_DELAY_MINUTES
            } else {
                0
            }
    }
}
