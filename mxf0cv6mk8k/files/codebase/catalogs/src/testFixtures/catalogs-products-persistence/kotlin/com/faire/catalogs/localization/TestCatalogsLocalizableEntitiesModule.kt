package com.faire.catalogs.localization

import com.faire.persistence.DbEntity
import com.faire.persistence.inject.AbstractEntitiesModule
import kotlin.reflect.KClass

object TestCatalogsLocalizableEntitiesModule : AbstractEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> = setOf(
        DbCatalogTestLocalizableEntity::class,
        DbCatalogTestLocalizableEntity.DbLocalizedData::class,
    )
}
