package com.faire.catalogs.products.search.indexer.calculators.service

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.products.search.schemas.service.IndexableUpdateProduct
import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.ReadSession

/**
 * Generic interface for different calculators to calculate specific fields of an [IndexedProduct]
 */
internal interface IndexedProductStateCalculator {
    /**
     * Batch-initialize external data for multiple products at once.
     * Called BEFORE entering transaction to avoid performance issues with external service calls.
     * This method enables efficient batch-loading of data (e.g., single Redis MGET for all products).
     * Default implementation does nothing - override if your calculator needs to pre-fetch data.
     */
    fun initializeBatchBeforeCalculation(productTokens: Collection<Token<PRODUCT>>) {
    }

    fun calculate(session: ReadSession, dbProduct: DbCatalogProduct): IndexableUpdateProduct
}
