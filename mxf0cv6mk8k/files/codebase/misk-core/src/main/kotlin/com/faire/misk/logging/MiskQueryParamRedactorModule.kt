package com.faire.misk.logging

import com.faire.core.misk.inject.KAbstractModule
import com.faire.webserver.logging.QueryParamNameExtractor

/** Binds the [QueryParamNameExtractor] for Misk `@QueryParam` so `@Redacted` Misk query params are redacted. */
object MiskQueryParamRedactorModule : KAbstractModule() {
    override fun configure() {
        bind<QueryParamNameExtractor>().toInstance(MiskQueryParamNameExtractor)
    }
}
