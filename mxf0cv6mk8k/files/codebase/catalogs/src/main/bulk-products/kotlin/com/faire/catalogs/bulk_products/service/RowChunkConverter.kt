package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.service.ImportLogger
import com.faire.catalogs.bulk_products.service.ProductOrOptionDataRowChunk
import com.faire.common.Token
import com.faire.common.TokenType.BRAND

internal interface RowChunkConverter {
    fun toProductOrOptionDataRowChunks(
        validatedRowChunks: List<ValidatedRowChunk>,
        brandToken: Token<BRAND>,
        logger: ImportLogger,
    ): List<ProductOrOptionDataRowChunk>
}
