package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.ProductColumnIdentifier
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.localization.StringTranslator
import com.faire.proto.data.BulkProductImportIssue.Code.DRAFT_IMAGE_SKIPPED

internal object BulkImportSkippedImageNotes {
    const val CONVERSION_IMAGE_SKIPPED = "xlsx_bulk_uploader.warning.saved_as_draft_image_skipped"
    const val REQUESTED_IMAGE_SKIPPED = "xlsx_bulk_uploader.warning.requested_draft_image_skipped"
    const val EDIT_IMAGE_SKIPPED = "xlsx_bulk_uploader.warning.image_skipped_current_images_kept"

    fun warning(
        stringTranslator: StringTranslator,
        productOrOptionDataList: List<ProductOrOptionData>,
        skippedImage: SkippedImage,
        isEdit: Boolean,
    ): BulkImportError {
        val key = if (isEdit) {
            EDIT_IMAGE_SKIPPED
        } else {
            BulkImportDraftIssueNotes.messageKey(
                productOrOptionDataList = productOrOptionDataList,
                requestedKey = REQUESTED_IMAGE_SKIPPED,
                conversionKey = CONVERSION_IMAGE_SKIPPED,
            )
        }
        return BulkImportError(
            englishMessage = stringTranslator.get(
                ENGLISH,
                key,
                mapOf("image" to skippedImage.reference, "reason" to skippedImage.reason.englishMessage),
            ),
            localizedMessage = stringTranslator.get(
                key,
                mapOf("image" to skippedImage.reference, "reason" to skippedImage.reason.localizedMessage),
            ),
            key = key,
            code = DRAFT_IMAGE_SKIPPED,
            columnIdentifier = skippedImage.columnIdentifier.name,
        )
    }
}

internal class SkippedImage(
    val row: ProductOrOptionDataRow,
    val columnIdentifier: ProductColumnIdentifier,
    val reference: String,
    val reason: BulkImportError,
)
