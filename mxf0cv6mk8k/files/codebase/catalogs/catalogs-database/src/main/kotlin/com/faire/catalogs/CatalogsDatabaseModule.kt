package com.faire.catalogs

import com.faire.catalogs.persistence.CatalogsDatabase
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.sqldelight.SqlDelightJdbcDriverFactory
import com.google.inject.Provides
import jakarta.inject.Singleton

/**
 * Main Guice module for Catalogs database.
 * This module provides the SQLDelight database binding.
 */
object CatalogsDatabaseModule : KAbstractModule() {
    override fun configure() {
    }

    @Provides
    @Singleton
    internal fun provideCatalogsDatabase(
        sqlDelightJdbcDriverFactory: SqlDelightJdbcDriverFactory,
    ): CatalogsDatabase {
        return CatalogsDatabase(sqlDelightJdbcDriverFactory.create())
    }
}
