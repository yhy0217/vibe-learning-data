package com.faire.carts

import com.faire.carts.persistence.CartsDatabase
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.sqldelight.SqlDelightJdbcDriverFactory
import com.google.inject.Provides
import jakarta.inject.Singleton

internal class SqlDelightModule : KAbstractModule() {
    @Provides
    @Singleton
    fun providesCartsDatabase(
        sqlDelightJdbcDriverFactory: SqlDelightJdbcDriverFactory,
    ): CartsDatabase {
        return CartsDatabase(sqlDelightJdbcDriverFactory.create())
    }
}
