package com.faire.taxonomy

import com.faire.core.localization.LocalizableStringReadModule
import com.faire.persistence.DbEntity
import com.faire.persistence.inject.AbstractEntitiesModule
import kotlin.reflect.KClass

internal object ProductTaxonomyEntitiesModule : AbstractEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> = setOf(
        DbBackendProductTaxonomyTypeSource::class,
        DbBackendProductTaxonomyAttributeValue::class,
        DbBackendProductTaxonomyAttributeValue.DbLocalizedData::class,
        DbBackendProductVariationMapEntryAttribute::class,
        DbBackendProductVariationMapEntryValueAttributeValue::class,
        DbBackendProductVariationAttributeOptimisticLocks::class,
    )

    override fun configureOther() {
        install(LocalizableStringReadModule)
    }
}
