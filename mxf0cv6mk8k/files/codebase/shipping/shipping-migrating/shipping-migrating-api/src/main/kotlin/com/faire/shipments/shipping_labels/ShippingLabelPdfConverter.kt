package com.faire.shipments.shipping_labels

import com.faire.api.ApiException.Companion.badRequest

data class ShippingLabelPdfInput(
    val labelUrl: String,
    val isFedExLabel: Boolean = false,
)

enum class ShippingLabelPdfSize {
    /** 4×6in */
    STANDARD,

    /** 8.5×11in */
    LETTER,
}

enum class ShippingLabelPdfLayout {
    /** Two labels in landscape on a letter page. */
    TWO_PER_PAGE,
}

data class ShippingLabelPdfPrintOptions(
    val letter: Boolean,
    val twoPerPage: Boolean,
)

fun shippingLabelPdfPrintOptions(
    labelSize: String?,
    labelLayout: String?,
): ShippingLabelPdfPrintOptions {
    if (labelSize == null) {
        if (labelLayout != null) {
            throw badRequest("labelLayout requires labelSize=LETTER.")
        }
        return ShippingLabelPdfPrintOptions(letter = false, twoPerPage = false)
    }
    val size = enumValueOrBadRequest<ShippingLabelPdfSize>(labelSize, "labelSize")
    val layout = labelLayout?.let { enumValueOrBadRequest<ShippingLabelPdfLayout>(it, "labelLayout") }
    if (layout != null && size != ShippingLabelPdfSize.LETTER) {
        throw badRequest("labelLayout is only valid when labelSize=LETTER.")
    }
    return ShippingLabelPdfPrintOptions(
        letter = size == ShippingLabelPdfSize.LETTER,
        twoPerPage = layout == ShippingLabelPdfLayout.TWO_PER_PAGE,
    )
}

private inline fun <reified T : Enum<T>> enumValueOrBadRequest(value: String, param: String): T {
    return enumValues<T>().firstOrNull { it.name == value }
        ?: throw badRequest("Unknown $param.")
}

interface ShippingLabelPdfConverter {
    fun convertLabelUrlToPdf(labelUrl: String, isFedExLabel: Boolean = false): ByteArray

    fun convertLabelUrlsToPdf(
        labels: List<ShippingLabelPdfInput>,
        letter: Boolean = false,
        twoPerPage: Boolean = false,
    ): ByteArray
}
