package com.faire.vendor.dhl

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.fromJsonSafe
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.proto.dhl.DhlAccount
import com.faire.proto.dhl.DhlErrorResponse
import com.faire.proto.dhl.DhlUploadImageRequest
import com.faire.proto.shipping.ShipmentDocument
import com.faire.secret_config_vars.SecretConfigVars
import com.faire.shipments.documents.ShipmentDocumentApiClient
import com.faire.shipments.documents.ShipmentDocumentApiClient.UploadDocumentsResult
import com.faire.shipments.documents.ShipmentDocumentApiClient.UploadResult
import com.faire.vendor.dhl.api.DhlApiException
import com.faire.vendor.dhl.api.DhlServiceAccount
import com.faire.vendor.dhl.api.DhlServiceApi
import com.google.common.io.ByteStreams
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.apache.commons.codec.binary.Base64
import org.joda.time.DateTime
import retrofit2.Response

private const val DHL_EXPRESS_ACCOUNT_TYPE = "shipper"

private const val DOCUMENT_TYPE_AIR_WAYBILL_AND_WAYBILL_DOCUMENT = "AWB"
private const val DOCUMENT_TYPE_CERTIFICATE_OF_ORIGIN = "COO"
private const val DOCUMENT_TYPE_CUSTOM_DECLARATION = "DCL"
private val logger = Logger.getLogger(ProductArea.SHIPPING)

/**
 * Client for DHL document related APIs.
 */
@Singleton
internal class DhlShipmentDocumentApiClient @Inject constructor(
    private val serviceApis: Map<DhlServiceAccount, @JvmSuppressWildcards DhlServiceApi>,
    private val gson: Gson,
    private val secretConfigVars: SecretConfigVars,
    private val s3Client: S3Client,
) : ShipmentDocumentApiClient {

    override fun uploadDocuments(
        shipmentDocuments: List<ShipmentDocument>,
        shipFromCountry: Country,
        trackingCodes: Set<String>,
        expectedShipDate: DateTime,
        shipmentTokens: List<Token<SHIPMENT>>,
    ): UploadDocumentsResult {
        val serviceAccount = DhlServiceAccount.getServiceAccountForCountry(shipFromCountry)
        val dhlServiceApi = requireNotNull(serviceApis[serviceAccount]) {
            "DHL service not found for country: ${shipFromCountry.iso3166alpha3.name}"
        }

        val accountNumber = if (serviceAccount.fallbackAccountNumber != null) {
            secretConfigVars.getSecretWithFallback(serviceAccount.accountNumber, serviceAccount.fallbackAccountNumber)
        } else {
            secretConfigVars.getSecretOrThrow(serviceAccount.accountNumber)
        }.unsafelyDecode()

        val accounts = listOf(
            DhlAccount(
                typeCode = DHL_EXPRESS_ACCOUNT_TYPE,
                number = accountNumber,
            ),
        )
        val documentImages = shipmentDocuments.map { createDocumentImage(it) }
        val productCode = getProductCode(
            dhlServiceApi = dhlServiceApi,
            trackingCode = trackingCodes.first(),
        )

        val batchResults = trackingCodes.associateWith { trackingCode ->
            try {
                uploadDocumentsToCarrier(
                    dhlServiceApi = dhlServiceApi,
                    accounts = accounts,
                    documentImages = documentImages,
                    trackingCode = trackingCode,
                    expectedShipDate = expectedShipDate,
                    productCode = productCode,
                )
                Result.success(
                    value = UploadResult(id = null),
                )
            } catch (e: Exception) {
                logger.warn(e, "Shipment document upload failed")
                Result.failure(e)
            }
        }

        val documentsResults = shipmentDocuments.associateWith {
            Result.success(
                value = UploadResult(id = null),
            )
        }

        return UploadDocumentsResult(
            batchResults = batchResults,
            documentsResults = documentsResults,
        )
    }

    private fun uploadDocumentsToCarrier(
        dhlServiceApi: DhlServiceApi,
        accounts: List<DhlAccount>,
        documentImages: List<DhlUploadImageRequest.DocumentImage>,
        trackingCode: String,
        expectedShipDate: DateTime,
        productCode: String,
    ) {
        val request = DhlUploadImageRequest(
            originalPlannedShippingDate = expectedShipDate.toString("YYYY-MM-dd"),
            accounts = accounts,
            productCode = productCode,
            documentImages = documentImages,
        )

        val response = dhlServiceApi.uploadImage(
            shipmentTrackingNumber = trackingCode,
            request = request,
        ).execute()

        if (!response.isSuccessful) {
            val exception = createDhlShipmentDocumentException(response)
            throw exception
        }
        // Success uploadImage endpoint does not return a body only status 200
    }

    private fun getProductCode(
        dhlServiceApi: DhlServiceApi,
        trackingCode: String,
    ): String {
        val response = dhlServiceApi.trackShipment(trackingCode).execute()
        return response.body()?.shipments?.firstOrNull()?.productCode ?: "P"
    }

    private fun <T> createDhlShipmentDocumentException(
        response: Response<T>,
    ): DhlApiException {
        logger.warn(message = "Exception occurred for document upload with DHL: $response")

        val errorBody = response.errorBody()?.string()
        val errorResponse = errorBody?.let { gson.fromJsonSafe<DhlErrorResponse>(it) }
        return DhlApiException.fromDhlErrorResponse(errorResponse)
    }

    private fun createDocumentImage(shipmentDocument: ShipmentDocument): DhlUploadImageRequest.DocumentImage {
        val fileContent = requireNotNull(
            shipmentDocument.filePath?.let { filePath ->
                s3Client.getDocument(filePath) { inputStream ->
                    Base64().encodeAsString(ByteStreams.toByteArray(inputStream))
                }
            },
        ) {
            "File content not found for ${shipmentDocument.token}"
        }

        return DhlUploadImageRequest.DocumentImage(
            typeCode = shipmentDocument.type?.toApiString(),
            imageFormat = shipmentDocument.fileExtension?.toApiString(),
            content = fileContent,
        )
    }

    private fun ShipmentDocument.Type.toApiString(): String? {
        return when (this) {
            ShipmentDocument.Type.CERTIFICATE_OF_COMPLIANCE,
            ShipmentDocument.Type.EXPORT_ACCOMPANYING_DOCUMENT,
            -> DOCUMENT_TYPE_AIR_WAYBILL_AND_WAYBILL_DOCUMENT
            ShipmentDocument.Type.CERTIFICATE_OF_ORIGIN,
            -> DOCUMENT_TYPE_CERTIFICATE_OF_ORIGIN
            ShipmentDocument.Type.CUSTOMS_DECLARATION,
            ShipmentDocument.Type.SHIPPERS_LETTER_OF_INSTRUCTION,
            ShipmentDocument.Type.OTHER_DOCUMENT,
            -> DOCUMENT_TYPE_CUSTOM_DECLARATION
            ShipmentDocument.Type.TYPE_UNKNOWN -> null
        }
    }

    private fun ShipmentDocument.Extension.toApiString(): String? {
        return when (this) {
            ShipmentDocument.Extension.JPG -> "JPEG"
            ShipmentDocument.Extension.PDF -> "PDF"
            ShipmentDocument.Extension.PNG -> "PNG"
            ShipmentDocument.Extension.EXTENSION_UNKNOWN -> null
        }
    }
}
