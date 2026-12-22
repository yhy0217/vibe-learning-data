package com.faire.shipping.fulfillment.service.shipbob

import com.faire.vendor.shipbob.models.ShipbobBarcode

internal object ShipbobBarcodeResolver {
    fun getBarcodes(
        shouldSendBarcodes: Boolean,
        optionFulfillmentBarcodes: List<String>,
    ): List<ShipbobBarcode> {
        return resolveBarcodes(
            shouldSendBarcodes = shouldSendBarcodes,
            optionFulfillmentBarcodes = optionFulfillmentBarcodes,
            valueSuffix = "",
        )
    }

    fun getTesterBarcodes(
        shouldSendBarcodes: Boolean,
        optionFulfillmentBarcodes: List<String>,
    ): List<ShipbobBarcode> {
        return resolveBarcodes(
            shouldSendBarcodes = shouldSendBarcodes,
            optionFulfillmentBarcodes = optionFulfillmentBarcodes,
            valueSuffix = TESTER_BARCODE_SUFFIX,
        )
    }

    fun getBarcodesForUpdate(
        shouldSendBarcodes: Boolean,
        optionFulfillmentBarcodes: List<String>,
    ): List<ShipbobBarcode>? {
        if (!shouldSendBarcodes) {
            return null
        }
        return getBarcodes(
            shouldSendBarcodes = true,
            optionFulfillmentBarcodes = optionFulfillmentBarcodes,
        )
    }

    fun getTesterBarcodesForUpdate(
        shouldSendBarcodes: Boolean,
        optionFulfillmentBarcodes: List<String>,
    ): List<ShipbobBarcode>? {
        if (!shouldSendBarcodes) {
            return null
        }
        return getTesterBarcodes(
            shouldSendBarcodes = true,
            optionFulfillmentBarcodes = optionFulfillmentBarcodes,
        )
    }

    private fun resolveBarcodes(
        shouldSendBarcodes: Boolean,
        optionFulfillmentBarcodes: List<String>,
        valueSuffix: String,
    ): List<ShipbobBarcode> {
        if (!shouldSendBarcodes) {
            return listOf()
        }
        return optionFulfillmentBarcodes.map { ShipbobBarcode(stickerUrl = null, value = "$it$valueSuffix") }
    }

    private const val TESTER_BARCODE_SUFFIX = "-TESTER"
}
