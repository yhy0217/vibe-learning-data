@file:TagProductArea(ProductArea.BULK_PRODUCT_EXPORT)

package com.faire.catalogs.bulk_products.service

import com.faire.common.Token
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.toTokenOrNull
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.joda.time.DateTime

private const val COLLECTION_BULK_ADD_PRODUCTS_ITEM_TOKEN_PREFIX = "collection-bulk-add-products::"
private const val COLLECTION_BULK_ADD_PRODUCTS_DATE_PATTERN = "yyyy-MM-dd"
private const val ITEM_TOKEN_SEPARATOR = "::"

internal enum class BulkProductExportChunkKind {
    CATALOG,
    ANNOTATED_FILE,
    COLLECTION_BULK_ADD_PRODUCTS,
}

/**
 * Tells export chunks apart by their batch item token, since chunks have no kind column: catalog chunks use
 * `<batch token>::<chunk number>`, annotated-file chunks use the import run token, and bulk add products chunks
 * use `collection-bulk-add-products::<request date>::<chunk number>`.
 */
internal object BulkProductExportChunkKindResolver {
    const val ANNOTATED_FILE_NAME = "faire-products-with-issues.xlsx"

    fun annotatedFileItemToken(runToken: Token<BULK_PRODUCT_IMPORT_RUN>): String = runToken.id

    fun annotatedFileRunToken(batchOperationItemToken: String): Token<BULK_PRODUCT_IMPORT_RUN>? {
        return batchOperationItemToken.toTokenOrNull()
    }

    fun collectionBulkAddProductsItemToken(requestedAt: DateTime, chunkNumber: Int): String {
        return COLLECTION_BULK_ADD_PRODUCTS_ITEM_TOKEN_PREFIX +
            requestedAt.toString(COLLECTION_BULK_ADD_PRODUCTS_DATE_PATTERN) +
            ITEM_TOKEN_SEPARATOR +
            chunkNumber
    }

    fun collectionBulkAddProductsFileName(requestedAt: DateTime): String {
        return "faire-products-${requestedAt.toString(COLLECTION_BULK_ADD_PRODUCTS_DATE_PATTERN)}.xlsx"
    }

    fun resolveKind(batchOperationItemToken: String): BulkProductExportChunkKind {
        return when {
            batchOperationItemToken.startsWith(COLLECTION_BULK_ADD_PRODUCTS_ITEM_TOKEN_PREFIX) ->
                BulkProductExportChunkKind.COLLECTION_BULK_ADD_PRODUCTS
            annotatedFileRunToken(batchOperationItemToken) != null -> BulkProductExportChunkKind.ANNOTATED_FILE
            else -> BulkProductExportChunkKind.CATALOG
        }
    }

    fun resolveFileName(batchOperationItemToken: String, chunkNumber: Int): String {
        return when (resolveKind(batchOperationItemToken)) {
            BulkProductExportChunkKind.CATALOG -> AsyncExportCatalog.getFileName(chunkNumber)
            BulkProductExportChunkKind.ANNOTATED_FILE -> ANNOTATED_FILE_NAME
            BulkProductExportChunkKind.COLLECTION_BULK_ADD_PRODUCTS -> {
                val requestDate = batchOperationItemToken
                    .removePrefix(COLLECTION_BULK_ADD_PRODUCTS_ITEM_TOKEN_PREFIX)
                    .substringBefore(ITEM_TOKEN_SEPARATOR)
                "faire-products-$requestDate-$chunkNumber.xlsx"
            }
        }
    }
}
