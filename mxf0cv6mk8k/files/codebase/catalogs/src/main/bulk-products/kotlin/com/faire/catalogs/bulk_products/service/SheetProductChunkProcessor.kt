package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.images.AssignedImage
import com.faire.catalogs.bulk_products.service.ImportLogger
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRow
import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.common.TokenType.USER
import com.faire.core.inject.UserScopedTestable
import com.faire.product.ProductCreationSource
import com.faire.proto.data.BulkProductImportRun
import com.faire.proto.data.Product

@UserScopedTestable
internal abstract class SheetProductChunkProcessor {
    fun processProductRowChunks(
        productOrOptionDataRows: List<ProductOrOptionDataRow>,
        brandToken: Token<BRAND>,
        importRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        batchOperationToken: Token<BATCH_OPERATION>,
        importRunType: BulkProductImportRun.ImportType,
        submittedByUserToken: Token<USER>?,
        importLogger: ImportLogger,
        importMode: BulkProductImportRun.Mode = BulkProductImportRun.Mode.COMMIT,
        productCreationSource: ProductCreationSource?,
        assignedImages: List<AssignedImage>? = null,
    ) {
        processChunk(
            brandToken = brandToken,
            productOrOptionDataRows = productOrOptionDataRows,
            importRunToken = importRunToken,
            batchOperationToken = batchOperationToken,
            importRunType = importRunType,
            importLogger = importLogger,
            productCreationSource = productCreationSource ?: ProductCreationSource(
                createdBy = null,
                createdByUserToken = submittedByUserToken,
                createdWith = Product.CreatedWith.BRAND_PORTAL_MULTIPLE_PRODUCTS,
            ),
            importMode = importMode,
            assignedImages = assignedImages,
        )
    }

    abstract fun processChunk(
        brandToken: Token<BRAND>,
        productOrOptionDataRows: List<ProductOrOptionDataRow>,
        importRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        batchOperationToken: Token<BATCH_OPERATION>,
        importRunType: BulkProductImportRun.ImportType,
        importLogger: ImportLogger,
        productCreationSource: ProductCreationSource,
        importMode: BulkProductImportRun.Mode = BulkProductImportRun.Mode.COMMIT,
        assignedImages: List<AssignedImage>? = null,
    )
}
