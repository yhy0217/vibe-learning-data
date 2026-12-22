package com.faire.catalogs.localization.backfill

import com.faire.backfila.client.BackfillModule
import com.faire.core.misk.inject.KAbstractModule

internal object CatalogsEntitiesLocalizationModule : KAbstractModule() {
    override fun configure() {
        install(BackfillModule.create<EagerProductTranslationsBackfill>())
        install(BackfillModule.create<MissingProductTranslationsBackfill>())
    }
}
