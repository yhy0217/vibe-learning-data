package com.faire.catalogs.bulk_products.service

import com.amazonaws.AmazonClientException
import com.amazonaws.AmazonServiceException
import com.faire.api.ApiException.Companion.badRequest
import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.bulk_products.file_stores.service.BrandBulkProductImageFileStore
import com.faire.catalogs.bulk_products.images.LoggedFileNameEscaper
import com.faire.catalogs.bulk_products.images.PhotoUploadFolderUsage
import com.faire.catalogs.bulk_products.images.PhotoUploadNameCheck
import com.faire.catalogs.bulk_products.images.PhotoUploadSaveFailure
import com.faire.catalogs.bulk_products.images.PhotoUploadSaveOutcome
import com.faire.catalogs.bulk_products.images.PhotoUploads
import com.faire.catalogs.bulk_products.internal_service.endpoint.InternalBulkImportAction.Companion.DUPLICATE_IMAGE_FILE_NAME_MESSAGE
import com.faire.catalogs.bulk_products.service.BulkProductImageValidator.ImageValidationResult
import com.faire.catalogs.bulk_products.service.SaveImageResult.Error
import com.faire.catalogs.bulk_products.settings.CatalogsBulkProductsSetting.ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008
import com.faire.catalogs.bulk_products.settings.LlmBulkUploadAndActionsExperiment
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.DOCUMENT
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.documents.InternalDocumentClient
import com.faire.localization.StringTranslator
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.net.HttpURLConnection

private const val PHOTO_UPLOADS_DISABLED_MESSAGE = "Photo uploads are not enabled for this brand"
private const val UNKNOWN_DOCUMENT_MESSAGE = "Unknown document"

private val logger = Logger.getLogger(ProductArea.BULK_PRODUCT_UPLOAD)

/**
 * Stores the photos a brand uploads with a Shopify, Etsy, WooCommerce or N41 file in that document's folder, before
 * any import run exists, so the mapper can later copy them into every run it creates from the file.
 *
 * Every photo passes the same type, size and dimension checks a run photo does, but only JPEG, PNG and WebP are kept,
 * and all checks run on the bytes before anything is written, so a rejected photo never reaches S3. One photo's
 * failure, including an S3 error on its own save, becomes that photo's result instead of failing the request, so the
 * brand sees which photos to fix and the rest still land.
 */
