package com.faire.catalogs.persistence.queries

import com.faire.catalogs.persistence.replicated.entities.DbCatalogWebBridgeImportJob
import com.faire.common.TokenType.WEB_BRIDGE_IMPORT_JOB
import com.faire.persistence.EntityWithTokenQueries

/**
 * Provides queries for [DbCatalogWebBridgeImportJob].
 */
object WebBridgeImportJobQueries :
    EntityWithTokenQueries<DbCatalogWebBridgeImportJob, WEB_BRIDGE_IMPORT_JOB>(
        DbCatalogWebBridgeImportJob::class.java,
    )
