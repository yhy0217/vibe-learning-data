package com.faire.catalogs.bulk_products.endpoint

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.requireRequest
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.bulk_products.images.PhotoUploads
import com.faire.catalogs.bulk_products.service.BrandBulkProductService
import com.faire.catalogs.bulk_products.service.ImageBatchFailureCodeResolver
import com.faire.catalogs.bulk_products.service.ImageDownloadLimits
import com.faire.catalogs.bulk_products.service.PhotoUploadFile
import com.faire.catalogs.bulk_products.service.PhotoUploadFileResult
import com.faire.catalogs.bulk_products.service.SaveImageResult
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.DOCUMENT
import com.faire.common.tokenType
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.ImageBatchDeletionRequest
import com.faire.proto.data.ImageBatchDeletionResponse
import com.faire.proto.data.ImageBatchUploadFailureCode
import com.faire.proto.data.ImageBatchUploadResponse
import com.faire.proto.data.UserRole
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Delete
import misk.web.PathParam
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import okhttp3.MultipartReader
import java.io.ByteArrayInputStream

private const val MAX_IMAGES_PER_BATCH = 10
private const val FILES_FIELD_NAME = "files"
private const val TOO_MANY_IMAGES_MESSAGE = "Exceeded max images per batch. Please limit to 10 files per request"
private const val INVALID_DOCUMENT_TOKEN_MESSAGE = "Invalid document token"
private const val INVALID_RUN_TOKEN_MESSAGE = "Invalid import run token"
private const val DOCUMENT_IMAGE_DELETION_MESSAGE = "Images can only be deleted from an import run"

/** One byte past the limit is enough for the service to reject an oversized photo without reading it whole. */
private val PHOTO_UPLOAD_READ_LIMIT_BYTES =
    ImageDownloadLimits.forExperiment(llmBulkUploadEnabled = true).maxSizeInBytes.toLong() + 1