@Singleton
internal class PhotoUploadsSaver @Inject constructor(
    private val brandBulkProductImageFileStore: BrandBulkProductImageFileStore,
    private val bulkProductImageValidator: BulkProductImageValidator,
    private val stringTranslator: StringTranslator,
    private val llmBulkUploadAndActionsExperiment: LlmBulkUploadAndActionsExperiment,
    private val internalDocumentClient: InternalDocumentClient,
    private val settings: Settings,
) {
    /**
     * Each photo's own errors, including S3 errors on its save, become that photo's result, in the order given, so the
     * upload route can answer per file the way the run photo upload does. A disabled setting, an unknown document, or a
     * failed document lookup or folder listing fails the whole request, before any photo is written.
     */
    fun save(
        brandToken: Token<BRAND>,
        documentToken: Token<DOCUMENT>,
        files: List<PhotoUploadFile>,
    ): List<PhotoUploadFileResult> {
        if (!llmBulkUploadAndActionsExperiment.isEnabled(brandToken)) {
            throw badRequest(PHOTO_UPLOADS_DISABLED_MESSAGE)
        }
        if (documentToken !in internalDocumentClient.getFileNamesByTokens(listOf(documentToken))) {
            throw badRequest(message = UNKNOWN_DOCUMENT_MESSAGE, entityToken = documentToken)
        }

        val folder = PhotoUploadFolderUsage(brandBulkProductImageFileStore.listPhotoUploads(brandToken, documentToken))
        val coreImprovementsEnabled = settings.get(brandToken, ENABLE_BULK_UPLOAD_CORE_IMPROVEMENTS_261008)
        val results = files.map { file ->
            val fileSave = saveFile(brandToken, documentToken, file, folder)
            recordFile(documentToken, file, fileSave, coreImprovementsEnabled)
            PhotoUploadFileResult(utf8FileName = file.utf8FileName, result = fileSave.result)
        }
        logFolderUsage(brandToken, documentToken, folder, results)
        return results
    }

    private fun saveFile(
        brandToken: Token<BRAND>,
        documentToken: Token<DOCUMENT>,
        file: PhotoUploadFile,
        folder: PhotoUploadFolderUsage,
    ): FileSave {
        val nameCheck = PhotoUploads.checkName(file.utf8FileName)
        if (nameCheck !is PhotoUploadNameCheck.Accepted) return saveFailed(file, PhotoUploadSaveFailure.Cause.NAME_CHECK)

        val name = ImageNameNormalizer.normalize(nameCheck.name)
        // The mapper copies only names that pass checkName unchanged, so a name the normalizer breaks (". a.jpg" becomes
        // "._a.jpg") fails here instead of being saved and never reaching a run.
        if (PhotoUploads.checkName(name) != PhotoUploadNameCheck.Accepted(name)) {
            return saveFailed(file, PhotoUploadSaveFailure.Cause.NAME_CHECK)
        }

        val simpleImageInfo = when (val typeResult = bulkProductImageValidator.validatePhotoUploadType(file.bytes)) {
            is ImageValidationResult.Success -> typeResult.simpleImageInfo
            is ImageValidationResult.Error -> return FileSave(Error(typeResult.error, typeResult.reason))
        }
        val sizeResult = bulkProductImageValidator.validateImageDimensionsAndSize(
            simpleImageInfo = simpleImageInfo,
            sizeInBytes = file.bytes.size,
            maxSizeInBytes = ImageDownloadLimits.forExperiment(llmBulkUploadEnabled = true).maxSizeInBytes,
        )
        if (sizeResult is ImageValidationResult.Error) return FileSave(Error(sizeResult.error, sizeResult.reason))

        // A photo already in the folder adds nothing, so a batch re-sent after a client timeout still succeeds when full.
        if (name !in folder && !folder.fits(file.bytes.size.toLong())) {
            return saveFailed(file, PhotoUploadSaveFailure.Cause.FOLDER_CAP)
        }

        val outcome = try {
            saveRetryingOneConflict(brandToken, documentToken, name, file.bytes)
        } catch (e: AmazonClientException) {
            return saveFailed(file, PhotoUploadSaveFailure.fromStorageError(e))
        }
        return when (outcome) {
            PhotoUploadSaveOutcome.SAVED, PhotoUploadSaveOutcome.ALREADY_SAVED -> {
                folder.add(name, file.bytes.size.toLong())
                FileSave(SaveImageResult.Success(name))
            }
            PhotoUploadSaveOutcome.NAME_TAKEN -> FileSave(
                Error(
                    error = BulkImportError(
                        englishMessage = DUPLICATE_IMAGE_FILE_NAME_MESSAGE,
                        localizedMessage = DUPLICATE_IMAGE_FILE_NAME_MESSAGE,
                    ),
                    reason = BulkImageFailureReason.DUPLICATE_FILE_NAME,
                ),
            )
        }
    }

    /**
     * S3 can answer a conditional put with 409 instead of 412 while another save of the same key is in flight. One
     * retry lets the second attempt see the stored photo and compare hashes; an error that remains is thrown so the
     * caller reports a failed save rather than a taken name.
     */
    private fun saveRetryingOneConflict(
        brandToken: Token<BRAND>,
        documentToken: Token<DOCUMENT>,
        name: String,
        bytes: ByteArray,
    ): PhotoUploadSaveOutcome {
        val save = { brandBulkProductImageFileStore.savePhotoUpload(brandToken, documentToken, name, bytes) }
        return try {
            save()
        } catch (e: AmazonServiceException) {
            if (e.statusCode != HttpURLConnection.HTTP_CONFLICT) throw e
            save()
        }
    }

    private fun saveFailed(file: PhotoUploadFile, cause: PhotoUploadSaveFailure.Cause): FileSave {
        return saveFailed(file, PhotoUploadSaveFailure(cause))
    }

    /** The brand sees one message whatever went wrong; [failure] keeps the cause for the failure log only. */
    private fun saveFailed(file: PhotoUploadFile, failure: PhotoUploadSaveFailure): FileSave {
        val error = Error(
            error = stringTranslator.getError("xlsx_bulk_uploader.error.image_unexpected_error", file.utf8FileName),
            reason = BulkImageFailureReason.SAVE_FAILED,
        )
        return FileSave(result = error, saveFailure = failure)
    }

    private fun recordFile(
        documentToken: Token<DOCUMENT>,
        file: PhotoUploadFile,
        fileSave: FileSave,
        coreImprovementsEnabled: Boolean,
    ) {
        val result = fileSave.result
        BulkImageIngestionMetricsRecorder.recordImageBatchFile(result, coreImprovementsEnabled)
        if (result is Error) {
            logger.info(
                message = "Could not upload image during bulk upload",
                metadata = mapOf(
                    "document-token" to documentToken.id,
                    "reason" to result.reason.name,
                    "file-name" to LoggedFileNameEscaper.escape(file.utf8FileName),
                ) + fileSave.saveFailure?.logMetadata().orEmpty(),
            )
        }
    }

    /** The largest folder per document in these logs is what the folder caps get revisited against. */
    private fun logFolderUsage(
        brandToken: Token<BRAND>,
        documentToken: Token<DOCUMENT>,
        folder: PhotoUploadFolderUsage,
        results: List<PhotoUploadFileResult>,
    ) {
        val savedCount = results.count { it.result is SaveImageResult.Success }
        logger.info(
            message = "Photo uploads folder usage",
            metadata = mapOf(
                "brand-token" to brandToken.id,
                "document-token" to documentToken.id,
                "folder-photo-count" to folder.photoCount,
                "folder-bytes" to folder.bytes,
                "saved-count" to savedCount,
                "failed-count" to results.size - savedCount,
            ),
        )
    }
}

/** One photo's result as the brand gets it, plus, for a failed save, the cause only the failure log sees. */
private class FileSave(
    val result: SaveImageResult,
    val saveFailure: PhotoUploadSaveFailure? = null,
)
