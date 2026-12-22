package com.faire.catalogs.product_change_history.persistence.entities

import com.faire.catalogs.product_change_history.service.persistence.CrdbProductChangeHistoryEntryPersistor
import com.faire.catalogs.product_change_history.service.persistence.CrdbProductChangeHistoryReferenceFetcher
import com.faire.catalogs.product_change_history.service.recording.ProductChangeHistoryEntryPersistor
import com.faire.catalogs.product_change_history.service.recording.ProductChangeHistoryReferenceFetcher
import com.faire.persistence.DbEntity
import com.faire.persistence.inject.AbstractEntitiesModule
import kotlin.reflect.KClass

internal object ProductChangeHistoryPersistenceModule : AbstractEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> = setOf(
        DbProductChangeHistoryEntry::class,
    )

    override fun configureOther() {
        bind<ProductChangeHistoryEntryPersistor>().to<CrdbProductChangeHistoryEntryPersistor>()
        bind<ProductChangeHistoryReferenceFetcher>().to<CrdbProductChangeHistoryReferenceFetcher>()
    }
}
