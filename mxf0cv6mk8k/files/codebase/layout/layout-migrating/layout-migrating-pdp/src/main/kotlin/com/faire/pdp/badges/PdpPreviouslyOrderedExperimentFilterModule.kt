package com.faire.pdp.badges

import com.faire.badges.filters.BadgeExperimentFilter
import com.faire.core.misk.inject.KAbstractModule

object PdpPreviouslyOrderedExperimentFilterModule : KAbstractModule() {
    override fun configure() {
        bindSet<BadgeExperimentFilter> {
            to<PdpPreviouslyOrderedExperimentFilter>()
        }
    }
}
