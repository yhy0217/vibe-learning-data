package com.faire.product_based_collections

import com.faire.core.protos.formatWindow
import com.faire.core.protos.getExpectedShippingWindow
import com.faire.localization.DateFormatter
import com.faire.localization.StringTranslator
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.RetailerProductBasedCollectionPromo

internal object ProductBasedCollectionEnrichmentHelper {
    fun getExpectedShippingDate(
        product: Product?,
        stringTranslator: StringTranslator,
        dateFormatter: DateFormatter,
    ): String? {
        return when {
            product == null -> null
            product.preorderable == false -> null
            product.hasMixedShipDates == true -> stringTranslator.get("product.multiple_ship_dates")
            else -> {
                val shipWindow = product.getExpectedShippingWindow()
                shipWindow?.let { stringTranslator.get("cart.ships", dateFormatter.formatWindow(it)) }
            }
        }
    }

    fun getSku(
        numberOfOptions: Long?,
        firstForSaleOption: ProductOption?,
        stringTranslator: StringTranslator,
    ): String? {
        return when {
            numberOfOptions == null || numberOfOptions == 0L -> null
            numberOfOptions == 1L -> firstForSaleOption?.brandCode
            else -> stringTranslator.get("product_based_collections.edit.product_multiple_sku.value")
        }
    }

    fun getPbcImage(
        productBasedCollectionImage: Image?,
        activeDisplayPromo: RetailerProductBasedCollectionPromo?,
    ): Image? {
        return activeDisplayPromo?.freeDisplayProduct?.metadata?.image ?: productBasedCollectionImage
    }
}