@Singleton
@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
@OpenForTesting
internal class BrandBulkProductImagesAction @Inject constructor(
    private val brandBulkProductService: BrandBulkProductService,
    private val requestGuard: BrandBulkProductsRequestGuard,
) : WebAction {
    @Post("${BrandBulkProductsPaths.PREFIX}/import-runs/{bulk_product_import_run_token}/image-batch")
    @RequestContentType(MediaTypes.FORM_DATA)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN, UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.CUSTOMER_SUPPORT])
    @RequiredCapabilities([CapabilityEnum.MODIFY_BULK_PRODUCT_IMPORT_RUNS])
    @EndpointPriority(Priority.LOW)
    @DoNotLogRequest
    fun uploadImageBatch(
        @PathParam("brand_token") requestBrandToken: String,
        @PathParam("bulk_product_import_run_token") bulkProductImportRunToken: String,
        @RequestBody multipartReader: MultipartReader,
    ): ImageBatchUploadResponse {
        val brandToken = requestGuard.authorizeBrand(requestBrandToken)
        if (bulkProductImportRunToken.tokenType() == DOCUMENT) {
            return savePhotoUploads(brandToken, bulkProductImportRunToken, multipartReader)
        }
        val runToken = parseRunPathToken(bulkProductImportRunToken)
        val parts = BulkProductsMultipartParts.read(multipartReader, FILES_FIELD_NAME, MAX_IMAGES_PER_BATCH)
        if (parts.size > MAX_IMAGES_PER_BATCH) throw badRequest(TOO_MANY_IMAGES_MESSAGE)

        val fileNameSuccesses = mutableMapOf<String, Boolean>()
        val fileNameFailureMessages = mutableMapOf<String, String>()
        val fileNameFailureCodes = mutableMapOf<String, ImageBatchUploadFailureCode>()
        for (part in parts) {
            val fileName = part.fileName.orEmpty()
            val inputStream = ByteArrayInputStream(part.bytes)
            when (val result = brandBulkProductService.saveImage(brandToken, runToken, fileName, inputStream)) {
                is SaveImageResult.Success -> fileNameSuccesses[fileName] = true
                is SaveImageResult.Error -> {
                    fileNameSuccesses[fileName] = false
                    fileNameFailureMessages[fileName] = result.error.localizedMessage
                    fileNameFailureCodes[fileName] = ImageBatchFailureCodeResolver.resolve(result.reason)
                }
            }
        }
        return ImageBatchUploadResponse(
            fileNameUploadSuccess = fileNameSuccesses,
            fileNameFailureMessages = fileNameFailureMessages,
            fileNameFailureCodes = fileNameFailureCodes,
        )
    }

    @Delete("${BrandBulkProductsPaths.PREFIX}/import-runs/{bulk_product_import_run_token}/image-batch")
    @RequestContentType(MediaTypes.APPLICATION_JSON)
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @UserSession(allowedRoles = [UserRole.ADMIN, UserRole.MAKER, UserRole.MAKER_EDITOR, UserRole.CUSTOMER_SUPPORT])
    @RequiredCapabilities([CapabilityEnum.MODIFY_BULK_PRODUCT_IMPORT_RUNS])
    @EndpointPriority(Priority.LOW)
    fun deleteImageBatch(
        @PathParam("brand_token") requestBrandToken: String,
        @PathParam("bulk_product_import_run_token") bulkProductImportRunToken: String,
        @RequestBody request: ImageBatchDeletionRequest,
    ): ImageBatchDeletionResponse {
        val brandToken = requestGuard.authorizeBrand(requestBrandToken)
        // A document token would otherwise reach the run delete and build an S3 key from an unchecked path value.
        requireRequest(bulkProductImportRunToken.tokenType() != DOCUMENT) { DOCUMENT_IMAGE_DELETION_MESSAGE }
        val runToken = parseRunPathToken(bulkProductImportRunToken)
        if (request.filenames.isEmpty()) throw badRequest("Please specify images to be removed.")
        if (request.filenames.size > MAX_IMAGES_PER_BATCH) throw badRequest(TOO_MANY_IMAGES_MESSAGE)

        for (filename in request.filenames) {
            brandBulkProductService.deleteImage(brandToken, runToken, filename)
        }
        return ImageBatchDeletionResponse(success = true)
    }

    /**
     * For a Shopify, Etsy, WooCommerce or N41 file the modal sends the photos once, before any run exists, so each run
     * later made from the file can copy them. The raw path value becomes part of an S3 key, so it is parsed with the
     * shared rules first, and every part is read only up to one byte past the size limit so an oversized photo is
     * rejected without being held whole. No file name is logged here because the names are brand-chosen; the service
     * logs them as escaped structured fields.
     *
     * Documents record no owning brand, so the tenant boundary is the session's access to the brand in the path: the
     * photos land under that brand's prefix, and the document check only proves the token exists.
     */
    private fun savePhotoUploads(
        brandToken: Token<BRAND>,
        rawDocumentToken: String,
        multipartReader: MultipartReader,
    ): ImageBatchUploadResponse {
        val documentToken = PhotoUploads.parseDocumentPathToken(rawDocumentToken)
            ?: throw badRequest(INVALID_DOCUMENT_TOKEN_MESSAGE)
        val parts = BulkProductsMultipartParts.read(
            multipartReader = multipartReader,
            fieldName = FILES_FIELD_NAME,
            maxParts = MAX_IMAGES_PER_BATCH,
            maxBytesPerPart = PHOTO_UPLOAD_READ_LIMIT_BYTES,
        )
        if (parts.size > MAX_IMAGES_PER_BATCH) throw badRequest(TOO_MANY_IMAGES_MESSAGE)

        val files = parts.map { part ->
            PhotoUploadFile(utf8FileName = part.fileName.orEmpty(), bytes = part.bytes)
        }
        return brandBulkProductService.savePhotoUploads(brandToken, documentToken, files).toImageBatchUploadResponse()
    }

    /** The run token becomes part of an S3 key, so a malformed one is refused before the service writes or deletes. */
    private fun parseRunPathToken(rawRunToken: String): Token<BULK_PRODUCT_IMPORT_RUN> {
        return PhotoUploads.parseRunPathToken(rawRunToken) ?: throw badRequest(INVALID_RUN_TOKEN_MESSAGE)
    }

    private fun List<PhotoUploadFileResult>.toImageBatchUploadResponse(): ImageBatchUploadResponse {
        val failures = mapNotNull { file -> (file.result as? SaveImageResult.Error)?.let { file.utf8FileName to it } }
            .toMap()
        return ImageBatchUploadResponse(
            fileNameUploadSuccess = associate { it.utf8FileName to (it.result is SaveImageResult.Success) },
            fileNameFailureMessages = failures.mapValues { it.value.error.localizedMessage },
            fileNameFailureCodes = failures.mapValues { ImageBatchFailureCodeResolver.resolve(it.value.reason) },
        )
    }
}
