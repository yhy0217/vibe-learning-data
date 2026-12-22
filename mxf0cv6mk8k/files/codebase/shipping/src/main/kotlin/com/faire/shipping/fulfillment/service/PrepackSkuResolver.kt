package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.common.toTokenOrNull

internal object PrepackSkuResolver {
    const val PACK_SKU_PREFIX = "pack-"

    fun isPackSku(sku: String?): Boolean = parseVendorMatchToken(sku) != null

    fun parseVendorMatchToken(sku: String?): Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>? {
        if (sku == null || !sku.startsWith(PACK_SKU_PREFIX)) {
            return null
        }
        return sku.removePrefix(PACK_SKU_PREFIX).toTokenOrNull()
    }
}
