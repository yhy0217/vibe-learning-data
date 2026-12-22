package com.faire.catalogs

import com.faire.catalogs.localization.TestCatalogsLocalizationModule
import com.faire.catalogs.translations.CatalogsTranslationClientModule
import com.faire.core.localization.persistence.TestLocalizationDynamoModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.CurrentUserEntityProviderModule
import com.faire.translations.GptTranslationHandler
import com.faire.translations.StubGptTranslationHandler
import com.faire.translations.SynchronousTranslationClientModule
import com.faire.translator.client.FakeTranslatorClientModule
import com.google.inject.util.Modules

object CatalogsTranslationComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(CatalogsComponentTestModule)
        install(TestCatalogsLocalizationModule)
        install(
            Modules.override(CatalogsTranslationClientModule(bindRealAmazonTranslateModule = false))
                .with(TestLocalizationDynamoModule),
        )
        install(SynchronousTranslationClientModule)
        install(FakeTranslatorClientModule)
        bind<GptTranslationHandler>().to<StubGptTranslationHandler>()
        install(CurrentUserEntityProviderModule)
    }
}
