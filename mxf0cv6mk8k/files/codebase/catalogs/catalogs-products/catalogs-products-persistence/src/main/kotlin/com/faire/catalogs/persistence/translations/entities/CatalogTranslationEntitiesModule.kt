package com.faire.catalogs.persistence.translations.entities

import com.faire.persistence.DbEntity
import com.faire.persistence.inject.AbstractEntitiesModule
import kotlin.reflect.KClass

object CatalogTranslationEntitiesModule : AbstractEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> = setOf(
        DbCatalogTranslation::class,
        DbCatalogTranslatedString::class,
        DbCatalogTranslationEntityMapping::class,
    )
}
