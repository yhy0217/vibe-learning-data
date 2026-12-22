package com.faire.shipping.documents.actions

import com.faire.api.ApiException.Companion.badRequest
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.fromJson
import com.faire.common.toToken
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.proto.shipping.ShipmentDocument
import com.faire.proto.shipping.UploadShipmentDocumentBatchRequest
import com.faire.proto.shipping.UploadShipmentDocumentBatchResponse
import com.faire.shipments.documents.ShipmentDocumentService
import com.faire.shipping.authorization.ShippingOwnershipVerifier
import com.faire.shipping.persistence.BrandOrderOwnerRouter
import com.faire.testing.OpenForTesting
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import okhttp3.MultipartReader
import okio.Buffer

private val logger = Logger.getLogger(ProductArea.SHIPPING)

private const val CONTENT_DISPOSITION_HEADER = "Content-Disposition"
private const val PARAMS_FIELD_NAME = "params"
private const val FILES_FIELD_NAME = "files"

private val FIELD_NAME_REGEX = """name="([^"]+)"""".toRegex()
private val FILE_NAME_REGEX = """filename="([^"]+)"""".toRegex()

@TagProductArea(ProductArea.SHIPPING)
@Singleton
@OpenForTesting
internal class UploadShippingDocumentsAction @Inject constructor(
    private val shipmentDocumentService: ShipmentDocumentService,
    private val gson: Gson,
    private val shippingOwnershipVerifier: ShippingOwnershipVerifier,
    private val brandOrderOwnerRouter: BrandOrderOwnerRouter,
) : WebAction {

    @EndpointPriority(Priority.CRITICAL)
    @Post("/api/v2/shipment/documents/upload-batch")
    @RequestContentType(MediaTypes.FORM_DATA)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @DoNotLogRequest
    @UserSession(allowedRoles = [UserRole.ADMIN, UserRole.MAKER])
    @RequiredCapabilities([CapabilityEnum.BUY_SHIPPING_RATE])
    @Suppress("EndpointBodyShouldExtendMessage")
    fun uploadShippingDocuments(
        @RequestBody multipartReader: MultipartReader,
    ): UploadShipmentDocumentBatchResponse {
        val (brandOrderToken, documents) = parseMultipartRequest(multipartReader)

        // Resolve the owning brand and route this order's Main-shipping writes to the correct database
        // for the whole action scope before any DB access.
        brandOrderOwnerRouter.routeByBrandOrderOwner(brandOrderToken)

        shippingOwnershipVerifier.verifyOrderOwnership(brandOrderToken)

        val shipmentDocumentBatch = shipmentDocumentService.uploadDocumentsToS3(
            brandOrderToken = brandOrderToken,
            documents = documents,
        )

        return UploadShipmentDocumentBatchResponse(shipmentDocumentBatch)
    }

    private fun parseMultipartRequest(
        multipartReader: MultipartReader,
    ): Pair<Token<TokenType.BRAND_ORDER>, List<ShipmentDocumentService.Document>> {
        var paramsJson: String? = null
        val fileDataList = mutableListOf<FileData>()

        // Parse all parts of the request
        multipartReader.use { reader ->
            while (true) {
                val part = reader.nextPart() ?: break
                part.use usePart@{ formPart ->
                    val headers = formPart.headers
                    val contentDisposition = headers[CONTENT_DISPOSITION_HEADER] ?: return@usePart

                    // Extract the field name from Content-Disposition header
                    val fieldName = contentDisposition.extractFieldName()

                    when (fieldName) {
                        PARAMS_FIELD_NAME -> {
                            // Read the params field as a string
                            val buffer = Buffer()
                            part.body.readAll(buffer)
                            paramsJson = buffer.readUtf8()
                        }
                        FILES_FIELD_NAME -> {
                            // Extract filename from Content-Disposition header
                            val originalFileName = contentDisposition.extractFileName()
                            requireNotNull(originalFileName) { "Missing filename in Content-Disposition header" }

                            // Read the file content
                            val buffer = Buffer()
                            part.body.readAll(buffer)
                            val fileBytes = buffer.readByteArray()

                            fileDataList.add(
                                FileData(
                                    originalFileName = originalFileName,
                                    content = fileBytes,
                                ),
                            )
                        }
                        else -> Unit
                    }
                }
            }
        }

        // Validate and parse the params JSON
        val request: UploadShipmentDocumentBatchRequest = try {
            requireNotNull(paramsJson) { "Missing params field in multipart request" }
            gson.fromJson<UploadShipmentDocumentBatchRequest>(paramsJson)
        } catch (e: Exception) {
            logger.warn("Invalid request params", mapOf("params" to (paramsJson ?: "null")))
            throw badRequest("Invalid request params")
        }

        logger.info("uploadShipmentDocumentBatch", mapOf("UploadShipmentDocumentBatchRequest" to request))
        requireNotNull(request.brandOrderToken) { "Missing brandOrderToken" }

        val documentTypes = request.documentTypes
        val documents = convertToDocuments(fileDataList, documentTypes)

        val brandOrderToken = request.brandOrderToken!!.toToken<TokenType.BRAND_ORDER>()
        return brandOrderToken to documents
    }

    private fun convertToDocuments(
        fileDataList: List<FileData>,
        documentTypes: Map<String, ShipmentDocument.Type>,
    ): List<ShipmentDocumentService.Document> {
        require(fileDataList.isNotEmpty() && fileDataList.size == documentTypes.size) {
            "The number of documentTypes should match the number of files"
        }

        return fileDataList.map { fileData ->
            val originalFileName = fileData.originalFileName
            val utf8FileName = originalFileName.toByteArray(Charsets.ISO_8859_1).toString(Charsets.UTF_8)

            val inputStream = fileData.content.inputStream()
            val documentType = documentTypes[originalFileName] ?: documentTypes[utf8FileName]
            requireNotNull(documentType) { "Missing documentType for file: $utf8FileName" }

            ShipmentDocumentService.Document(
                inputStream = inputStream,
                type = documentType,
                fileName = utf8FileName,
            )
        }
    }

    private fun String.extractFieldName(): String? {
        return FIELD_NAME_REGEX.find(this)?.groupValues?.get(1)
    }

    private fun String.extractFileName(): String? {
        return FILE_NAME_REGEX.find(this)?.groupValues?.get(1)
    }

    private data class FileData(
        val originalFileName: String,
        val content: ByteArray,
    )
}
