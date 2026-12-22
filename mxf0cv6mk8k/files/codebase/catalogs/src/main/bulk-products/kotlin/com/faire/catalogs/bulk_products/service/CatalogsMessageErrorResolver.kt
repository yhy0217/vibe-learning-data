package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.localization.StringTranslator

internal object CatalogsMessageErrorResolver {
    private val FULFILLMENT_BARCODE_IN_USE =
        Regex("Fulfillment barcodes? (.+) (?:is|are) already used—every option must have a unique barcode\\.")
    private val FULFILLMENT_BARCODES_IN_USE_MANY =
        Regex("Fulfillment barcodes (.+) and more are already used—every option must have a unique barcode\\.")
    private val TOO_MANY_FULFILLMENT_BARCODES =
        Regex("Each option can have up to (\\d+) fulfillment barcodes\\.")

    private val KEYS_BY_MESSAGE = mapOf(
        "Failed to createImages" to "xlsx_bulk_uploader.error.image_save_failed",
        "Failed to updateImages" to "xlsx_bulk_uploader.error.image_save_failed",
        "Cannot create a product with more than one customization" to
            "xlsx_bulk_uploader.error.single_customization_only",
        "Cannot update a product with more than one customization" to
            "xlsx_bulk_uploader.error.single_customization_only",
        "Cannot activate a product without images" to "xlsx_bulk_uploader.error.image_required_for_active_products",
        "Overrides cannot be deleted for something doesn't exist" to "xlsx_bulk_uploader.error.translation_not_found",
        "Fulfillment barcode must contain only letters, numbers, dashes, underscores, or parentheses—" +
            "no spaces or other special characters." to "xlsx_bulk_uploader.error.fulfillment_barcode_invalid_characters",
    )

    fun resolve(message: String, stringTranslator: StringTranslator): BulkImportError? {
        val trimmedMessage = message.trim()
        val key = KEYS_BY_MESSAGE[trimmedMessage]
        if (key != null) return stringTranslator.getError(key)

        val maximumBarcodes = TOO_MANY_FULFILLMENT_BARCODES.matchEntire(trimmedMessage)?.groupValues?.get(1)
        if (maximumBarcodes != null) {
            return stringTranslator.getError(
                "xlsx_bulk_uploader.error.too_many_fulfillment_barcodes",
                mapOf("maximumBarcodesNumber" to maximumBarcodes.toInt()),
            )
        }

        val barcodes = FULFILLMENT_BARCODES_IN_USE_MANY.matchEntire(trimmedMessage)?.groupValues?.get(1)
        if (barcodes != null) {
            return stringTranslator.getError(
                "xlsx_bulk_uploader.error.fulfillment_barcode_in_use_many",
                mapOf("barcode" to barcodes),
            )
        }

        val barcode = FULFILLMENT_BARCODE_IN_USE.matchEntire(trimmedMessage)?.groupValues?.get(1) ?: return null
        return stringTranslator.getError(
            "xlsx_bulk_uploader.error.fulfillment_barcode_in_use",
            mapOf("barcode" to barcode, "count" to barcode.split(", ").size),
        )
    }
}
