@file:TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)

package com.faire.layout.stores_like_yours

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.BrandForEnrichment
import com.faire.layout.OnClickEventNames
import com.faire.layout.recommendations.sdui.RecommenderBrandCarouselBuilder
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithBrandTiles
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.producers.api.Produces
import com.faire.proto.data.Component
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val BRANDS_TITLE_KEY = "layout.api.stores_like_yours_hub_brands.title"

@Singleton
internal class StoresLikeYoursHubBrandsProducerRecommender @Inject constructor(
    private val storesLikeYoursModuleData: StoresLikeYoursModuleData,
    private val brandsFetcher: DynamoBrandYouMightLikeFetcher,
    private val brandCarouselBuilder: RecommenderBrandCarouselBuilder,
    private val stringTranslator: StringTranslator,
) : ComponentProducerRecommender<StoresLikeYoursHubBrandsData>() {
    override val config = RecommenderConfig(
        minTileOverride = MIN_BRANDS,
        maxTileOverride = MAX_BRANDS,
    )

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            val sessionData = storesLikeYoursModuleData.treatedRetailer(context) ?: return@produced null

            val brands = brandsFetcher.brands(sessionData.retailerToken) as? StoresLikeYoursModuleResult.Available
                ?: return@produced null
            StoresLikeYoursHubBrandsData(recoveryKeys = brands.data.map { BrandForEnrichment(token = it) })
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: StoresLikeYoursHubBrandsData,
        batch: TileBatch,
    ): List<Component> {
        return brandCarouselBuilder.buildBrandCarousel(
            context = context,
            data = data,
            batch = batch,
            title = stringTranslator.get(BRANDS_TITLE_KEY),
            componentName = OnClickEventNames.STORES_LIKE_YOURS_HUB_BRANDS,
            componentContainerData = null,
        )
    }

    companion object {
        private const val MIN_BRANDS = 4
        private const val MAX_BRANDS = 6
        internal const val MAX_CANDIDATE_BRANDS = MAX_BRANDS * 3
    }
}

internal data class StoresLikeYoursHubBrandsData(
    override val recommenderClassName: String? = null,
    override val recoveryKeys: List<BrandForEnrichment>,
) : RecommenderDataWithBrandTiles {
    override val identifier: String? = null
    override val onClickEventName: String? = OnClickEventNames.STORES_LIKE_YOURS_HUB_BRANDS
    override val type: ComponentType? = null
}
