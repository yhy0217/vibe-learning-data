package com.faire.layout.ranking.systems.productbased.morefrombrand.features

import com.faire.inference.features.StreamingFeatureStore
import com.faire.ranking.RankingBrand
import com.faire.ranking.RankingProduct
import com.faire.ranking.RankingSessionData
import com.faire.recommendations.activity.UserInteractionLog
import com.faire.search.ranking.features.context.BrandContext
import com.faire.search.ranking.features.context.CurrentProductContext
import com.faire.search.ranking.systems.productbased.common.ProductBasedFeaturesContext
import com.faire.search.ranking.systems.productbased.common.userinteraction.ProductBasedNUXFeaturesContext
import com.faire.search.ranking.systems.productbased.common.userinteraction.ProductBasedUserInteractionFeaturesContext

class MoreFromBrandFeaturesContext(
    override val currentProduct: RankingProduct,
    override val brand: RankingBrand,
    products: List<RankingProduct>,
    rankingSessionData: RankingSessionData,
) : ProductBasedFeaturesContext(
    rankingSessionData = rankingSessionData,
    // In MoreFromBrand all candidate products belong to the same brand
    productBrands = products.associateWith { brand },
    extraBrands = listOf(brand),
),
    BrandContext,
    CurrentProductContext

class MoreFromBrandUserInteractionFeaturesContext(
    moreFromBrandFeaturesContext: MoreFromBrandFeaturesContext,
    userInteractionLog: UserInteractionLog,
) : ProductBasedUserInteractionFeaturesContext(
    moreFromBrandFeaturesContext,
    userInteractionLog,
)

/** NUX features context for more from brand **/
class MoreFromBrandNUXFeaturesContext(
    private val moreFromBrandFeaturesContext: MoreFromBrandFeaturesContext,
    streamingFeatureStore: StreamingFeatureStore,
    currentProductBrand: RankingBrand?,
    currentProduct: RankingProduct?,
) : ProductBasedNUXFeaturesContext(
    moreFromBrandFeaturesContext,
    streamingFeatureStore,
    currentProductBrand,
    currentProduct,
    null,
)
