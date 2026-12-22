package com.faire.layout.ranking.systems.productbased.morefrombrand

import com.faire.core.misk.inject.InstallOnceModule
import com.faire.layout.ranking.systems.productbased.morefrombrand.model.MoreFromBrandCandidateScorerFactory
import com.faire.layout.ranking.systems.productbased.morefrombrand.model.RealMoreFromBrandCandidateScorerFactory

class MoreFromBrandRankingModule : InstallOnceModule() {
    override fun configure() {
        bind<MoreFromBrandCandidateScorerFactory>().to<RealMoreFromBrandCandidateScorerFactory>()
    }
}
