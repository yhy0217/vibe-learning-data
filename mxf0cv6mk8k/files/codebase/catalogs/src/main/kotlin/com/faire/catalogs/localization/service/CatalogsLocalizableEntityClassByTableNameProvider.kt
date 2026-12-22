package com.faire.catalogs.localization.service

import com.faire.persistence.DbEntity
import com.faire.translator.client.human_translations.LocalizableEntityClassByTableNameProvider
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CatalogsLocalizableEntityClassByTableNameProvider @Inject constructor(
    entities: Set<Class<out DbEntity>>,
) : LocalizableEntityClassByTableNameProvider(entities)
