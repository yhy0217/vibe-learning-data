package com.faire.catalogs.localization

import com.faire.catalogs.localization.service.CatalogsGptTranslationHandler
import com.faire.core.misk.inject.KAbstractModule
import com.faire.translations.GptTranslationHandler

/**
 * Binds [GptTranslationHandler] to [CatalogsGptTranslationHandler], a catalogs-local Portkey-backed
 * implementation. Callers must install `vendor.portkey.PortkeyModule`; see `CatalogsModule` for the
 * wiring.
 */
object CatalogsGptTranslationHandlerModule : KAbstractModule() {
    override fun configure() {
        bind<GptTranslationHandler>().to<CatalogsGptTranslationHandler>()
    }
}
