package com.faire.catalogs.bulk_products.entities

import com.faire.catalogs.bulk_products.entities.DbCatalogsBulkProductImportRunLog
import com.faire.common.TokenType
import com.faire.persistence.DbEntity
import com.faire.persistence.inject.AbstractEntitiesModule
import kotlin.reflect.KClass

object CatalogsBulkProductsEntitiesModule : AbstractEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> = setOf(
        DbCatalogsBulkProductExportChunk::class,
        DbCatalogsBulkProductExportRun::class,
        DbCatalogsBulkProductImportRun::class,
        DbCatalogsBulkProductImportRunLog::class,
        DbCatalogsBulkProductImportRunOverview::class,
        DbCatalogsProductCsvError::class,
        DbCatalogsProductCsvImportJob::class,
        DbCatalogsProductCsvImportJobStatus::class,
    )

    override val entityTokenTypes: Map<TokenType, KClass<out DbEntity>> = mapOf(
        TokenType.BULK_PRODUCT_IMPORT_RUN to DbCatalogsBulkProductImportRun::class,
        TokenType.PRODUCT_CSV_IMPORT_JOB to DbCatalogsProductCsvImportJob::class,
        TokenType.PRODUCT_CSV_IMPORT_JOB_STATUS to DbCatalogsProductCsvImportJobStatus::class,
    )
}
