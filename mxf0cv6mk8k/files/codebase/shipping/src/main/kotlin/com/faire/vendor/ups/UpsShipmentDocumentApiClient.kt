package com.faire.vendor.ups

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.common.fromJsonSafe
import com.faire.core.env.Env
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.proto.shipping.ShipmentDocument
import com.faire.proto.shipping.ShipmentDocument.Type
import com.faire.proto.ups.FormsHistoryDocumentIDs
import com.faire.proto.ups.UpsErrorResponse
import com.faire.proto.ups.UpsPushDocumentsRequest
import com.faire.proto.ups.UpsPushDocumentsRequest.PushToImageRepositoryRequest
import com.faire.proto.ups.UpsUploadDocumentRequest
import com.faire.proto.ups.UpsUploadDocumentRequest.UploadRequest
import com.faire.proto.ups.UpsUploadDocumentRequest.UploadRequest.UserCreatedForm
import com.faire.secret_config_vars.SecretConfigVars
import com.faire.shipments.BrandShippingAddressUpsDapCarrierAccountQueries
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.documents.ShipmentDocumentApiClient
import com.faire.shipments.documents.ShipmentDocumentApiClient.UploadDocumentsResult
import com.faire.shipments.documents.ShipmentDocumentApiClient.UploadResult
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.vendor.ups.api.UpsDocumentsApiException
import com.faire.vendor.ups.api.UpsServiceAccount
import com.faire.vendor.ups.api.UpsServiceApi
import com.google.common.io.ByteStreams
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.apache.commons.codec.binary.Base64
import org.joda.time.DateTime
import retrofit2.Response

private val logger = Logger.getLogger(ProductArea.SHIPPING)

private const val SMALL_PACKAGE = "1"
private const val TEST_SHIPMENT_IDENTIFIER = "XXXXXXXXXXX"

/**
 * Client for UPS document related APIs.
 * Handles the required flow for uploading documents to UPS.
 */
