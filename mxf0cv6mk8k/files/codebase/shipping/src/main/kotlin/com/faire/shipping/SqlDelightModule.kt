package com.faire.shipping

import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.sqldelight.SqlDelightJdbcDriverFactory
import com.faire.shipping.persistence.ShippingDatabase
import com.google.inject.Provides
import jakarta.inject.Singleton

internal class SqlDelightModule : KAbstractModule() {
    @Provides
    @Singleton
    fun providesShippingDatabase(
        sqlDelightJdbcDriverFactory: SqlDelightJdbcDriverFactory,
    ): ShippingDatabase {
        return ShippingDatabase(sqlDelightJdbcDriverFactory.create())
    }
}
