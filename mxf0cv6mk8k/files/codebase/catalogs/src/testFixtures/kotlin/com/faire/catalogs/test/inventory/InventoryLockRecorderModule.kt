package com.faire.catalogs.test.inventory

import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.ForAllSql
import com.faire.persistence.queryinterceptor.QueryInterceptor

object InventoryLockRecorderModule : KAbstractModule() {
    override fun configure() {
        bindSet<QueryInterceptor>(ForAllSql::class.java) {
            to<InventoryLockRecorder>()
        }
    }
}
