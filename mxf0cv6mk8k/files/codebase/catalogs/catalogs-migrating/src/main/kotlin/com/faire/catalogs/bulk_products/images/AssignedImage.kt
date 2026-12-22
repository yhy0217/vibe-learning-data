package com.faire.catalogs.bulk_products.images

/**
 * A photo that a pass's resolver attached to one product, carried on that product's import job so the job applies the
 * pass's decision instead of matching photos on its own.
 *
 * [slot] says where on the product the photo goes, and [rowNumber] is the row it goes to: the product's first row for
 * [PRODUCT_SLOT], and the option's row for [OPTION_SLOT]. A photo matched to options has one entry per slot, so the
 * product entry still carries it into the product's images.
 *
 * Option entries cannot push the job past the queue's size limit. The resolver gives each option row to at most one
 * photo, so a product carries at most one option entry per row, not one per photo and option: 1,500 at the uploader's
 * option cap, a product with more rows being rejected by its job. Each entry is about a hundred characters plus the
 * key, and the entries of a product repeat at most ten keys, so the job serializer's gzip, which it applies past SQS's
 * 256 KiB, shrinks them to well under that limit; the S3 fallback it uses beyond SQS allows 10 MiB.
 *
 * [matcherName] is a [com.faire.catalogs.bulk_products.settings.BulkImageMatcher] name, or [PRODUCT_NAME_MATCHER_NAME] for the
 * legacy product-name match. [slot] and [matcherName] are Strings rather than enums so that a value added later stays
 * readable on code that predates it: an unknown enum value reads as null, which the job's data class adapter rejects,
 * so the job would fail and dead-letter during a deploy or rollback instead of importing the product.
 */
data class AssignedImage(
    val key: String,
    val rowNumber: Int,
    val slot: String,
    val matcherName: String,
    val stayDraft: Boolean,
) {
    companion object {
        const val PRODUCT_NAME_MATCHER_NAME = "PRODUCT_NAME"
        const val PRODUCT_SLOT = "PRODUCT"
        const val OPTION_SLOT = "OPTION"

        /** The product entry of [assignment] on the product whose first row is [firstRowNumber], then its options'. */
        fun allOf(assignment: PhotoAssignment, firstRowNumber: Int): List<AssignedImage> {
            val productImage = AssignedImage(
                key = assignment.key,
                rowNumber = firstRowNumber,
                slot = PRODUCT_SLOT,
                matcherName = assignment.matcher?.name ?: PRODUCT_NAME_MATCHER_NAME,
                stayDraft = assignment.stayDraft,
            )
            return listOf(productImage) + assignment.optionRowNumbers.map { optionRowNumber ->
                productImage.copy(rowNumber = optionRowNumber, slot = OPTION_SLOT)
            }
        }
    }
}
