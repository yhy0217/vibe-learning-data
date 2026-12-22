package com.faire.catalogs.localization

import com.faire.brand.BrandCatalogLocaleKeyProvider
import com.faire.catalogs.CatalogsTranslationComponentTestModule
import com.faire.catalogs.client.NoopBrandCatalogLocaleKeyProvider
import com.faire.catalogs.persistence.translations.entities.CatalogTranslationEntitiesModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.DisplayableEntityFinder
import com.faire.product.FakeOwningBrandCache
import com.faire.product.OwningBrandCache

internal object CatalogsLocalizationComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(CatalogsTranslationComponentTestModule)
        install(CatalogTranslationEntitiesModule)
        bind<OwningBrandCache>().to<FakeOwningBrandCache>()
        bind<BrandCatalogLocaleKeyProvider>().toInstance(NoopBrandCatalogLocaleKeyProvider)
        bindSet<DisplayableEntityFinder<DbDisplayableEntity<DbImageEntity>, DbImageEntity>>()
    }
}
