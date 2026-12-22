package com.faire.catalogs.product_change_history

import com.faire.persistence.DbEntity
import com.faire.persistence.inject.AbstractEntitiesModule
import kotlin.reflect.KClass

object TestProductChangeHistoryEntitiesModule : AbstractEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> = setOf(
        DbTestProductChangeHistoryEntity::class,
        DbTestProductAndOptionReferenceEntity::class,
        DbTestProductReferenceEntity::class,
    )
}
