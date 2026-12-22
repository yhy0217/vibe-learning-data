package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.bulk_products.images.PhotoUploads
import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.images.ImageSizeValidationResult.DIMENSIONS_ERROR
import com.faire.images.ImageSizeValidationResult.FILE_SIZE_ERROR
import com.faire.images.ImageSizeValidationResult.SUCCESS
import com.faire.images.ImageSizeValidator
import com.faire.images.SimpleImageInfo
import com.faire.images.UnsupportedImageTypeException
import com.faire.localization.StringTranslator
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.io.InputStream

private const val BYTES_PER_MB = 1024 * 1024
private const val MAX_IMAGE_DIMENSION_PIXELS = 12_000

@Singleton
internal class BulkProductImageValidator @Inject constructor(
    private val stringTranslator: StringTranslator,
) {
    fun validateImageType(resettableStream: InputStream, mentionWebp: Boolean): ImageValidationResult {
        // Verify that it is a legit image. Will throw UnsupportedImageTypeException if it is not.
        return try {
            val simpleImageInfo = SimpleImageInfo(resettableStream)
            ImageValidationResult.Success(simpleImageInfo)
        } catch (e: UnsupportedImageTypeException) {
            unsupportedImageTypeError(mentionWebp)
        }
    }

    /**
     * Photos uploaded before a run are later used by the treatment photo step, which takes only JPEG, PNG and WebP, so
     * the other types a run photo may have are rejected here instead of failing after the import starts.
     */
    fun validatePhotoUploadType(bytes: ByteArray): ImageValidationResult {
        val result = validateImageType(bytes.inputStream(), mentionWebp = true)
        if (result is ImageValidationResult.Success && result.simpleImageInfo.mimeType !in PhotoUploads.ACCEPTED_MIME_TYPES) {
            return unsupportedImageTypeError(mentionWebp = true)
        }
        return result
    }

    /** Applies the core [ImageSizeValidator] rules with [maxSizeInBytes] as the size limit for this call. */
    fun validateImageDimensionsAndSize(
        simpleImageInfo: SimpleImageInfo,
        sizeInBytes: Int,
        maxSizeInBytes: Int,
    ): ImageValidationResult {
        return when (BulkImageSizeValidator(maxSizeInBytes).validate(sizeInBytes, simpleImageInfo)) {
            FILE_SIZE_ERROR -> fileSizeError(maxSizeInBytes)
            DIMENSIONS_ERROR -> {
                ImageValidationResult.Error(
                    error = stringTranslator.getError(
                        "xlsx_bulk_uploader.error.image_dimension_too_large",
                        MAX_IMAGE_DIMENSION_PIXELS,
                    ),
                    reason = BulkImageFailureReason.TOO_LARGE_PIXELS,
                )
            }
            SUCCESS -> ImageValidationResult.Success(simpleImageInfo)
        }
    }

    /** The too-large result, shared by the size check here and the downloader, which stops reading at the limit. */
    fun fileSizeError(maxSizeInBytes: Int): ImageValidationResult.Error {
        return ImageValidationResult.Error(
            error = stringTranslator.getError(
                "xlsx_bulk_uploader.error.image_size_too_large",
                maxSizeInBytes / BYTES_PER_MB,
            ),
            reason = BulkImageFailureReason.TOO_LARGE_BYTES,
        )
    }

    private fun unsupportedImageTypeError(mentionWebp: Boolean): ImageValidationResult.Error {
        return ImageValidationResult.Error(
            error = stringTranslator.getError(unsupportedImageTypeKey(mentionWebp)),
            reason = BulkImageFailureReason.UNSUPPORTED_FORMAT,
        )
    }

    private fun unsupportedImageTypeKey(mentionWebp: Boolean): String {
        return if (mentionWebp) {
            "xlsx_bulk_uploader.error.unsupported_image_type_with_webp"
        } else {
            "xlsx_bulk_uploader.error.unsupported_image_type"
        }
    }

    sealed interface ImageValidationResult {
        class Success(val simpleImageInfo: SimpleImageInfo) : ImageValidationResult
        class Error(val error: BulkImportError, val reason: BulkImageFailureReason) : ImageValidationResult
    }
}

private class BulkImageSizeValidator(override val maxSizeInBytes: Int) : ImageSizeValidator {
    override val maxWidthInPixels: Int = MAX_IMAGE_DIMENSION_PIXELS
    override val maxHeightInPixels: Int = MAX_IMAGE_DIMENSION_PIXELS
}
