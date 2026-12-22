package com.faire.catalogs.web_bridge.persistence.queries

import com.faire.catalogs.web_bridge.persistence.entities.DbCatalogWebBridgeRun
import com.faire.common.TokenType.WEB_BRIDGE_RUN
import com.faire.persistence.EntityWithTokenQueries

/**
 * Provides queries for [DbCatalogWebBridgeRun].
 */
internal object WebBridgeRunQueries :
    EntityWithTokenQueries<DbCatalogWebBridgeRun, WEB_BRIDGE_RUN>(
        DbCatalogWebBridgeRun::class.java,
    )
