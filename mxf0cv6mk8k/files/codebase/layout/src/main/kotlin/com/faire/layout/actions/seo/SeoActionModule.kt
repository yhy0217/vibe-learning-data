package com.faire.layout.actions.seo

import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

internal object SeoActionModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<DiscoverPageAction>())
        install(WebActionModule.create<AeoContentAction>())
        install(WebActionModule.create<BotCaptureAction>())
        install(WebActionModule.create<AdminBotCaptureAction>())
        install(WebActionModule.create<NectivAeoMonitoringAction>())
        install(WebActionModule.create<SeoMetadataAction>())
        install(WebActionModule.create<PageJsonLdAction>())
        install(WebActionModule.create<HtmlSitemapAction>())
    }
}
