package com.faire.catalogs.bulk_products.file_stores.service

import com.amazonaws.AmazonClientException
import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.bulk_products.file_stores.BrandStagingImageFileStore
import com.faire.catalogs.bulk_products.images.PhotoUploadHashReadException
import com.faire.catalogs.bulk_products.images.PhotoUploadObject
import com.faire.catalogs.bulk_products.images.PhotoUploadSaveOutcome
import com.faire.catalogs.bulk_products.images.PhotoUploads
import com.faire.catalogs.bulk_products.service.BulkImageFailureReason
import com.faire.catalogs.bulk_products.service.BulkProductImageValidator
import com.faire.catalogs.bulk_products.service.BulkProductImageValidator.ImageValidationResult
import com.faire.catalogs.bulk_products.service.ImageDownloadLimits
import com.faire.catalogs.bulk_products.service.SaveImageResult
import com.faire.catalogs.bulk_products.service.SaveImageResult.Error
import com.faire.catalogs.bulk_products.settings.LlmBulkUploadAndActionsExperiment
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.DOCUMENT
import com.faire.common.mapToSet
import com.faire.localization.StringTranslator
import com.faire.proto.data.Image
import com.google.common.hash.Hashing
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.io.ByteArrayInputStream
import java.io.InputStream

@Singleton
internal class BrandBulkProductImageFileStore @Inject constructor(
    private val brandStagingImageFileStore: BrandStagingImageFileStore,
    private val bulkProductImageValidator: BulkProductImageValidator,
    private val stringTranslator: StringTranslator,
    private val llmBulkUploadAndActionsExperiment: LlmBulkUploadAndActionsExperiment,
) {
    fun save(
        brandToken: Token<BRAND>,
        bulkProductImportRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        key: String,
        inputStream: InputStream,
    ): SaveImageResult {
        val resettableStream = if (inputStream.markSupported()) {
            inputStream
        } else {
            val bytes = inputStream.readAllBytes()
            ByteArrayInputStream(bytes)
        }

        val llmBulkUploadEnabled = llmBulkUploadAndActionsExperiment.isEnabled(brandToken)
        val typeValidationResult = bulkProductImageValidator.validateImageType(resettableStream, mentionWebp = llmBulkUploadEnabled)
        val simpleImageInfo = when (typeValidationResult) {
            is ImageValidationResult.Success -> typeValidationResult.simpleImageInfo
            is ImageValidationResult.Error -> return Error(typeValidationResult.error, typeValidationResult.reason)
        }

        resettableStream.reset()

        val bytesRead = try {
            brandStagingImageFileStore.save(brandToken, buildKey(bulkProductImportRunToken, key), resettableStream)
        } catch (e: Exception) {
            return Error(
                error = stringTranslator.getError("xlsx_bulk_uploader.error.image_unexpected_error", key),
                reason = BulkImageFailureReason.SAVE_FAILED,
            )
        }

        // validate after saving to s3 so that we can easily compute the size of the image without having to read twice
        val dimensionValidationResult = bulkProductImageValidator.validateImageDimensionsAndSize(
            simpleImageInfo,
            bytesRead,
            ImageDownloadLimits.forExperiment(llmBulkUploadEnabled).maxSizeInBytes,
        )
        if (dimensionValidationResult is ImageValidationResult.Error) {
            brandStagingImageFileStore.delete(brandToken, buildKey(bulkProductImportRunToken, key))
            return Error(dimensionValidationResult.error, dimensionValidationResult.reason)
        }

        return SaveImageResult.Success(key)
    }

    fun delete(
        brandToken: Token<BRAND>,
        bulkProductImportRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        key: String,
    ) {
        brandStagingImageFileStore.delete(brandToken, buildKey(bulkProductImportRunToken, key))
    }

    fun getImageKeys(
        brandToken: Token<BRAND>,
        bulkProductImportRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
    ): Set<String> {
        return brandStagingImageFileStore.getImageKeys(brandToken, bulkProductImportRunToken.id)
            .mapToSet { it.removePrefix("${bulkProductImportRunToken.id}/") }
    }

    fun moveToImageBucket(
        brandToken: Token<BRAND>,
        bulkProductImportRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        s3Key: String,
        sequence: Long,
    ): Image? {
        return brandStagingImageFileStore.moveToImageBucket(brandToken, buildKey(bulkProductImportRunToken, s3Key), sequence)
    }

    /**
     * Stores a photo the brand uploaded with a platform file before any run exists, without ever replacing one
     * already stored under [name]. When the name is taken, comparing hashes tells a retry of the same upload, which
     * should count as success, from a different photo under the same name, which the brand has to rename. An S3
     * error is thrown for the caller to report as a failed save; a failed read of the stored hash is thrown as a
     * [PhotoUploadHashReadException] so the caller's log can tell it from a failed put.
     */
    fun savePhotoUpload(
        brandToken: Token<BRAND>,
        documentToken: Token<DOCUMENT>,
        name: String,
        bytes: ByteArray,
    ): PhotoUploadSaveOutcome {
        val subKey = PhotoUploads.folderSubKey(documentToken) + name
        val contentSha256 = Hashing.sha256().hashBytes(bytes).toString()
        return when {
            brandStagingImageFileStore.saveIfAbsent(brandToken, subKey, bytes, contentSha256) -> PhotoUploadSaveOutcome.SAVED
            readContentSha256(brandToken, subKey) == contentSha256 -> PhotoUploadSaveOutcome.ALREADY_SAVED
            else -> PhotoUploadSaveOutcome.NAME_TAKEN
        }
    }

    private fun readContentSha256(brandToken: Token<BRAND>, subKey: String): String? {
        return try {
            brandStagingImageFileStore.getContentSha256(brandToken, subKey)
        } catch (e: AmazonClientException) {
            throw PhotoUploadHashReadException(e)
        }
    }

    /** The photos stored for one upload, named as the brand uploaded them, so the mapper can pick which to copy. */
    fun listPhotoUploads(brandToken: Token<BRAND>, documentToken: Token<DOCUMENT>): List<PhotoUploadObject> {
        val folderSubKey = PhotoUploads.folderSubKey(documentToken)
        return brandStagingImageFileStore.listWithSizes(brandToken, folderSubKey)
            .map { (subKey, sizeBytes) -> PhotoUploadObject(name = subKey.removePrefix(folderSubKey), sizeBytes = sizeBytes) }
    }

    /**
     * Copies an uploaded photo to the key a photo uploaded with the run itself would have, so the import reads it like
     * any other run photo. The copy replaces an existing run photo of the same name, so a redelivered mapper job can
     * copy again.
     */
    fun copyPhotoUploadToRun(
        brandToken: Token<BRAND>,
        documentToken: Token<DOCUMENT>,
        name: String,
        bulkProductImportRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
    ) {
        brandStagingImageFileStore.copy(
            brandToken = brandToken,
            sourceSubKey = PhotoUploads.folderSubKey(documentToken) + name,
            destinationSubKey = buildKey(bulkProductImportRunToken, name),
        )
    }

    private fun buildKey(bulkProductImportRunToken: Token<BULK_PRODUCT_IMPORT_RUN>, key: String): String {
        return "${bulkProductImportRunToken.id}/$key"
    }
}
