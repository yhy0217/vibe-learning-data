package com.faire.layout.badges

import com.faire.badges.BadgesModule
import com.faire.badges.CatNavBadgeRenderingConfigModule
import com.faire.badges.fetchers.BadgeFetcher
import com.faire.core.misk.inject.KAbstractModule
import com.faire.pdp.badges.PdpPreviouslyOrderedExperimentFilterModule

internal object LayoutBadgesModule : KAbstractModule() {
    override fun configure() {
        install(BadgesModule())
        install(CatNavBadgeRenderingConfigModule)
        install(PdpPreviouslyOrderedExperimentFilterModule)
        bindSet<BadgeFetcher> {
            to<LayoutPreviouslyOrderedBadgeFetcher>()
            to<LayoutPreviouslyViewedBadgeFetcher>()
        }
    }
}
