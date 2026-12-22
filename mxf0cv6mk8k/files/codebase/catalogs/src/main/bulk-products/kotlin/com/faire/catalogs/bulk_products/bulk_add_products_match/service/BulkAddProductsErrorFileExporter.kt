@file:TagProductArea(ProductArea.CORE_COLLECTIONS)

package com.faire.catalogs.bulk_products.bulk_add_products_match.service

import com.faire.catalogs.bulk_products.file_stores.service.BrandExportedCatalogFileStore
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.UUID

/**
 * Stores the error file of a bulk add match in S3 under the brand's token, so a brand only reads its own error files.
 * The bucket expires files [BrandExportedCatalogFileStore.CATALOG_EXPIRATION_DAYS] days after they are saved.
 */
@Singleton
internal class BulkAddProductsErrorFileExporter @Inject constructor(
    private val bulkAddProductsErrorFileWriter: BulkAddProductsErrorFileWriter,
    private val brandExportedCatalogFileStore: BrandExportedCatalogFileStore,
) {
    fun createErrorFile(brandToken: Token<BRAND>, failedRows: List<BulkAddFailedRow>): String {
        val errorFileId = UUID.randomUUID().toString()
        brandExportedCatalogFileStore.saveToS3(
            documentId = brandExportedCatalogFileStore.getCollectionBulkAddErrorFileDocumentId(brandToken, errorFileId),
            inputStream = bulkAddProductsErrorFileWriter.write(brandToken, failedRows).inputStream(),
        )
        return errorFileId
    }

    fun getErrorFile(brandToken: Token<BRAND>, errorFileId: String): ByteArray? {
        return brandExportedCatalogFileStore
            .getFromS3(brandExportedCatalogFileStore.getCollectionBulkAddErrorFileDocumentId(brandToken, errorFileId))
            ?.use { it.readBytes() }
    }
}
