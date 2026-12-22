package com.faire.catalogs.persistence.translations.entities

import com.faire.common.TokenType
import com.faire.localization.DbLocalizedEntity
import com.faire.localization.LocaleKey
import com.faire.persistence.WriteSession
import kotlin.reflect.KProperty

/**
 * The interface is used for exposed and localizable entities migrating to the catalogs service.
 * The [DbCatalogTranslation] references to the localizable entities by the
 * [DbCatalogTranslation.localizableEntityToken] column.
 */
interface DbCatalogsMigratingExposedLocalizableEntity<T : DbLocalizedEntity, TT : TokenType> :
    DbCatalogsMigratingLocalizableEntity<T>,
    DbCatalogsExposedLocalizableEntity<T, TT> {
    override fun createTranslation(
        session: WriteSession,
        property: KProperty<DbCatalogTranslation?>,
        text: String,
        localeKey: LocaleKey,
        isOverride: Boolean,
    ): DbCatalogTranslation {
        return super<DbCatalogsExposedLocalizableEntity>.createTranslation(
            session,
            property,
            text,
            localeKey,
            isOverride,
        )
    }
}
