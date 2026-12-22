package com.faire.catalogs.bulk_products.bulk_edit.service

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.UrlFactory
import com.faire.common.applyIfNotNull
import com.faire.proto.brand.bulk_editor.BulkEditorMode
import okhttp3.HttpUrl

/**
 * Brand bulk editor URL extensions for UrlFactory.
 * These extensions provide brandBulkEditor functionality specific to brand bulk products workflow.
 */

/**
 * Creates a brand bulk editor URL with mode, product tokens, and columns.
 */
internal fun UrlFactory.brandBulkEditor(
    brandToken: Token<TokenType.BRAND>,
    mode: BulkEditorMode?,
    productTokens: List<Token<TokenType.PRODUCT>>,
    columns: List<BulkEditorColumns> = listOf(),
): HttpUrl = brandPortalPath("/brand-portal/my-shop/products/bulk-edit", brandToken)
    .newBuilder()
    .applyIfNotNull(mode) { addQueryParameter("mode", it.name) }
    .apply {
        for (product in productTokens) {
            addQueryParameter("products", product.id)
        }
    }
    .apply {
        for (column in columns) {
            addQueryParameter("columns", column.queryParameterName)
        }
    }
    .build()

/**
 * Bulk Editor Columns enum - temporarily here until moved to shared location in Phase 2.
 */
enum class BulkEditorColumns(val queryParameterName: String) {
    CASE_MEASUREMENTS("caseMeasurements"),
    SELLING_METHOD("sellingMethod"),
    SKU("sku"),
}