@Singleton
internal class UpsShipmentDocumentApiClient @Inject constructor(
    private val serviceApis: Map<UpsServiceAccount, @JvmSuppressWildcards UpsServiceApi>,
    private val secretConfigVars: SecretConfigVars,
    private val gson: Gson,
    private val upsRequester: UpsRequester,
    private val env: Env,
    private val s3Client: S3Client,
    @CrdbDefaultCustom private val transactor: Transactor,
) : ShipmentDocumentApiClient {

    override fun uploadDocuments(
        shipmentDocuments: List<ShipmentDocument>,
        shipFromCountry: Country,
        trackingCodes: Set<String>,
        expectedShipDate: DateTime,
        shipmentTokens: List<Token<SHIPMENT>>,
    ): UploadDocumentsResult {
        val serviceAccount = getServiceAccountForDocuments(
            shipFromCountry = shipFromCountry,
            shipmentTokens = shipmentTokens,
        )
        val upsServiceApi = getServiceApi(serviceAccount)
        val accountNumber = getAccountNumber(serviceAccount, shipmentTokens)

        val documentsResults = shipmentDocuments.associateWith { shipmentDocument ->
            try {
                Result.success(
                    value = UploadResult(
                        id = uploadDocument(
                            upsServiceApi = upsServiceApi,
                            accountNumber = accountNumber,
                            shipmentDocument = shipmentDocument,
                        ),
                    ),
                )
            } catch (e: Exception) {
                logger.warn(e, "Shipment document upload failed")
                Result.failure(e)
            }
        }

        val documentIds = documentsResults
            .values
            .mapNotNull { it.getOrNull()?.id }

        val batchResults = trackingCodes.associateWith { trackingCode ->
            try {
                Result.success(
                    value = UploadResult(
                        id = pushDocuments(
                            upsServiceApi = upsServiceApi,
                            accountNumber = accountNumber,
                            documentIds = documentIds,
                            trackingCode = trackingCode,
                            expectedShipDate = expectedShipDate,
                        ),
                    ),
                )
            } catch (e: Exception) {
                logger.warn(e, "Shipment document upload failed")
                Result.failure(e)
            }
        }

        return UploadDocumentsResult(
            batchResults = batchResults,
            documentsResults = documentsResults,
        )
    }

    private fun uploadDocument(
        upsServiceApi: UpsServiceApi,
        accountNumber: String,
        shipmentDocument: ShipmentDocument,
    ): String {
        val userCreatedForm = createForm(shipmentDocument)
        val request = UpsUploadDocumentRequest(
            uploadRequest = UploadRequest(
                shipperNumber = accountNumber,
                userCreatedForm = userCreatedForm,
            ),
        )
        val response = upsRequester.doRequestWithBackoffRetry {
            upsServiceApi.uploadDocument(request)
        }
        val uploadResponse = response.body()?.uploadResponse ?: throw createUpsDocumentsApiException(response)
        return uploadResponse.formsHistoryDocumentID!!.documentID!!
    }

    private fun pushDocuments(
        upsServiceApi: UpsServiceApi,
        accountNumber: String,
        documentIds: List<String>,
        trackingCode: String,
        expectedShipDate: DateTime,
    ): String {
        require(documentIds.isNotEmpty()) {
            "UPS requires at least one valid document to be pushed."
        }

        val shipmentIdentifier = if (env.isProduction) {
            trackingCode
        } else {
            TEST_SHIPMENT_IDENTIFIER
        }

        val request = UpsPushDocumentsRequest(
            pushToImageRepositoryRequest = PushToImageRepositoryRequest(
                shipperNumber = accountNumber,
                formsHistoryDocumentID = FormsHistoryDocumentIDs(documentIds),
                shipmentIdentifier = shipmentIdentifier,
                shipmentType = SMALL_PACKAGE,
                shipmentDateAndTime = expectedShipDate.toString("yyyy-MM-dd-HH.mm.ss"),
                trackingNumber = trackingCode,
            ),
        )

        val response = upsRequester.doRequestWithBackoffRetry {
            upsServiceApi.pushDocuments(request)
        }
        val pushResponse = response.body() ?: throw createUpsDocumentsApiException(response)
        return pushResponse.pushToImageRepositoryResponse?.formsGroupID!!
    }

    private fun <T> createUpsDocumentsApiException(
        response: Response<T>,
    ): UpsDocumentsApiException {
        val errorBody = response.errorBody()?.string()
        val upsError = errorBody?.let { gson.fromJsonSafe<UpsErrorResponse>(it) }?.response
        val errorCode = upsError?.errors?.firstOrNull()?.code
        val errorMessage = upsError?.errors?.firstOrNull()?.message
        val errorType = UpsDocumentsApiException.ErrorType.fromErrorCode(errorCode)
        return UpsDocumentsApiException(
            errorType = errorType,
            errorCode = errorCode,
            message = errorMessage,
        )
    }

    private fun createForm(shipmentDocument: ShipmentDocument): UserCreatedForm {
        val fileContent = requireNotNull(
            shipmentDocument.filePath?.let { filePath ->
                s3Client.getDocument(filePath) { inputStream ->
                    Base64().encodeAsString(ByteStreams.toByteArray(inputStream))
                }
            },
        ) {
            "File content not found for ${shipmentDocument.token}"
        }

        return UserCreatedForm(
            userCreatedFormFileName = shipmentDocument.fileName,
            userCreatedFormFile = fileContent,
            userCreatedFormFileFormat = shipmentDocument.fileExtension?.toString()?.lowercase(),
            userCreatedFormDocumentType = shipmentDocument.type?.toApiString(),
        )
    }

    private fun getAccountNumber(
        serviceAccount: UpsServiceAccount,
        shipmentTokens: List<Token<SHIPMENT>>,
    ): String {
        val upsDapCarrierAccountNumber = if (serviceAccount == UpsServiceAccount.UPS_DAP_MASTER) {
            transactor.callReplicaReadOnly { session ->
                BrandShippingAddressUpsDapCarrierAccountQueries.findByShipmentTokens(session, shipmentTokens)?.accountNumber
            }
        } else {
            null
        }
        if (upsDapCarrierAccountNumber != null) {
            return upsDapCarrierAccountNumber
        }

        return secretConfigVars.getSecretWithFallback(
            serviceAccount.accountNumber,
            serviceAccount.fallbackAccountNumber,
        ).unsafelyDecode()
    }

    private fun getServiceAccountForDocuments(
        shipFromCountry: Country,
        shipmentTokens: List<Token<SHIPMENT>>,
    ): UpsServiceAccount {
        if (hasUpsDapShipment(shipmentTokens)) {
            return UpsServiceAccount.UPS_DAP_MASTER
        }

        return UpsServiceAccount.getServiceAccountForCountry(country = shipFromCountry)
    }

    private fun hasUpsDapShipment(shipmentTokens: List<Token<SHIPMENT>>): Boolean {
        if (shipmentTokens.isEmpty()) {
            return false
        }

        return transactor.callReplicaReadOnly { session ->
            ShippingShipmentQueries.findByTokens(session, shipmentTokens)
                .any { shipment -> shipment.provider == ShipmentCarrier.UPS_DAP }
        }
    }

    private fun getServiceApi(serviceAccount: UpsServiceAccount): UpsServiceApi {
        return requireNotNull(serviceApis[serviceAccount]) {
            "UPS Service API not found for service account ${serviceAccount.name}"
        }
    }

    private fun Type.toApiString(): String? {
        return when (this) {
            Type.CERTIFICATE_OF_COMPLIANCE, Type.EXPORT_ACCOMPANYING_DOCUMENT -> "004"
            Type.CERTIFICATE_OF_ORIGIN -> "003"
            Type.CUSTOMS_DECLARATION -> "013"
            Type.SHIPPERS_LETTER_OF_INSTRUCTION -> "012"
            Type.OTHER_DOCUMENT -> "008"
            Type.TYPE_UNKNOWN -> null
        }
    }
}
