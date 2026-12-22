package com.faire.catalogs.persistence.translations.entities

import com.faire.localization.DbBaseLocalizedData
import com.faire.localization.DbMutableLocalizableEntity
import com.faire.localization.LocaleKey
import com.faire.persistence.WriteSession
import kotlin.reflect.KProperty

interface DbCatalogLocalizableEntity<T : DbBaseLocalizedData> :
    DbMutableLocalizableEntity<T, DbCatalogTranslation> {
    override fun createTranslation(
        session: WriteSession,
        property: KProperty<DbCatalogTranslation?>,
        text: String,
        localeKey: LocaleKey,
        isOverride: Boolean,
    ): DbCatalogTranslation = DbCatalogTranslation.createForEntity(
        session = session,
        localizableEntity = this,
        property = property,
        text = text,
        localeKey = localeKey,
        isOverride = isOverride,
    )
}
