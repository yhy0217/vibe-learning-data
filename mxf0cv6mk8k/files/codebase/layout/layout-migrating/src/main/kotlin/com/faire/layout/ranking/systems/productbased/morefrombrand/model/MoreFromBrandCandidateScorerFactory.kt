package com.faire.layout.ranking.systems.productbased.morefrombrand.model

import com.faire.layout.ranking.systems.productbased.morefrombrand.MoreFromBrandRankingContext
import com.faire.ranking.RankingProduct
import com.faire.search.ranking.model.CandidateScoringModelFactory

interface MoreFromBrandCandidateScorerFactory :
    CandidateScoringModelFactory<MoreFromBrandRankingContext, RankingProduct>
